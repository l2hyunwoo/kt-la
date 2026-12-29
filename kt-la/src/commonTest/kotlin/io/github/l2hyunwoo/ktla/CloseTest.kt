// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CloseTest {
    private val counter = spec(0) {
        action("add", { this < 3 }) { this + 1 }
        action("reset", { this > 0 }) { 0 }
    }

    private class Counter(var value: Int = 0)

    private val open = mutableSetOf<Counter>()
    private var created = 0
    private var closed = 0

    private suspend fun checkCounter(
        fewStarts: Boolean,
        create: () -> Unit = {},
        reset: suspend (Counter) -> Unit = { it.value = 0 },
        close: suspend (Counter) -> Unit = {},
    ) = counter.checkCode(
        create = { create(); created++; Counter().also { open += it } },
        observe = { it.value },
        close = { assertTrue(open.remove(it), "closed twice"); close(it); closed++ },
        fewStarts = fewStarts,
    ) {
        on("add") { it.value++ }
        on("reset", reset)
    }

    private fun inBothModes(test: suspend TestScope.(fewStarts: Boolean) -> Unit) = runTest {
        for (fewStarts in listOf(false, true)) test(fewStarts)
    }

    @Test
    fun closesEveryRun() = inBothModes { fewStarts ->
        checkCounter(fewStarts)
        assertTrue(open.isEmpty())
        assertEquals(created, closed)
    }

    @Test
    fun startsOnceWithFewStarts() = runTest {
        checkCounter(fewStarts = true)
        assertEquals(1, created)
    }

    @Test
    fun checksTheInitialStateWithoutActions() = inBothModes { fewStarts ->
        val still = spec(0) { mayStop { true } }
        val error = assertFailsWith<SpecError> { still.checkCode({ 1 }, { it }, close = { closed++ }, fewStarts = fewStarts) {} }
        assertContains(error.message!!, "code: 1")
        assertTrue(closed > 0)
    }

    @Test
    fun closesRunsThatFail() = inBothModes { fewStarts ->
        assertFailsWith<SpecError> { checkCounter(fewStarts, reset = { it.value = 9 }) }
        assertFailsWith<SpecError> { checkCounter(fewStarts, reset = { error("no") }) }
        assertTrue(open.isEmpty())
    }

    @Test
    fun finishesToCloseARunThatIsCancelled() = inBothModes { fewStarts ->
        cancelOnceStarted { started ->
            checkCounter(fewStarts, reset = { started.complete(Unit); awaitCancellation() }, close = { delay(100) })
        }
        assertTrue(open.isEmpty())
        assertEquals(created, closed)
    }

    private suspend fun cancelOnceStarted(block: suspend (CompletableDeferred<Unit>) -> Unit) = coroutineScope {
        val started = CompletableDeferred<Unit>()
        val job = launch { block(started) }
        started.await()
        job.cancelAndJoin()
    }

    @Test
    fun finishesToCloseARunThatTimesOut() = inBothModes { fewStarts ->
        assertFailsWith<TimeoutCancellationException> { withTimeout(50) { checkCounter(fewStarts, reset = { awaitCancellation() }, close = { delay(100) }) } }
        assertTrue(open.isEmpty())
        assertEquals(created, closed)
    }

    @Test
    fun closesInTheContextOfTheTest() = inBothModes { fewStarts ->
        val test = currentCoroutineContext().job
        checkCounter(fewStarts, close = { assertEquals(test, currentCoroutineContext().job) })
    }

    @Test
    fun canFinishCleanupWhenAnActionCancelsAndReturns() = inBothModes { fewStarts ->
        var released = 0
        created = 0
        val job = launch {
            checkCounter(fewStarts, reset = {
                it.value = 0
                currentCoroutineContext().cancel()
            }, close = {
                withContext(NonCancellable) {
                    delay(1)
                    released++
                }
            })
        }
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(created > 0)
        assertEquals(created, released)
    }

    @Test
    fun stopsIfItIsCancelledWhileItCloses() = inBothModes { fewStarts ->
        created = 0
        val job = launch(start = CoroutineStart.LAZY) { checkCounter(fewStarts, close = { currentCoroutineContext().cancel(); delay(1) }) }
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(1, created)
    }

    @Test
    fun keepsTheFirstFailure() = inBothModes { fewStarts ->
        var locked = false
        val afterLock = assertFailsWith<SpecError> {
            checkCounter(fewStarts, create = { check(!locked) { "locked" } }, reset = { it.value = 9 }, close = { if (it.value == 9) locked = true })
        }
        assertContains(afterLock.message!!, "reset: 0\ncode: 9")
        val afterTimeout = assertFailsWith<SpecError> { checkCounter(fewStarts, reset = { it.value = 9 }, close = { withTimeout(5) { awaitCancellation() } }) }
        assertContains(afterTimeout.message!!, "reset: 0\ncode: 9")
    }

    @Test
    fun showsTheStepsBeforeAFailureToClose() = inBothModes { fewStarts ->
        var starts = 0
        var attempts = 0
        val error = assertFailsWith<SpecError> {
            checkCounter(fewStarts, create = { starts++ }, close = { attempts++; error("leak $attempts") })
        }
        assertEquals(1, starts)
        assertEquals(1, attempts)
        assertContains(error.message!!, "leak 1")
        assertContains(error.message!!, "  1. add: 1\n")
    }

    @Test
    fun doesNotCloseWhatWasNotCreated() = inBothModes { fewStarts ->
        var attempts = 0
        val error = assertFailsWith<SpecError> { checkCounter(fewStarts, create = { attempts++; error("no") }) }
        assertEquals(1, attempts)
        assertContains(error.message!!, "  start: 0\ncode: create threw")
        assertEquals(0, closed)
    }
}
