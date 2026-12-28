package io.github.l2hyunwoo.ktla.internal

import io.github.l2hyunwoo.ktla.CodeDriver
import kotlin.coroutines.cancellation.CancellationException

/** Takes new code along the shortest way to each transition, and compares the state at every step. */
internal suspend fun <S : Any, C> Exploration<S>.runCode(create: suspend () -> C, observe: suspend (C) -> S, driver: CodeDriver<C>) {
    requireDriver(driver)
    for (transition in transitions()) {
        val path = transition.path()
        val code = report.callCode(path.first(), "create") { create() }
        for (at in path) {
            if (at.action != null) report.callCode(at, "on") { driver.actions.getValue(at.action.name)(code) }
            val shown = report.callCode(at, "observe") { observe(code) }
            if (at.state != shown) report.codeDiffers(at, "$shown")
        }
    }
    requireStatesUnchanged()
}

private fun Exploration<*>.requireDriver(driver: CodeDriver<*>) {
    val names = spec.actions.map { it.name }
    val connected = driver.actions.keys
    val starts = visits.count { it.parent == null }
    val wrong = (names - connected).map { "no on(\"$it\")" } +
        (connected - names.toSet()).map { "on(\"$it\") is not an action of the spec" } +
        driver.repeated.map { "on(\"$it\") is written twice" } +
        if (starts > 1) listOf("checkCode needs one initial state, but the spec has $starts") else emptyList()
    if (wrong.isNotEmpty()) report.stop(Code.BAD_SPEC, wrong.joinToString("\n"))
}

/** Every transition of the spec, in the order found, after the initial state on its own. */
private fun <S : Any> Exploration<S>.transitions(): Sequence<Visit<S>> =
    sequenceOf(visits.first()) + visits.asSequence().flatMap { at -> at.steps.asSequence().map { Visit(it.to.state, "", at, it.action) } }

/** Code that changes an object of a spec state would otherwise always agree with it. */
private fun Exploration<*>.requireStatesUnchanged() {
    val changed = visits.firstOrNull { textHash(it.state.toString()) != it.textHash } ?: return
    report.stop(Code.NOT_REPEATABLE, "in: the code changes a state of the spec in place\nstate: ${changed.state}")
}

private suspend fun <T> Report.callCode(at: Visit<*>, name: String, block: suspend () -> T): T =
    try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        codeDiffers(at, "$name threw $error")
    }

private fun Report.codeDiffers(at: Visit<*>, code: String): Nothing = stop(Code.CODE_DIFFERS, "${at.order()}\ncode: $code")
