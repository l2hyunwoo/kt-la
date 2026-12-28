package io.github.l2hyunwoo.ktla

import io.github.l2hyunwoo.ktla.internal.Exploration
import io.github.l2hyunwoo.ktla.internal.runCode

/**
 * Describes a system by its [initial] states and by everything that can happen to them.
 *
 * States must be immutable and compare by value: use `data class` and `sealed` types with every value in the constructor.
 * For a sealed state, name the type: `spec<Screen>(Screen.Loading) { ... }`.
 */
public fun <S : Any> spec(initial: S, vararg otherInitial: S, build: SpecBuilder<S>.() -> Unit): Spec<S> =
    Spec(listOf(initial) + otherInitial, SpecBuilder<S>().apply(build).apply { closed = true })

/** A description of a system. Make one with [spec]. */
public class Spec<S : Any> internal constructor(
    private val initial: List<S>,
    private val definition: SpecBuilder<S>,
) {
    /** Visits every reachable state, or throws [SpecError] with the shortest order of actions that leads to each problem. */
    public fun check(maxStates: Int = 1_000_000): CheckResult = Exploration(initial, definition, maxStates).run()

    /**
     * Does [check], then drives real code through every transition of the spec and compares the states.
     *
     * [create] makes new code in the initial state for each transition, and [observe] reads the state that the code shows.
     * Give each new code its own objects and coroutine scope, because what one run leaves behind can hide a bug in the next.
     *
     * [observe] may suspend. While it does, other coroutines run and can change the code, so read all values after the last
     * suspension, or the result can mix two moments. If it never returns, the check never ends: `runTest` fails after its timeout.
     *
     * Call this directly in the test body: a cancellation passes through it, and a `launch` around it would swallow that.
     * Only what the spec allows is tried. To check that the code refuses something, add an action that keeps the state.
     */
    public suspend fun <C> checkCode(
        create: suspend () -> C,
        observe: suspend (C) -> S,
        maxStates: Int = 1_000_000,
        drive: CodeDriver<C>.() -> Unit,
    ): CheckResult {
        val exploration = Exploration(initial, definition, maxStates)
        val checked = exploration.run()
        exploration.runCode(create, observe, CodeDriver<C>().apply(drive).apply { closed = true })
        return checked
    }
}
