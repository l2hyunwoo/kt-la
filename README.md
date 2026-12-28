# kt-la

Write down in Kotlin what your app can be, what can happen, and what must always be true. kt-la then visits every state that the spec can reach and shows the shortest way to break a rule. It has the same purpose as [TLA+](https://lamport.azurewebsites.net/tla/tla.html), but you do not write TLA+ syntax: a spec is plain Kotlin and runs as a unit test. kt-la is a separate project and does not read or write TLA+ files.

- Find gaps in a design before you write the code.
- Check that something always ends, for example that a retry does not go on forever.
- Run your real code through every step of the same spec, and find the first step where they differ.

## Install

```kotlin
kotlin {
    sourceSets {
        commonTest.dependencies {
            implementation("io.github.l2hyunwoo:kt-la:0.1.0")
        }
    }
}
```

In an Android or JVM module, use `testImplementation("io.github.l2hyunwoo:kt-la:0.1.0")`.

Targets: `jvm` (Java 11 or later), `macosArm64`, `iosArm64`, `iosSimulatorArm64`. Built with Kotlin 2.3.21. The only dependency is the Kotlin standard library.

## Write a spec

A user types `c` in a search box and then quickly `ca`. What is on the screen if the answer to `c` arrives last?

Write down the state, what can happen, and the rule. `waiting` holds the texts that have no answer yet.

```kotlin
data class Search(
    val typed: String? = null,
    val waiting: Set<String> = emptySet(),
    val shown: String? = null,
)

val searchSpec = spec(Search()) {
    action("type c", { typed == null }) {
        copy(typed = "c", waiting = waiting + "c")
    }
    action("type ca", { typed == "c" }) {
        copy(typed = "ca", waiting = waiting + "ca")
    }
    for (q in listOf("c", "ca")) {
        action("answer $q", { q in waiting }) {
            copy(waiting = waiting - q, shown = q)
        }
    }

    always("the last text wins") {
        waiting.isNotEmpty() || shown == typed
    }
    mayStop { waiting.isEmpty() }
}

@Test
fun searchRulesHold() {
    println(searchSpec.check())
}
```

The check tries every order and prints the shortest one that breaks the rule:

```text
RULE_BROKEN
rule: the last text wins
order:
  start: Search(typed=null, waiting=[], shown=null)
  1. type c: Search(typed=c, waiting=[c], shown=null)
  2. type ca: Search(typed=ca, waiting=[c, ca], shown=null)
  3. answer ca: Search(typed=ca, waiting=[c], shown=ca)
  4. answer c: Search(typed=ca, waiting=[], shown=c)
do: Show the order to the user. Change the actions, or ask the user whether the rule is right. Do not weaken the rule alone.

states: 8
```

In step 4 the late answer to `c` replaced the result for `ca`. Change the screen only for the current text:

```kotlin
copy(
    waiting = waiting - q,
    shown = if (q == typed) q else shown,
)
```

```text
PASSED: all 8 states, 9 transitions, depth 4
```

| In `spec { }` | Meaning |
|---|---|
| `action(name, enabled, guaranteed) { next }` | Something that can happen while `enabled` holds. The block returns the next state. |
| `always(name) { }` | Must hold in every state. |
| `canReach(name) { }` | Must hold in at least one state, so that rules do not pass only because the spec is too narrow. |
| `eventually(name, after) { }` | Once `after` holds, this must hold then or later. |
| `mayStop { }` | States where it is fine that no action can change the state any more. Any other such state is a failure. |

## Check the real code

The spec is right now, but is the app? This view model is typical:

```kotlin
class SearchViewModel(
    private val scope: CoroutineScope,
    private val load: suspend (String) -> String,
) {
    var typed: String? = null
    var shown: String? = null

    fun type(text: String) {
        typed = text
        scope.launch { shown = load(text) }
    }
}
```

Connect each action of the spec to the code. Here a fake server answers when the test says so:

```kotlin
class Screen(scope: CoroutineScope) {
    private val answers = mutableMapOf<String, CompletableDeferred<String>>()
    private val model = SearchViewModel(scope) { text -> answers.getValue(text).await() }

    fun type(text: String) {
        answers[text] = CompletableDeferred()
        model.type(text)
    }

    fun answer(text: String) {
        answers.getValue(text).complete(text)
    }

    fun state() = Search(model.typed, answers.filterValues { it.isActive }.keys, model.shown)
}

@Test
fun codeFollowsSpec() = runTest {
    val result = searchSpec.checkCode(
        create = { Screen(backgroundScope) },
        observe = { it.state() },
    ) {
        for (q in listOf("c", "ca")) {
            on("type $q") { it.type(q); runCurrent() }
            on("answer $q") { it.answer(q); runCurrent() }
        }
    }
    println(result)
}
```

```text
CODE_DIFFERS
order:
  start: Search(typed=null, waiting=[], shown=null)
  1. type c: Search(typed=c, waiting=[c], shown=null)
  2. type ca: Search(typed=ca, waiting=[c, ca], shown=null)
  3. answer c: Search(typed=ca, waiting=[ca], shown=null)
code: Search(typed=ca, waiting=[ca], shown=c)
do: Show the order to the user. Fix the code, or ask the user whether the spec is wrong. Do not change the spec alone.

states: 8
```

The last line of `order:` is what the spec expects, and `code:` is what the app shows. The view model must cancel the earlier request:

```kotlin
private var request: Job? = null

fun type(text: String) {
    typed = text
    request?.cancel()
    request = scope.launch { shown = load(text) }
}
```

```text
PASSED: all 8 states, 9 transitions, depth 4
```

`checkCode` first checks the spec. Then, for each transition of the spec, it creates new code, takes it there along the shortest way, and compares `observe` with the spec state at every step.

- `checkCode` is a `suspend` function. `runTest` and `runCurrent` in the example come from `kotlinx-coroutines-test`.
- Call it directly in the test body. If the check is cancelled inside a `launch`, the coroutine hides that and the test passes.
- Give each new code its own objects and coroutine scope. What one run leaves behind can hide a bug in the next.
- Finish asynchronous work inside `on`, for example with `runCurrent()`. The state is compared right after `on` returns.
- `observe` may suspend, but other coroutines run while it waits. Read all values after the last suspension, or the result can mix two moments.
- Every transition runs from the start, so a spec with thousands of steps in a row takes long.

## Check that something ends

```kotlin
data class Retry(val phase: String = "idle", val tries: Int = 0)

val retrySpec = spec(Retry()) {
    action("send", { phase == "idle" }, guaranteed = true) { copy(phase = "sent", tries = tries + 1) }
    action("ok", { phase == "sent" }) { copy(phase = "done") }
    action("error", { phase == "sent" }, guaranteed = true) { copy(phase = if (tries >= 3) "gaveUp" else "idle") }

    eventually("a sent request ends", after = { phase == "sent" }) { phase == "done" || phase == "gaveUp" }
    mayStop { phase == "done" || phase == "gaveUp" }
}
```

An action may stay away forever unless it is `guaranteed`. A guaranteed action certainly happens at some point if it stays possible (weak fairness in TLA+). If `error` is not guaranteed, the check fails with `MAY_NEVER_END` and shows the state where the request can stay. If you remove the limit and the `tries` counter, it fails with the same code and shows the steps that repeat. If you remove only the limit, the counter grows forever and the check fails with `INCOMPLETE`, so keep every counter in the state bounded.

## Failures

`check` and `checkCode` throw `SpecError`, an `AssertionError`. The message lists every problem found, and each problem starts with one of these codes and ends with what to do next (`do:`). A coding agent may read it, so "the user" there is the person who decides what the app should do.

| Code | Meaning |
|---|---|
| `RULE_BROKEN` | A state breaks an `always` rule. |
| `STUCK` | No action can change the state any more, and `mayStop` does not allow it. |
| `NOT_REACHED` | No state satisfies a `canReach`, or the `after` of an `eventually`. |
| `NEVER_HAPPENS` | An action is not possible in any state. |
| `MAY_NEVER_END` | An `eventually` may never come true. |
| `NOT_REPEATABLE` | The same state gives different results, or a block changes the state in place. |
| `THREW` | A block of the spec threw an exception. |
| `INCOMPLETE` | There are more than `maxStates` states. Nothing is proven. |
| `BAD_SPEC` | A name is blank, repeated or missing, or `checkCode` got more than one initial state. |
| `CODE_DIFFERS` | The code shows another state than the spec, or it threw an exception. |

## What a pass does not prove

**The spec**

- A pass covers only what you wrote. It says nothing about events that are missing, or about more items than the spec has.
- States must be immutable and compare by value. Use `data class` and `sealed` types with every value in the constructor. If `equals` ignores a difference, the states behind that difference are not checked, and the check can take very long.
- Do not read the order of a `Set` or `Map`, for example with `first()`. kt-la compares up to 100,000 other orders and reports `NOT_REPEATABLE` if they matter. Beyond that it can miss one, and the printed result says so. Print the result to see it. An order that `toString` does not show is not found.
- Do not change a state in place. Most changes are reported as `NOT_REPEATABLE`, but not a change that is undone, or that `toString` does not show.
- Do not use time, random numbers or outside variables. `enabled` and `action` blocks run twice to find them. The other blocks do not.
- An `eventually` that already holds wherever `after` holds passes without a warning.
- `guaranteed` is your assumption. Nothing checks that the server really answers.

**The code**

- Work that is still running when `on` and `observe` return is not seen. If `observe` waits, it can hide that the screen was wrong for a moment.
- Each transition runs along one shortest way. A bug that needs another way, and that `observe` does not show, can be missed.
- Only actions that the spec allows are tried. To check that the code refuses something, add an action that keeps the state.
- `guaranteed` and `eventually` are not checked in the code.
- A bug can stay hidden if runs share something, such as a coroutine scope that one of them cancels.
- Cancellation passes through `checkCode` unchanged. If something hides it, such as a `launch`, the check did not finish but the test passes.

## Use it with a coding agent

[`skills/kt-la/SKILL.md`](skills/kt-la/SKILL.md) teaches a coding agent to turn requirements into a spec, to ask you about the cases that they do not decide, and not to weaken a rule to get a pass. Copy the `skills/kt-la` folder into the skills folder of your project, such as `.claude/skills`.

## License

[Apache License 2.0](LICENSE)
