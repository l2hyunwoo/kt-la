// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

private class SearchScreen(private val scope: CoroutineScope, private val cancelsEarlier: Boolean) {
    val server = mutableMapOf<String, CompletableDeferred<Unit>>()
    var query: String? = null
    var shown: String? = null
    private var request: Job? = null

    fun type(text: String) {
        query = text
        if (cancelsEarlier) request?.cancel()
        val answer = CompletableDeferred<Unit>().also { server[text] = it }
        request = scope.launch {
            answer.await()
            shown = text
        }
    }

    fun show() = Search(query, server.filterValues { it.isActive }.keys, shown)
}

class CheckCodeTest {
    private fun problem(error: SpecError): String {
        assertEquals(2, error.message!!.split("\n\n").size, error.message)
        return error.message!!.substringBefore("\ndo: ")
    }

    private suspend fun TestScope.checkSearch(cancelsEarlier: Boolean, ran: MutableSet<Pair<Search, String>> = mutableSetOf()): CheckResult = searchSpec().checkCode(create = { SearchScreen(backgroundScope, cancelsEarlier) }, observe = { it.show() }) {
        fun step(name: String, run: (SearchScreen) -> Unit) = on(name) {
            ran += it.show() to name
            run(it)
            runCurrent()
        }
        for (q in listOf("a", "ab")) {
            step("type $q") { it.type(q) }
            step("server answers $q") { it.server.getValue(q).complete(Unit) }
        }
    }

    @Test
    fun runsEveryTransitionOfCodeThatFollowsTheSpec() = runTest {
        val ran = mutableSetOf<Pair<Search, String>>()
        assertEquals("PASSED: all 8 states, 9 transitions, depth 4", checkSearch(cancelsEarlier = true, ran).toString())
        assertEquals(9, ran.size)
    }

    @Test
    fun findsAnEarlierAnswerThatIsStillShown() = runTest {
        val error = assertFailsWith<SpecError> { checkSearch(cancelsEarlier = false) }
        assertEquals(
            """
            CODE_DIFFERS
            order:
              start: Search(query=null, waiting=[], shown=null)
              1. type a: Search(query=a, waiting=[a], shown=null)
              2. type ab: Search(query=ab, waiting=[a, ab], shown=null)
              3. server answers a: Search(query=ab, waiting=[ab], shown=null)
            code: Search(query=ab, waiting=[ab], shown=a)
            """.trimIndent(),
            problem(error),
        )
        assertTrue(error.message!!.endsWith("\n\nstates: 8"))
    }

    private class Counter(var value: Int = 0)

    private val counter = spec(0) {
        action("add", { this < 2 }) { this + 1 }
        action("reset", { this == 2 }) { 0 }
        action("add when full", { this == 2 }) { this }
    }

    private suspend fun checkCounter(
        spec: Spec<Int> = counter,
        create: suspend () -> Counter = { Counter() },
        observe: suspend (Counter) -> Int = { it.value },
        addWhenFull: suspend (Counter) -> Unit = {},
        reset: suspend (Counter) -> Unit = { it.value = 0 },
    ) = spec.checkCode(create, observe) {
        on("add") { it.value++ }
        on("reset", reset)
        on("add when full", addWhenFull)
    }

    private suspend fun codeOf(block: suspend () -> Unit) = problem(assertFailsWith<SpecError> { block() }).lines().let { it.first() to it.last() }

    @Test
    fun passesCodeWithoutCoroutines() = runTest {
        assertEquals(3, checkCounter().states)
    }

    @Test
    fun runsActionsThatKeepTheState() = runTest {
        assertEquals("CODE_DIFFERS" to "code: 3", codeOf { checkCounter(addWhenFull = { it.value++ }) })
    }

    @Test
    fun checksTransitionsBackToKnownStates() = runTest {
        assertEquals("CODE_DIFFERS" to "code: 1", codeOf { checkCounter(reset = { it.value = 1 }) })
    }

    @Test
    fun checksTheInitialState() = runTest {
        val error = assertFailsWith<SpecError> { checkCounter(create = { Counter(1) }) }
        assertEquals("CODE_DIFFERS\norder:\n  start: 0\ncode: 1", problem(error))
    }

    /** The runs of [counter]: "add, add, reset", "add, add, add when full", and one that goes on through every transition. */
    private val comparisons = listOf(4, 4, 7)

