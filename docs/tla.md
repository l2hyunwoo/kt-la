# Check Kotlin code against a TLA+ spec

`kt-la-plus` checks Kotlin code against a TLA+ spec that you already have. It does not read TLA+ files: it reads the state graph that [TLC](https://github.com/tlaplus/tlaplus), the model checker of TLA+, writes for the spec. kt-la then takes your code through every transition of that graph. TLC checks the spec, and kt-la checks the code.

The module works only on the JVM. It is not an official tool of the TLA+ project.

```kotlin
testImplementation("io.github.l2hyunwoo:kt-la-plus:0.2.0")
```

## 1. Write the graph

Use TLC 1.8.0 from March 2025 or later. Older versions leave out the arguments of the actions.

```sh
java -Dfile.encoding=UTF-8 -cp tla2tools.jar tlc2.TLC -deadlock -dump dot,actionlabels Queue -config Queue.cfg Queue.tla > Queue.log
```

`-deadlock` lets the spec stop. Leave it out if TLC must report a state where nothing can happen.

> [!WARNING]
> **Do not use `SYMMETRY` or `VIEW` for this run.** With them the graph has transitions that the spec does not have, and neither the graph nor the output of TLC shows it. kt-la-plus refuses a configuration file that has them, so give it the file of the same run.

## 2. Check the code

```kotlin
val graph = readTlcGraph(File("Queue.dot"), output = File("Queue.log"), config = File("Queue.cfg")) { state ->
    fun job(value: Any) = (value as Map<String, Any>).let { Job("${it["owner"]}", it["pages"] as Int) }
    Queue(
        printed = (state["printed"] as Set<Any>).map(::job).toSet(),
        waiting = (state["waiting"] as List<Any>).map(::job),
        users = (state["user"] as Map<Any, String>).mapKeys { "${it.key}" },
    )
}

@Test
fun codeFollowsSpec() = runTest {
    println(graph)
    graph.spec.checkCode(create = { PrintQueue(listOf("ann", "bob")) }, observe = { it.state() }) {
        for (action in graph.actions) on(action.label) { queue ->
            when (action.name) {
                "Send" -> queue.send((action.arguments[0] as TlcModelValue).name, action.arguments[1] as Int)
                "Cancel", "CancelLate" -> queue.cancel((action.arguments[0] as TlcModelValue).name)
                "PrintOldest" -> queue.print()
                else -> error("There is no code for $action")
            }
        }
    }
}
```

Keep the `else` branch. Without it an action that you forgot does nothing, and wrong code can pass.

| TLA+ | Kotlin |
|---|---|
| number, string, boolean | `Int`, `String`, `Boolean` |
| set, sequence | `Set`, `List` |
| record | `Map<String, Any>` |
| function | `Map<Any, Any>`, or a `List` if its domain is `1..n` or empty, because that is the same value in TLA+ |
| model value | `TlcModelValue` |

## What is refused

Wrong code could pass on these graphs, so `readTlcGraph` throws an exception that says what to do.

- TLC stopped early or found an error, also with `-continue`. The output of `-tool`, which the Toolbox and editors use, is refused too.
- TLC is too old and leaves out arguments.
- One action leads to several states, as in `Send == \E u \in Users : ...`. The code cannot know which one to take. Write `Send(u)` and choose `u` in `Next`. Give each action a name of its own: TLC writes only `Next` for a step that has none.
- There is more than one initial state.
- The configuration has `SYMMETRY`, `VIEW` or `ALIAS`, or the dump has an option that changes the graph, such as `strict`.
- A state is unreachable from the initial state, or the counts disagree with the TLC output after accounting for constraints.
- Your function gives the same state for two different TLA+ states.

## What a pass does not prove

- A `CONSTRAINT` cuts the graph. The transitions that leave it are not checked. Print the graph to see how many. TLC does not list which transitions it omitted. If a DOT file loses an edge but all states remain reachable, the reader can mistake that loss for a constraint. Always use the original files from the same run.
- An action that is not possible in a state is not tried there. See [all limits](limits.md).
- TLC leaves out arguments that come from a variable, as in `Send(x)`. `arguments` is empty then.
- Fairness and `[]<>` say something about endless runs. TLC checks them in the spec, but nothing checks them in the code.
