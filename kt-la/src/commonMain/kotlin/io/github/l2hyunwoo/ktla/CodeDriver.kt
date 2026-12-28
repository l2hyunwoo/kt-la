package io.github.l2hyunwoo.ktla

import kotlin.coroutines.cancellation.CancellationException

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

/** Takes new code along the shortest way to each transition, and compares the state at every step. */
internal suspend fun <S : Any, C> Exploration<S>.runCode(create: suspend () -> C, observe: (C) -> S, driver: CodeDriver<C>) {
    requireDriver(driver.actions.keys, driver.repeated)
    for (transition in transitions()) {
        val path = pathTo(transition)
        val code = attempt(path.first(), "create threw") { create() }
        for (at in path) {
            if (at.action != null) attempt(at, "on threw") { driver.actions.getValue(at.action)(code) }
            val shown = attempt(at, "observe threw") { observe(code) }
            if (at.state != shown) codeDiffers(at, "$shown")
        }
    }
    requireStatesUnchanged()
}

private suspend fun <S : Any, T> Exploration<S>.attempt(at: Visit<S>, failure: String, block: suspend () -> T): T =
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        codeDiffers(at, "$failure $error")
    }
