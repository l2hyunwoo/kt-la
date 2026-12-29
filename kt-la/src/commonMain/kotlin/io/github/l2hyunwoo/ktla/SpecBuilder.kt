// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

/** The parts of a spec: what can happen, and what must be true. */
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

    /** A rule: [holds] must be true in every reachable state. */
    public fun always(name: String, holds: S.() -> Boolean) {
        requireOpen()
        always += Condition(name, holds)
    }

    /** [holds] must be true in at least one reachable state, so that rules cannot pass because the spec is too narrow. */
    public fun canReach(name: String, holds: S.() -> Boolean) {
        requireOpen()
        canReach += Condition(name, holds)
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

    /**
     * Where [holds] is true, it is fine that no action can change the state any more. Every other such state is a problem.
     *
     * If you write more than one, a state needs only one of them.
     */
    public fun mayStop(holds: S.() -> Boolean) {
        requireOpen()
        mayStop += holds
    }
}

internal class Action<S>(val name: String, val enabled: S.() -> Boolean, val guaranteed: Boolean, val next: S.() -> S)

internal class Condition<S>(val name: String, val holds: S.() -> Boolean)

internal class Goal<S>(val name: String, val after: S.() -> Boolean, val reached: S.() -> Boolean)
