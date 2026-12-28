package io.github.l2hyunwoo.ktla.internal

import io.github.l2hyunwoo.ktla.CodeDriver
import kotlin.coroutines.cancellation.CancellationException

/** Takes real code through every transition of the spec, and compares the state at every step. */
internal class CodeRun<S : Any, C>(
    private val exploration: Exploration<S>,
    private val create: suspend () -> C,
    private val observe: suspend (C) -> S,
    private val driver: CodeDriver<C>,
) {
    private val visits get() = exploration.visits
    private val start get() = visits.first()

    suspend fun run() {
        exploration.requireDriver(driver)
        runShortestWays()
        exploration.requireStatesUnchanged()
    }

    /** Takes new code along the shortest way to each transition, so that nothing before can hide or cause a difference. */
    private suspend fun runShortestWays() {
        for ((way, isCovered) in shortestWays()) {
            if (isCovered) continue
            val difference = runAlong(way) ?: continue
            // A way that was left out may fail earlier. Show the first and shortest one.
            for ((earlier, _) in shortestWays()) {
                if (earlier.size > difference.way.size) break
                runAgain(earlier)?.let { fail(it) }
            }
            fail(difference)
        }
    }

    /** The shortest way to each transition, in the order found, and whether the way to another transition starts with it. */
    private fun shortestWays(): Sequence<Pair<List<Step<S>>, Boolean>> = sequence {
        yield(emptyList<Step<S>>() to start.steps.isNotEmpty())
        for (at in visits) {
            val way = at.way()
            for (step in at.steps) {
                val isOnTheWayToMore = step.to.parent === at && step.to.action === step.action && step.to.steps.isNotEmpty()
                yield(way + step to isOnTheWayToMore)
            }
        }
    }

    private suspend fun runAlong(way: List<Step<S>>): Difference<S>? = runNew { code -> take(code, way) }

    /** Ignores that new code cannot be made: the failure before may have left something open, and says more. */
    private suspend fun runAgain(way: List<Step<S>>): Difference<S>? =
        runNew { code -> take(code, way) }?.takeIf { it.isInStep }

    private suspend fun runNew(steps: suspend Run.(C) -> Unit): Difference<S>? {
        val run = Run()
        val code = try {
            run.call("create") { create() }
        } catch (_: Differs) {
            return run.difference
        }
        try {
            run.compare(code)
            run.steps(code)
        } catch (_: Differs) {
            // The run keeps it.
        }
        return run.difference
    }

    private inner class Run {
        private val way = mutableListOf<Step<S>>()
        private var expected = start

        /** The first difference. */
        var difference: Difference<S>? = null
            private set

        suspend fun take(code: C, steps: List<Step<S>>) = steps.forEach { step ->
            way += step
            expected = step.to
            call("on") { driver.actions.getValue(step.action.name)(code) }
            compare(code)
        }

        suspend fun compare(code: C) {
            val shown = call("observe") { observe(code) }
            if (expected.state != shown) differ("$shown", isInStep = true)
        }

        suspend fun <T> call(name: String, block: suspend () -> T): T =
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                differ("$name threw $error", isInStep = name == "on" || name == "observe")
            }

        private fun differ(code: String, isInStep: Boolean): Nothing {
            if (difference == null) difference = Difference(way.toList(), code, isInStep)
            throw Differs()
        }
    }

    private fun fail(difference: Difference<S>): Nothing =
        exploration.report.stop(Code.CODE_DIFFERS, "${order(start, difference.way)}\ncode: ${difference.code}")
}

private class Difference<S>(val way: List<Step<S>>, val code: String, val isInStep: Boolean)

/** Ends a run after its difference is noted. */
private class Differs : Exception()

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

/** Code that changes an object of a spec state would otherwise always agree with it. */
private fun Exploration<*>.requireStatesUnchanged() {
    val changed = visits.firstOrNull { !it.isUnchanged } ?: return
    report.stop(Code.NOT_REPEATABLE, "in: the code changes a state of the spec in place\nstate: ${changed.state}")
}