    @Test
    fun comparesEveryStepOfEveryRun() = runTest {
        var shown = 0
        checkCounter(observe = { shown++; it.value })
        assertEquals(comparisons.sum(), shown)
        // Only the second step of the second run shows a wrong state.
        shown = 0
        val error = assertFailsWith<SpecError> { checkCounter(observe = { if (++shown == comparisons[0] + 2) 9 else it.value }) }
        assertEquals("CODE_DIFFERS\norder:\n  start: 0\n  1. add: 1\ncode: 9", problem(error))
    }

    @Test
    fun checksTheInitialStateOfEveryRun() = runTest {
        var shown = 0
        val error = assertFailsWith<SpecError> { checkCounter(observe = { if (++shown == comparisons[0] + 1) 9 else it.value }) }
        assertEquals("CODE_DIFFERS\norder:\n  start: 0\ncode: 9", problem(error))
    }

    @Test
    fun showsTheFirstOfTwoShortFailures() = runTest {
        val twoBugs = spec(0) {
            action("open", { this == 0 }) { 1 }
            action("wait", { this == 0 }) { 0 }
            action("close", { this == 1 }) { 0 }
        }
        val error = assertFailsWith<SpecError> {
            twoBugs.checkCode({ Counter() }, { it.value }) { for (action in listOf("open", "wait", "close")) on(action) { it.value = 9 } }
        }
        // "open" is only checked on the way to "close", which comes after "wait".
        assertEquals("CODE_DIFFERS\norder:\n  start: 0\n  1. open: 1\ncode: 9", problem(error))
    }

    @Test
    fun showsTheFirstFailureIfNewCodeCannotBeMadeAfterIt() = runTest {
        var broken = false
        val error = assertFailsWith<SpecError> {
            checkCounter(create = { if (broken) error("locked") else Counter() }, reset = { it.value = 9; broken = true })
        }
        assertEquals("CODE_DIFFERS\norder:\n  start: 0\n  1. add: 1\n  2. add: 2\n  3. reset: 0\ncode: 9", problem(error))
    }

    @Test
    fun passesOnACancellationAfterAFailure() = runTest {
        var failed = false
        val job = launch {
            checkCounter(create = { if (failed) awaitCancellation() else Counter() }, reset = { it.value = 9; failed = true })
        }
        runCurrent()
        assertTrue(failed && job.isActive)
        job.cancel()
        runCurrent()
        assertTrue(job.isCancelled && job.isCompleted)
    }

    private data class Items(val items: MutableList<Int> = mutableListOf(), val on: Boolean = false)

    @Test
    fun rejectsCodeThatChangesTheStatesOfTheSpec() = runTest {
        val start = Items()
        val spec = spec(start) {
            action("turn on", { !on }) { copy(on = true) }
            action("ignored") { this }
            mayStop { true }
        }
        val error = assertFailsWith<SpecError> {
            spec.checkCode({ arrayOf(start) }, { it[0] }) {
                on("turn on") { it[0] = it[0].copy(on = true) }
                on("ignored") { it[0].items += 1 }
            }
        }
        assertEquals(listOf("NOT_REPEATABLE", "in: the code changes a state of the spec in place"), problem(error).lines().take(2))
    }

    @Test
    fun rejectsOnInsideOn() = runTest {
        val error = assertFailsWith<SpecError> {
            spec(0) { action("stay") { this }; mayStop { true } }.checkCode({ Counter() }, { it.value }) {
                val driver = this
                on("stay") { driver.on("stay") {} }
            }
        }
        assertTrue("code: on threw" in error.message!!, error.message)
    }

    @Test
    fun createsNewCodeForEachRun() = runTest {
        val created = mutableListOf<Counter>()
        checkCounter(create = { Counter().also { created += it } })
        assertEquals(comparisons.size, created.size)
    }

    @Test
    fun reportsWhatTheCodeThrows() = runTest {
        assertEquals("CODE_DIFFERS" to "code: create threw IllegalStateException: no", simple { checkCounter(create = { error("no") }) })
        assertEquals("CODE_DIFFERS" to "code: on threw IllegalStateException: no", simple { checkCounter(reset = { error("no") }) })
        assertEquals("CODE_DIFFERS" to "code: observe threw IllegalStateException: no", simple { checkCounter(observe = { error("no") }) })
        assertEquals("CODE_DIFFERS" to "code: on threw AssertionError: no", simple { checkCounter(reset = { throw AssertionError("no") }) })
    }

