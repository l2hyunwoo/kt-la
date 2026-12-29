<h1>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/banner-dark.svg">
    <img src="docs/images/banner-light.svg" alt="kt-la: Logic for the unexpected." width="100%">
  </picture>
</h1>

English | [한국어](README.ko.md)

Write a spec in Kotlin: the states your app can be in, what can happen, and what must always be true. kt-la then visits every state that the spec can reach, whatever the order of events, and shows the shortest way to break a rule.

A spec is plain Kotlin and runs as a unit test.

- Find gaps in a design before you write the code.
- Check that something always ends, for example that a retry does not go on forever.
- Run your real code through every step of the same spec, and find the first step where they differ.

A pass covers only what you wrote in the spec. See [what a pass does not prove](#what-a-pass-does-not-prove).

## Install

```kotlin
kotlin {
    sourceSets {
        commonTest.dependencies {
            implementation("io.github.l2hyunwoo:kt-la:0.2.0")
        }
    }
}
```

In an Android or JVM module, use `testImplementation("io.github.l2hyunwoo:kt-la:0.2.0")`. For instrumented tests, use `androidTestImplementation`.

Targets: `jvm` (Java 11 or later), `macosArm64`, `iosArm64`, `iosSimulatorArm64`. Built with Kotlin 2.3.21. The only dependency is the Kotlin standard library.

## Write a spec

The examples leave out imports and the test class. `spec` is in the package `io.github.l2hyunwoo.ktla`. Put each `@Test` function in a class, and add `kotlin("test")` to the test dependencies.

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

The spec is right now, but is the app? Only the spec must be pure. The code that you check may keep state and have side effects, for example write to a database, if `create` starts each run from the same state.

This view model is typical:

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

`checkCode` first checks the spec. Then it takes new code along the shortest way to each transition, and compares `observe` with the spec state at every step. At last it goes from transition to transition with the same code. That finds bugs that need an earlier step, such as a timer that nobody cancelled.

- `checkCode` is a `suspend` function. `runTest` and `runCurrent` in the example come from `kotlinx-coroutines-test`.
- Call it directly in the test body. If the check is cancelled inside a `launch`, the coroutine hides that and the test passes.
- Make new objects in `create`, and do not share a coroutine scope that the code cancels. What one run leaves behind can hide a bug in the next.
- If the code opens something, such as a database or a screen, end it with `close = { it.close() }` after `observe`.
- Finish asynchronous work inside `on`, for example with `runCurrent()`. The state is compared right after `on` returns.
- `observe` may suspend, but other coroutines run while it waits. Read all values after the last suspension, or the result can mix two moments.

On Android, `checkCode` works in JVM tests, in Robolectric tests and in instrumented tests (`androidTest`). We tried version 0.1.0 with Robolectric and on an Android 16 emulator: one test used Room and DataStore, the other a Compose screen whose activity is recreated. We have not tried it on a real device or in a production app. Opening a screen for every transition takes much longer on an emulator than with Robolectric. Add `fewStarts = true` there, so that the same screen goes on as long as it can.

[Check real code](docs/real-code.md) says where to run which check, how to wait for the code, and shows a timer, an app that dies while it saves, and a database update.

- `runTest` fails after 60 seconds by default. For a long check, raise its `timeout` or use `runBlocking`.

## Find a gap before you write the code

The server charged the user, but the connection dropped before the answer arrived. The screen shows the Pay button again, and the user taps it.

```kotlin
data class Pay(
    val screen: String = "ready",
    val taps: Int = 0,
    val onTheWay: Int = 0,
    val charges: Int = 0,
)

val paySpec = spec(Pay()) {
    action("tap Pay", { screen == "ready" && taps < 2 }) {
        copy(screen = "waiting", taps = taps + 1, onTheWay = onTheWay + 1)
    }
    action("server charges", { onTheWay > 0 }) {
        copy(onTheWay = onTheWay - 1, charges = charges + 1)
    }
    action("answer arrives", { screen == "waiting" && onTheWay == 0 }) {
        copy(screen = "paid")
    }
    action("connection drops", { screen == "waiting" }) {
        copy(screen = "ready")
    }

    always("the user pays at most once") { charges <= 1 }
    canReach("a finished payment") { screen == "paid" }
    mayStop { screen == "paid" || taps == 2 }
}

@Test
fun payRulesHold() {
    println(paySpec.check())
}
```

`onTheWay` counts the requests that the server has not handled yet. `taps < 2` keeps the counters bounded, and two taps are enough to show the problem. `mayStop` allows `taps == 2` because the spec ends there, not the app:

```text
RULE_BROKEN
rule: the user pays at most once
order:
  start: Pay(screen=ready, taps=0, onTheWay=0, charges=0)
  1. tap Pay: Pay(screen=waiting, taps=1, onTheWay=1, charges=0)
  2. server charges: Pay(screen=waiting, taps=1, onTheWay=0, charges=1)
  3. connection drops: Pay(screen=ready, taps=1, onTheWay=0, charges=1)
  4. tap Pay: Pay(screen=waiting, taps=2, onTheWay=1, charges=1)
  5. server charges: Pay(screen=waiting, taps=2, onTheWay=0, charges=2)
do: Show the order to the user. Change the actions, or ask the user whether the rule is right. Do not weaken the rule alone.

states: 13
```

The server took the second tap for a new payment. Send the same payment ID with both taps, and let the server charge once for each ID. The spec has no ID. `charges = 1` stands for that behavior:

```kotlin
action("server charges", { onTheWay > 0 }) {
    copy(onTheWay = onTheWay - 1, charges = 1)
}
```

```text
PASSED: all 13 states, 16 transitions, depth 6
```

You have not written any code yet, but you know what the server must do. The spec assumes that behavior. It does not prove that the server has it.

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

- **Only what you wrote is checked.** A pass says nothing about events that are missing from the spec, or about more items than the spec has. `checkCode` also tries only what the spec allows. To check that the code refuses something, such as a second tap, add an action that keeps the state.
- **States must be immutable and compare by value.** Use `data class` and `sealed` types with every value in the constructor. States behind a difference that `equals` ignores are not checked.
- **The order of a `Set` or `Map` must not matter.** kt-la compares up to 100,000 other orders of equal states. Beyond that it can miss a problem. The printed result says so, so always print it.
- **`guaranteed` is your assumption.** Nothing checks that the server really answers.
- **`checkCode` can pass wrong code if it does not finish, or if runs affect each other.** Call it directly in the test body, because a `launch` can hide that it was cancelled. Make new objects in `create`, and do not share a coroutine scope that the code cancels.

[All limits](docs/limits.md) also covers changes in place, time and random numbers, and what `checkCode` does not see.

## Use it with a coding agent

[`skills/kt-la/SKILL.md`](skills/kt-la/SKILL.md) teaches a coding agent to turn requirements into a spec, to ask you about the cases that they do not decide, and not to weaken a rule to get a pass. Copy the `skills/kt-la` folder into the skills folder of your project, such as `.claude/skills`.

## How it relates to TLA+

kt-la has the same purpose as [TLA+](https://lamport.azurewebsites.net/tla/tla.html), but you do not write TLA+ syntax: a spec is plain Kotlin and runs as a unit test. kt-la is a separate project and not an official tool of the TLA+ project.

**kt-la-plus** checks Kotlin code against a TLA+ spec that you already have. It does not read TLA+ files. It reads the state graph that TLC, the model checker of TLA+, writes for the spec. It is a separate module for the JVM, and the "plus" is the one of TLA+: `testImplementation("io.github.l2hyunwoo:kt-la-plus:0.2.0")`. See [Check Kotlin code against a TLA+ spec](docs/tla.md).

## License

[Apache License 2.0](LICENSE)
