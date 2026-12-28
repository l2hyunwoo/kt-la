package io.github.l2hyunwoo.ktla

/**
 * Describes a system by its [initial] states and by everything that can happen to them.
 *
 * States must be immutable and compare by value: use `data class` and `sealed` types with every value in the constructor.
 * For a sealed state, name the type: `spec<Screen>(Screen.Loading) { ... }`.
 */
public fun <S : Any> spec(initial: S, vararg otherInitial: S, build: SpecBuilder<S>.() -> Unit): Spec<S> =
    Spec(listOf(initial) + otherInitial, SpecBuilder<S>().apply(build).apply { closed = true })

public class Spec<S : Any> internal constructor(
    private val initial: List<S>,
    private val definition: SpecBuilder<S>,
) {
    /** Visits every reachable state, or throws [SpecError] with the shortest order of actions that leads to each problem. */
    public fun check(maxStates: Int = 1_000_000): Checked = Exploration(initial, definition, maxStates).run()

    /**
     * Does [check], then drives real code through every transition of the spec and compares the states.
     *
     * [create] makes new code in the initial state for each transition, and [observe] reads the state that the code shows.
     * Give each new code its own objects and coroutine scope, because what one run leaves behind can hide a bug in the next.
     * Call this directly in the test body: a cancellation passes through it, and a `launch` around it would swallow that.
     * Only what the spec allows is tried. To check that the code refuses something, add an action that keeps the state.
     */
    public suspend fun <C> checkCode(
        create: suspend () -> C,
        observe: (C) -> S,
        maxStates: Int = 1_000_000,
        drive: CodeDriver<C>.() -> Unit,
    ): Checked {
        val exploration = Exploration(initial, definition, maxStates)
        val checked = exploration.run()
        exploration.runCode(create, observe, CodeDriver<C>().apply(drive).apply { closed = true })
        return checked
    }
}

public class SpecBuilder<S : Any> internal constructor() {
    internal val actions = mutableListOf<Action<S>>()
    internal val always = mutableListOf<Condition<S>>()
    internal val canReach = mutableListOf<Condition<S>>()
    internal val eventually = mutableListOf<Goal<S>>()
    internal val mayStop = mutableListOf<S.() -> Boolean>()
    internal var closed = false

    private fun requireOpen() = check(!closed) { "Add to the spec only in the spec { } block, not inside its conditions or actions." }

    /**
     * Something that can happen in every state where [enabled] holds. [next] returns the state after it.
     *
     * [guaranteed] means that it certainly happens at some point if it stays possible. Only [eventually] uses it.
     * It is your assumption about the real system, and nothing checks it.
     */
    public fun action(name: String, enabled: S.() -> Boolean = { true }, guaranteed: Boolean = false, next: S.() -> S) {
        requireOpen()
        actions += Action(name, enabled, guaranteed, next)
    }

    /** A rule that must hold in every reachable state. */
    public fun always(rule: String, holds: S.() -> Boolean) {
        requireOpen()
        always += Condition(rule, holds)
    }

    /** Must hold in at least one reachable state, so that rules cannot pass because the spec is too narrow. */
    public fun canReach(name: String, state: S.() -> Boolean) {
        requireOpen()
        canReach += Condition(name, state)
    }

    /**
     * Once [after] holds, [reached] must hold then or at some later point, whatever happens.
     *
     * An action may stay away forever unless it is `guaranteed`, and even then if it does not stay possible.
     */
    public fun eventually(name: String, after: S.() -> Boolean = { true }, reached: S.() -> Boolean) {
        requireOpen()
        eventually += Goal(name, after, reached)
    }

    /** States where it is fine that no action can change the state any more. Without it, every such state is a problem. */
    public fun mayStop(state: S.() -> Boolean) {
        requireOpen()
        mayStop += state
    }
}

public class Checked internal constructor(
    public val states: Int,
    public val transitions: Int,
    public val depth: Int,
    private val comparedEveryOrder: Boolean,
) {
    override fun toString(): String = "PASSED: all $states states, $transitions transitions, depth $depth" +
        if (comparedEveryOrder) "" else ". Equal states had too many orders to compare them all, so make sure that no condition or action reads the order of a Set or Map"
}

public class SpecError internal constructor(message: String) : AssertionError(message)

internal class Action<S>(val name: String, val enabled: S.() -> Boolean, val guaranteed: Boolean, val next: S.() -> S)

internal class Condition<S>(val name: String, val holds: S.() -> Boolean)

internal class Goal<S>(val name: String, val after: S.() -> Boolean, val reached: S.() -> Boolean)
