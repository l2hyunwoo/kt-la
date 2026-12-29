// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

/** Connects each action of a spec to the real code [C]. */
public class CodeDriver<C> internal constructor() {
    internal val actions = mutableMapOf<String, suspend (C) -> Unit>()
    internal val repeated = mutableSetOf<String>()
    internal var closed = false

    /**
     * Makes [action] happen in the code. Every action of the spec needs exactly one.
     *
     * Finish all work that the action starts, for example with `runCurrent()`, because the state is compared right after [run].
     */
    public fun on(action: String, run: suspend (C) -> Unit) {
        check(!closed) { "Call on(...) only in the checkCode { } block, not inside another on(...)." }
        if (actions.put(action, run) != null) repeated += action
    }
}
