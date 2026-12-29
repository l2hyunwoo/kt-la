---
name: kt-la
description: Write a Kotlin spec with kt-la, check every state it can reach, find gaps in requirements, and check that real code follows the spec. Use when requirements describe states, orders of events, retries, payments, sessions, sync or concurrency, and before or after you write such code in a Kotlin project.
---

# kt-la

A spec lists what the state is, what can happen, and what must always be true. `check()` visits every state that the spec can reach. Your job is to find the cases that the requirements do not decide, and to let the user decide them.

## Rules

1. Run `check()` and read its output. Never claim a result that you did not run.
2. Do not weaken, delete or narrow a rule, add `mayStop`, or add `guaranteed` to get a pass, unless the user agreed. A failure is usually a gap in the requirements, not a mistake in the rule.
3. When the requirements do not decide a case, show the user the printed order in plain words and ask. Do not choose silently.
4. `INCOMPLETE` is not a pass.

## Setup

Add `io.github.l2hyunwoo:kt-la` to the test dependencies: `commonTest` in a multiplatform module, `testImplementation` in an Android or JVM module. `runTest` in step 4 also needs `org.jetbrains.kotlinx:kotlinx-coroutines-test`. Use the versions that the project already has, or the latest ones.

## 1. Turn requirements into a spec

- **State**: a `data class` with every value in the constructor. Use enums or `sealed` types for phases. Keep only what the rules need. Bound every counter and list.
- **Actions**: one for each thing that a user, the server, the clock or the system can do, also failures, repeats, late answers and cancels. `enabled` says when it can happen in reality, not when you want it to happen. If a user can tap a button twice, allow it.
- **Rules**: one `always` for each "must" and "never". Copy the words of the requirement into the name.
- **Reachability**: a `canReach` for each important result, so that rules do not pass because nothing happens.
- **Past**: if what happened before matters, put it into the state, for example `resent: Boolean`. Two states that are equal are one state for kt-la.
- **Interruptions**: for code that saves or has a screen, ask if the app may die at any moment, and add that as an action.
- **Endings**: a `mayStop` for the states where the requirements let the flow end. An `eventually` for each "must finish".

Write down every requirement that you could not map, and every action that you added yourself.

```kotlin
import io.github.l2hyunwoo.ktla.spec

enum class Payment { Unpaid, Paid, Refunded }
data class Order(val payment: Payment = Payment.Unpaid, val shipped: Boolean = false)

val orderSpec = spec(Order()) {
    action("pay", { payment == Payment.Unpaid }) { copy(payment = Payment.Paid) }
    action("ship", { payment == Payment.Paid && !shipped }) { copy(shipped = true) }
    action("refund", { payment == Payment.Paid }) { copy(payment = Payment.Refunded) }

    always("a refunded order is not shipped") { !(payment == Payment.Refunded && shipped) }
    canReach("a refund") { payment == Payment.Refunded }
    mayStop { payment == Payment.Refunded || shipped }
}

@Test
fun orderRulesHold() {
    println(orderSpec.check())
}
```

For several items, make one action for each with a `for` loop: `for (id in listOf("a", "b")) action("pay $id", ...) { ... }`. Two or three items are usually enough.

`eventually("a sent request ends", after = { phase == "sent" }) { phase == "done" }` fails if the state can stay or repeat forever. Any action may stay away forever unless it has `guaranteed = true`, which means that it certainly happens if it stays possible. That is a fact about the real world, so ask the user.

In a state, do not use time, random numbers, outside variables, mutable collections, or the order of a `Set` or `Map` (`first()`, `toList()`). To choose any element, make one action for each element.

## 2. Read a failure

Each problem starts with a code. `order:` shows how to reach it. For a failure in a long run, the order may be longer than the shortest one.

| Code | What to do |
|---|---|
| `RULE_BROKEN` | Show the order and ask what should happen. Then change the action that the user decided on. |
| `STUCK` | No action can change the state any more. Ask if the flow may end here. If yes, add it to `mayStop`. If no, an action is missing. |
| `NOT_REACHED` | An action is missing or its `enabled` is too strict. For `goal:`, the `after` never holds. |
| `NEVER_HAPPENS` | Fix the `enabled` of the action, or remove the action. |
| `MAY_NEVER_END` | Read `then:`. Ask which actions certainly happen, or add the missing limit or timeout. |
| `NOT_REPEATABLE` | Make the state immutable, and remove time, randomness, outside variables and `Set` or `Map` order. |
| `THREW` | Fix the block named in `in:` so that it handles this state. |
| `INCOMPLETE` | Bound counters and lists. Nothing is proven yet. |
| `BAD_SPEC` | Fix the names or the `on(...)` list. For `checkCode`, use one initial state. |
| `CODE_DIFFERS` | The code shows `code:` instead of the last state in `order:`. Fix the code, or ask if the spec is wrong. If the message says that the shortest way works, look for something that an earlier step left behind, such as a timer. |

## 3. Prove that the spec can fail

A pass is worth something only if the spec can fail. After it passes:

1. Remove one condition from an `enabled` that protects a rule, and run it. The rule must break.
2. Put the condition back and run it again.
3. If nothing broke, the rule does not test that condition. Fix the rule or the actions.

Do this at least once for each `always`.

## 4. Check the real code

```kotlin
@Test
fun codeFollowsSpec() = runTest {
    println(
        orderSpec.checkCode(create = { OrderViewModel() }, observe = { it.toOrder() }) {
            on("pay") { it.pay() }
            on("ship") { it.ship() }
            on("refund") { it.refund() }
        },
    )
}
```

- Every action needs one `on`. Use fakes for the server and the clock, and drive them from `on`.
- `create` must make new objects each time. Do not share a coroutine scope that the code cancels.
- If the code opens files, a database or a screen, end it with `close = { it.close() }`, which goes after `observe`.
- On a device, add `fewStarts = true` so that the screen does not open for every transition. Leave it out everywhere else, because it checks less.
- Finish asynchronous work inside `on`, for example with `runCurrent()`. Never repeat `observe` until it shows the expected state: that hides bugs.
- Call `checkCode` directly in the test body, not inside `launch`.
- `observe` must read what the code really holds. Do not compute the expected state in it. If it suspends, read all values after the last suspension.
- Only what the spec allows is tried. To check that the code refuses something, add an action that keeps the state: `action("ship twice", { shipped }) { this }`.

## 5. Report

Tell the user:

- each gap as a short story in the order of events, and your question about it
- the rules in plain words, and the actions and assumptions that you added
- the printed line, such as `PASSED: all 4 states, 3 transitions, depth 2`, and what is outside the spec