    private suspend fun simple(block: suspend () -> Unit) = codeOf(block).let { (code, last) -> code to last.replace(Regex("(java|kotlin)\\.lang\\.|kotlin\\."), "") }

    @Test
    fun cancellationIsNeverAPass() {
        runTest { assertFailsWith<TimeoutCancellationException> { checkCounter(reset = { withTimeout(10) { awaitCancellation() } }) } }
        assertFailsWith<TimeoutCancellationException> { runTest { checkCounter(reset = { withTimeout(10) { awaitCancellation() } }) } }
        assertFailsWith<CancellationException> { runTest { checkCounter(reset = { throw CancellationException("no") }) } }
        assertFailsWith<CancellationException> { runTest { checkCounter(create = { throw CancellationException("no") }) } }
        assertFailsWith<CancellationException> { runTest { checkCounter(observe = { throw CancellationException("no") }) } }
    }

    /** Adds to [value] only when other coroutines get to run. */
    private class LateCounter(private val scope: CoroutineScope) {
        var value = 0
        var copy = 0

        fun add() {
            scope.launch {
                value++
                copy++
            }
        }
    }

    private val addOnce = spec(0 to 0) {
        action("add", { first == 0 }) { 1 to 1 }
        mayStop { first == 1 }
    }

    private suspend fun TestScope.checkLate(observe: suspend (LateCounter) -> Pair<Int, Int>) = addOnce.checkCode({ LateCounter(backgroundScope) }, observe) { on("add") { it.add() } }

    @Test
    fun observeSeesWhatOtherCoroutinesDidWhileItWaited() = runTest {
        assertEquals("CODE_DIFFERS" to "code: (0, 0)", codeOf { checkLate { it.value to it.copy } })
        assertEquals(2, checkLate { yield(); it.value to it.copy }.states)
    }

    @Test
    fun observeThatWaitsBetweenTwoReadsMixesTwoMoments() = runTest {
        val found = codeOf {
            checkLate {
                val value = it.value
                yield()
                value to it.copy
            }
        }
        assertEquals("CODE_DIFFERS" to "code: (0, 1)", found)
    }

    @Test
    fun observeThatNeverReturnsIsNeverAPass() {
        assertFailsWith<TimeoutCancellationException> { runTest { checkCounter(observe = { withTimeout(10) { awaitCancellation() } }) } }
        assertFailsWith<AssertionError> { runTest(timeout = 100.milliseconds) { checkCounter(observe = { awaitCancellation() }) } }
    }

    @Test
    fun doesNotTouchTheCodeUntilTheSpecAndTheNamesAreRight() = runTest {
        var created = 0
        val create = { created++; Counter() }
        val stuck = assertFailsWith<SpecError> { spec(0) { action("add", { this < 2 }) { this + 1 } }.checkCode(create, { it.value }) { on("add") { it.value++ } } }
        assertTrue(stuck.message!!.startsWith("STUCK\n"))

        suspend fun badSpec(spec: Spec<Int> = counter, drive: CodeDriver<Counter>.() -> Unit) = problem(assertFailsWith<SpecError> { spec.checkCode(create, { it.value }, drive = drive) })
        val all = listOf("add", "reset", "add when full")
        assertEquals("BAD_SPEC\nno on(\"reset\")\non(\"rest\") is not an action of the spec", badSpec { listOf("add", "rest", "add when full").forEach { on(it) {} } })
        assertEquals("BAD_SPEC\non(\"add\") is written twice", badSpec { (all + "add").forEach { on(it) {} } })
        val twoStarts = spec(0, 1) { action("stay") { this }; mayStop { true } }
        assertEquals("BAD_SPEC\ncheckCode needs one initial state, but the spec has 2", badSpec(twoStarts) { on("stay") {} })
        assertEquals(0, created)
    }

    @Test
    fun stopsAtMaxStates() = runTest {
        val error = assertFailsWith<SpecError> { counter.checkCode({ Counter() }, { it.value }, maxStates = 2) {} }
        assertTrue(error.message!!.startsWith("INCOMPLETE\n"))
    }
}
