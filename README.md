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

```kotlin
enum class Payment { Unpaid, Paid, Refunded }
enum class Delivery { Ready, Shipped }
data class Order(val payment: Payment = Payment.Unpaid, val delivery: Delivery = Delivery.Ready)

val orderSpec = spec(Order()) {
    action("pay", { payment == Payment.Unpaid }) { copy(payment = Payment.Paid) }
    action("ship", { payment == Payment.Paid && delivery == Delivery.Ready }) { copy(delivery = Delivery.Shipped) }
    action("refund", { payment == Payment.Paid }) { copy(payment = Payment.Refunded) }

    always("a refunded order is not shipped") { !(payment == Payment.Refunded && delivery == Delivery.Shipped) }
    canReach("a refund") { payment == Payment.Refunded }
    mayStop { payment == Payment.Refunded || delivery == Delivery.Shipped }
}

@Test
fun orderRulesHold() {
    println(orderSpec.check())
}
```

Nobody decided what happens when a shipped order is refunded, so the test fails:

```text
RULE_BROKEN
rule: a refunded order is not shipped
order:
  start: Order(payment=Unpaid, delivery=Ready)
  1. pay: Order(payment=Paid, delivery=Ready)
  2. ship: Order(payment=Paid, delivery=Shipped)
  3. refund: Order(payment=Refunded, delivery=Shipped)
do: Show the order to the user. Change the actions, or ask the user whether the rule is right. Do not weaken the rule alone.

states: 5
```

Add `delivery == Delivery.Ready` to the condition of `refund`, and the test prints `PASSED: all 4 states, 3 transitions, depth 2`.

| In `spec { }` | Meaning |
|---|---|
| `action(name, enabled, guaranteed) { next }` | Something that can happen while `enabled` holds. The block returns the next state. |
| `always(rule) { }` | Must hold in every state. |
| `canReach(name) { }` | Must hold in at least one state, so that rules do not pass only because the spec is too narrow. |
| `eventually(name, after) { }` | Once `after` holds, this must hold then or later. |
| `mayStop { }` | States where it is fine that no action can change the state any more. Any other such state is a failure. |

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

## Check the real code

```kotlin
@Test
fun codeFollowsSpec() = runTest {
    val checked = orderSpec.checkCode(create = { OrderViewModel() }, observe = { it.toOrder() }) {
        on("pay") { it.pay() }
        on("ship") { it.ship() }
        on("refund") { it.refund() }
    }
    println(checked)
}
```

`checkCode` first checks the spec. Then, for each transition of the spec, it creates new code, takes it there along the shortest way, and compares `observe` with the spec state at every step. The first difference fails with `CODE_DIFFERS`.

- `checkCode` is a `suspend` function. `runTest` in the example comes from `kotlinx-coroutines-test`.
- Call it directly in the test body. If the check is cancelled inside a `launch`, the coroutine hides that and the test passes.
- Give each new code its own objects and coroutine scope. What one run leaves behind can hide a bug in the next.
- Finish asynchronous work inside `on`, for example with `runCurrent()`. The state is compared right after `on` returns.
- Every transition runs from the start, so a spec with thousands of steps in a row takes long.

## Failures

`check` and `checkCode` throw `SpecError`, an `AssertionError`. The message lists every problem found, and each problem starts with one of these codes and ends with what to do next.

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
- States must be immutable and compare by value. Use `data class` and `sealed` types with every value in the constructor. If `equals` ignores a difference, the states behind that difference are not checked.
- Do not read the order of a `Set` or `Map`, for example with `first()`. kt-la compares up to 100,000 other orders and reports `NOT_REPEATABLE` if they matter. Beyond that it can miss one, and the printed result says so. Print the result to see it. An order that `toString` does not show is not found.
- Do not change a state in place. Most changes are reported as `NOT_REPEATABLE`, but not a change that is undone, or that neither `hashCode` nor `toString` shows.
- Do not use time, random numbers or outside variables. `enabled` and `action` blocks run twice to find them. The other blocks do not.
- An `eventually` that already holds wherever `after` holds passes without a warning.
- `guaranteed` is your assumption. Nothing checks that the server really answers.

**The code**

- Work that is still running when `on` and `observe` return is not seen.
- Each transition runs along one shortest way. A bug that needs another way, and that `observe` does not show, can be missed.
- Only actions that the spec allows are tried. To check that the code refuses something, add an action that keeps the state.
- `guaranteed` and `eventually` are not checked in the code.
- A bug can stay hidden if runs share something, such as a coroutine scope that one of them cancels.
- Cancellation passes through `checkCode` unchanged. If something hides it, such as a `launch`, the check did not finish but the test passes.

## Use it with a coding agent

[`skills/kt-la/SKILL.md`](skills/kt-la/SKILL.md) teaches a coding agent to turn requirements into a spec, to ask you about the cases that they do not decide, and not to weaken a rule to get a pass. Copy the `skills/kt-la` folder into the skills folder of your project, such as `.claude/skills`.

## License

[Apache License 2.0](LICENSE)
