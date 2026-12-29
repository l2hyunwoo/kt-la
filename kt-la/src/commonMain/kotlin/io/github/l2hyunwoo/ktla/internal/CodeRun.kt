package io.github.l2hyunwoo.ktla.internal

import io.github.l2hyunwoo.ktla.CodeDriver
import kotlin.coroutines.Continuation
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.intrinsics.intercepted
import kotlin.coroutines.intrinsics.startCoroutineUninterceptedOrReturn
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn

/** Takes real code through every transition of the spec, and compares the state at every step. */
internal class CodeRun<S : Any, C>(
    private val exploration: Exploration<S>,
    private val create: suspend () -> C,
    private val observe: suspend (C) -> S,
    private val close: suspend (C) -> Unit,
    private val driver: CodeDriver<C>,
) {
    private val visits get() = exploration.visits
    private val start get() = visits.first()

    suspend fun run(fewStarts: Boolean) {
        exploration.requireDriver(driver)
        if (!fewStarts) runShortestWays()
        runWalk(isShortestWayChecked = !fewStarts)
        exploration.requireStatesUnchanged()
    }

    /** Takes new code along the shortest way to each transition, so that nothing before can hide or cause a difference. */
    private suspend fun runShortestWays() {
        for ((way, isCovered) in shortestWays()) {
            if (isCovered) continue
            val difference = runAlong(way) ?: continue
            if (!difference.isInStep) fail(difference)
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

    /** Goes from transition to transition with the same code, which finds what the code still keeps from earlier steps. */
    private suspend fun runWalk(isShortestWayChecked: Boolean) {
        val walk = Walk(visits)
        var next = walk.start() ?: if (isShortestWayChecked) return else emptyList()
        while (true) {
            val difference = runNew(keeps = 1_000) { code ->
                take(code, next)
                while (true) take(code, walk.goOn() ?: break)
            }
            if (difference != null) fail(shortened(difference, tooFew = if (isShortestWayChecked) 1 else 0), needsEarlierSteps = isShortestWayChecked && difference.isInStep && difference.way.size > 1)
            next = walk.start() ?: return
        }
    }

    /** Finds how many of the last steps are enough to fail after the shortest way to them. [tooFew] is known not to be enough. */
    private suspend fun shortened(difference: Difference<S>, tooFew: Int): Difference<S> {
        if (!difference.isInStep) return difference
        val way = difference.way
        var shortest = difference
        var low = tooFew
        var high = way.size
        while (high - low > 1) {
            val size = if (high == way.size) minOf(maxOf(low * 2, 1), high - 1) else (low + high) / 2
            val from = way.size - size
            val again = runAgain(way[from - 1].to.way() + way.drop(from))
            if (again == null) low = size else high = size
            if (again != null && again.way.size < shortest.leftOut + shortest.way.size) shortest = again
        }
        return shortest
    }

    private suspend fun runAlong(way: List<Step<S>>): Difference<S>? = runNew { code -> take(code, way) }

    /** Ignores that new code cannot be made or closed: the failure before may have left something open, and says more. */
    private suspend fun runAgain(way: List<Step<S>>): Difference<S>? =
        runNew(ignoresClose = true) { code -> take(code, way) }?.takeIf { it.isInStep }

    private suspend fun runNew(keeps: Int = Int.MAX_VALUE, ignoresClose: Boolean = false, steps: suspend Run.(C) -> Unit): Difference<S>? {
        val run = Run(keeps)
        val code = try {
            run.call("create") { create() }
        } catch (_: Differs) {
            return run.difference
        }
        val failure = try {
            run.compare(code)
            run.steps(code)
            null
        } catch (error: Throwable) {
            error
        }
        try {
            run.call("close") { if (failure is CancellationException) closeAfterCancellation(code) else close(code) }
        } catch (error: Throwable) {
            // The first failure says more.
            if (failure == null && !ignoresClose && error !is Differs) throw error
        }
        if (failure != null && failure !is Differs) throw failure
        return run.difference
    }

    /** Remembers the last steps. A walk through a large spec has too many to keep them all. */
    private inner class Run(private val keeps: Int) {
        private val way = ArrayDeque<Step<S>>()
        private var leftOut = 0
        private var expected = start

        /** The first difference. */
        var difference: Difference<S>? = null
            private set

        suspend fun take(code: C, steps: List<Step<S>>) = steps.forEach { step ->
            if (way.size == keeps) {
                way.removeFirst()
                leftOut++
            }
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
            if (difference == null) difference = Difference(way.toList(), leftOut, code, isInStep)
            throw Differs()
        }
    }

    /** The job of the caller is cancelled and would stop [close] at its first suspension, so this runs without it. */
    private suspend fun closeAfterCancellation(code: C): Unit = suspendCoroutineUninterceptedOrReturn { caller ->
        val dispatcher = caller.context[ContinuationInterceptor] ?: EmptyCoroutineContext
        suspend { close(code) }.startCoroutineUninterceptedOrReturn(Continuation(dispatcher) { caller.intercepted().resumeWith(it) })
    }

    private fun fail(difference: Difference<S>, needsEarlierSteps: Boolean = false): Nothing = exploration.report.stop(
        Code.CODE_DIFFERS,
        "${order(start, difference.way, difference.leftOut)}\ncode: ${difference.code}",
        hint = if (needsEarlierSteps) " The shortest way to the last step works, so the code keeps something from an earlier step that the state does not show." else "",
    )
}

/** The steps of a run up to the one where the code differs, without the first [leftOut]. */
private class Difference<S>(val way: List<Step<S>>, val leftOut: Int, val code: String, val isInStep: Boolean)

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
