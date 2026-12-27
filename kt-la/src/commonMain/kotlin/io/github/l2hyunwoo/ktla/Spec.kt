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
}

public class SpecBuilder<S : Any> internal constructor() {
    internal val actions = mutableListOf<Action<S>>()
    internal val always = mutableListOf<Condition<S>>()
    internal val canReach = mutableListOf<Condition<S>>()
    internal val mayStop = mutableListOf<S.() -> Boolean>()
    internal var closed = false

    private fun requireOpen() = check(!closed) { "Add to the spec only in the spec { } block, not inside its conditions or actions." }

    /** Something that can happen in every state where [enabled] holds. [next] returns the state after it. */
    public fun action(name: String, enabled: S.() -> Boolean = { true }, next: S.() -> S) {
        requireOpen()
        actions += Action(name, enabled, next)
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

    /** States where it is fine that nothing more can happen. Without it, every such state is a problem. */
    public fun mayStop(state: S.() -> Boolean) {
        requireOpen()
        mayStop += state
    }
}

public class Checked internal constructor(
    public val states: Int,
    public val transitions: Int,
    public val depth: Int,
) {
    override fun toString(): String = "PASSED: all $states states, $transitions transitions, depth $depth"
}

public class SpecError internal constructor(message: String) : AssertionError(message)

internal class Action<S>(val name: String, val enabled: S.() -> Boolean, val next: S.() -> S)

internal class Condition<S>(val name: String, val holds: S.() -> Boolean)
