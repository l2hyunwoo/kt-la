package io.github.l2hyunwoo.ktla.internal

import io.github.l2hyunwoo.ktla.CodeDriver
import kotlin.coroutines.cancellation.CancellationException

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
