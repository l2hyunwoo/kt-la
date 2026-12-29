// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

import io.github.l2hyunwoo.ktla.internal.CodeRun
import io.github.l2hyunwoo.ktla.internal.Exploration

/**
 * Describes a system by its [initial] states and by everything that can happen to them.
 *
 * States must be immutable and compare by value: use `data class` and `sealed` types with every value in the constructor.
 * For a sealed state, name the type: `spec<Screen>(Screen.Loading) { ... }`.
 */
public fun <S : Any> spec(initial: S, vararg otherInitial: S, build: SpecBuilder<S>.() -> Unit): Spec<S> = Spec(listOf(initial) + otherInitial, SpecBuilder<S>().apply(build).apply { closed = true })

/** A description of a system. Make one with [spec]. */
public class Spec<S : Any> internal constructor(
    private val initial: List<S>,
    private val definition: SpecBuilder<S>,
) {
    /**
     * Visits every reachable state, and throws [SpecError] if there is a problem. A problem in a state comes with the order of
     * actions that leads there. It is the shortest one, except when equal states behave differently.
     *
     * More than [maxStates] states are a failure too, because the check did not see all of them.
     */
    public fun check(maxStates: Int = 1_000_000): CheckResult = Exploration(initial, definition, maxStates).run()

    /**
     * Does [check], then drives real code through every transition of the spec and compares the states. It does so twice: with new
     * code along the shortest way to each transition, and with the same code from transition to transition. The second finds bugs
     * that need an earlier step which the state does not show, such as a timer that was not cancelled.
     *
     * [create] makes new code in the initial state for each run. [observe] reads the state that the code shows. Make new objects
     * each time and do not share a coroutine scope that the code cancels, because what one run leaves behind can hide a bug in the
     * next. Only what the spec allows is tried. To check that the code refuses something, add an action that keeps the state.
     *
     * [observe] may suspend. While it does, other coroutines run and can change the code, so read all values after the last
     * suspension, or the result can mix two moments. If it never returns, the check never ends: `runTest` fails after its timeout.
     *
     * Call this directly in the test body: a cancellation passes through it, and a `launch` around it would swallow that.
     */
    public suspend fun <C> checkCode(
        create: suspend () -> C,
        observe: suspend (C) -> S,
        maxStates: Int = 1_000_000,
        drive: CodeDriver<C>.() -> Unit,
    ): CheckResult = checkCode(create, observe, close = {}, maxStates = maxStates, drive = drive)

    /**
     * Does the same for code that has to be closed, such as files, databases and screens.
     *
     * [close] ends the code of each run, also after a failure. It is not called if [create] throws. If the code throws a cancellation
     * exception, [close] runs with only the dispatcher. Otherwise it runs in the caller's context, where cancellation can
     * interrupt it. For suspending cleanup that must finish, use `withContext(NonCancellable)` from kotlinx.coroutines
     * inside [close] and make sure it cannot wait forever.
     *
     * With [fewStarts] only the second kind of run happens: the same code goes from transition to transition, and new code is made
     * only if no transition that is left can be reached. Use it when [create] is slow, for example for a screen on a device. It can
     * miss a bug that an earlier action hides.
     */
    public suspend fun <C> checkCode(
        create: suspend () -> C,
        observe: suspend (C) -> S,
        close: suspend (C) -> Unit,
        fewStarts: Boolean = false,
        maxStates: Int = 1_000_000,
        drive: CodeDriver<C>.() -> Unit,
    ): CheckResult {
        val exploration = Exploration(initial, definition, maxStates)
        val result = exploration.run()
        val driver = CodeDriver<C>().apply(drive).apply { closed = true }
        CodeRun(exploration, create, observe, close, driver).run(fewStarts)
        return result
    }
}
