// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.time.Duration.Companion.minutes

/** Bugs that need an earlier step which the state does not show. */
class LongRunTest {
    private data class Code(val minutesLeft: Int = 0, val valid: Boolean = false)

    private val codeSpec = spec(Code()) {
        action("send") { Code(3, true) }
        action("a minute passes", { minutesLeft > 0 }) { Code(minutesLeft - 1, minutesLeft > 1) }
    }

    private class LoginCode(private val scope: CoroutineScope, private val cancelsTimer: Boolean) {
        var valid = false
        private var timer: Job? = null

        fun send() {
            valid = true
            if (cancelsTimer) timer?.cancel()
            timer = scope.launch {
                delay(3.minutes)
                valid = false
            }
        }
    }

    @Test
    fun findsATimerThatIsStillRunning() = runTest {
        class Screen(val code: LoginCode, var end: Long = currentTime)
        suspend fun check(cancelsTimer: Boolean) = codeSpec.checkCode(
            create = { Screen(LoginCode(backgroundScope, cancelsTimer)) },
            observe = { Code(((it.end - currentTime) / 60_000).toInt(), it.code.valid) },
        ) {
            on("send") { it.code.send(); it.end = currentTime + 180_000; runCurrent() }
            on("a minute passes") { advanceTimeBy(1.minutes); runCurrent() }
        }

        check(cancelsTimer = true)
        val message = assertFailsWith<SpecError> { check(cancelsTimer = false) }.message!!
        assertEquals(
            """
            CODE_DIFFERS
            order:
              start: Code(minutesLeft=0, valid=false)
              1. send: Code(minutesLeft=3, valid=true)
              2. a minute passes: Code(minutesLeft=2, valid=true)
              3. send: Code(minutesLeft=3, valid=true)
              4. a minute passes: Code(minutesLeft=2, valid=true)
              5. a minute passes: Code(minutesLeft=1, valid=true)
            code: Code(minutesLeft=1, valid=false)
            """.trimIndent(),
            message.substringBefore("\ndo: "),
        )
        assertContains(message, "The shortest way to the last step works, so the code keeps something from an earlier step")
    }

    private class Counter(var value: Int = 0, var resets: Int = 0)

    private val counter = spec(0) {
        action("add", { this < 9 }) { this + 1 }
        action("reset", { this > 0 }) { 0 }
    }

    private fun CodeDriver<Counter>.drive(add: (Counter) -> Unit = { it.value++ }, reset: (Counter) -> Unit = { it.value = 0 }) {
        on("add", add)
        on("reset") {
            it.resets++
            reset(it)
        }
    }

    @Test
    fun leavesOutTheStepsBeforeTheNeededOnes() = runTest {
        val message = assertFailsWith<SpecError> {
            counter.checkCode({ Counter() }, { it.value }) { drive(add = { it.value += if (it.resets > 0 && it.value == 5) 2 else 1 }) }
        }.message!!
        val steps = message.substringBefore("\ncode: ").lines().drop(3)
        assertEquals(1, steps.count { "reset" in it }, message)
        assertContains(message, "add: 6\ncode: 7\n")
    }

    @Test
    fun givesNoHintIfTheShortestWayFails() = runTest {
        val message = assertFailsWith<SpecError> { counter.checkCode({ Counter() }, { it.value }) { drive(reset = { it.value = 1 }) } }.message!!
        assertContains(message, "  1. add: 1\n  2. reset: 0\ncode: 1\n")
        assertFalse("shortest way" in message, message)
    }

    @Test
    fun givesNoHintIfNewCodeCannotBeMade() = runTest {
        val oneWay = spec(0) {
            action("left", { this == 0 }) { 1 }
            action("right", { this == 0 }) { 2 }
            mayStop { this > 0 }
        }
        var created = 0
        val message = assertFailsWith<SpecError> {
            // The first two runs take the shortest ways.
            oneWay.checkCode({ if (++created == 3) error("no more") else Counter() }, { it.value }) {
                on("left") { it.value = 1 }
                on("right") { it.value = 2 }
            }
        }.message!!
        assertContains(message, "  start: 0\ncode: create threw")
        assertFalse("shortest way" in message, message)
    }

    @Test
    fun keepsOnlyTheLastStepsOfALongRun() = runTest {
        val large = spec(0) {
            action("add", { this < 400 }) { this + 1 }
            action("reset", { this > 0 }) { 0 }
        }
        // Only the whole run has so many resets, so no shorter order fails.
        val message = assertFailsWith<SpecError> {
            large.checkCode({ Counter() }, { it.value }) { drive(reset = { if (it.resets < 300) it.value = 0 }) }
        }.message!!
        assertContains(message, "  start: 0\n  ... ")
        assertEquals(1_000, Regex("\n  \\d+\\. ").findAll(message).count())
    }

    @Test
    fun findsNothingInCodeThatFollowsTheSpec() = runTest {
        assertEquals(18, counter.checkCode({ Counter() }, { it.value }) { drive() }.transitions)
    }
}
