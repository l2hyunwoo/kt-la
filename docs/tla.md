# Check Kotlin code against a TLA+ spec

You already have a TLA+ spec and want to know if your Kotlin code follows it. `kt-la-tlc` reads the state graph that [TLC](https://github.com/tlaplus/tlaplus) writes, and kt-la then takes your code through every transition of it. TLC checks the spec, and kt-la checks the code. The module does not read TLA+ itself, and works only on the JVM.

```kotlin
testImplementation("io.github.l2hyunwoo:kt-la-tlc:0.2.0")
```

## 1. Write the graph

Use TLC 1.8.0 from March 2025 or later. Older versions leave out the arguments of the actions.

```sh
java -cp tla2tools.jar tlc2.TLC -dump dot,actionlabels Queue -config Queue.cfg Queue.tla > Queue.log
```

> [!WARNING]
> **Do not use `SYMMETRY` or `VIEW` for this run.** With them the graph has transitions that the spec does not have, and neither the graph nor the output of TLC shows it. kt-la-tlc refuses a configuration file that has them, so give it the file of the same run.

## 2. Check the code

```kotlin
val graph = readTlcGraph(File("Queue.dot"), output = File("Queue.log"), config = File("Queue.cfg")) { state ->
    Queue(
        waiting = (state["waiting"] as List<Any>).map(::job),
        users = (state["user"] as Map<Any, String>).mapKeys { "${it.key}" },
    )
}

@Test
fun codeFollowsSpec() = runTest {
    println(graph)
    graph.spec.checkCode(create = { PrintQueue() }, observe = { it.state() }) {
        for (action in graph.actions) on(action.label) { queue ->
            when (action.name) {
                "Send" -> queue.send("${action.arguments[0]}", action.arguments[1] as Int)
                "Cancel" -> queue.cancel("${action.arguments[0]}")
                "PrintOldest" -> queue.print()
            }
        }
    }
}
```

| TLA+ | Kotlin |
|---|---|
| number, string, boolean | `Int`, `String`, `Boolean` |
| set, sequence | `Set`, `List` |
| record | `Map<String, Any>` |
| function | `Map<Any, Any>`, or a `List` if its domain is `1..n` or empty, because that is the same value in TLA+ |
| model value | `ModelValue` |

## What is refused

Wrong code could pass on these graphs, so `readTlcGraph` throws an exception that says what to do.

- TLC stopped early or found an error.
- TLC is too old and leaves out arguments.
- One action leads to several states, as in `Send == \E u \in Users : ...`. The code cannot know which one to take. Write `Send(u)` and choose `u` in `Next`.
- There is more than one initial state.
- The configuration has `SYMMETRY`, `VIEW` or `ALIAS`, or the dump has other options than `dot,actionlabels`.
- The number of states or transitions is not the one that TLC printed.
- Your function gives the same state for two different TLA+ states.

## What a pass does not prove

- A `CONSTRAINT` cuts the graph. The transitions that leave it are not checked. Print the graph to see how many.
- An action that is not possible in a state is not tried there. See [all limits](limits.md).
- Fairness and `[]<>` say something about endless runs. TLC checks them in the spec, but nothing checks them in the code.
