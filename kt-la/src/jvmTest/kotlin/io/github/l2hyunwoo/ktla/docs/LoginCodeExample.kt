// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.docs

import io.github.l2hyunwoo.ktla.spec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
internal abstract class LoginCodeExample {
    data class Code(val minutesLeft: Int = 0, val valid: Boolean = false)

    val codeSpec = spec(Code()) {
        action("send") { Code(minutesLeft = 3, valid = true) }
        action("a minute passes", { minutesLeft > 0 }) {
            Code(minutesLeft - 1, valid = minutesLeft > 1)
        }
    }

    class LoginCode(private val scope: CoroutineScope) {
        var valid = false

        fun send() {
            valid = true
            scope.launch {
                delay(3.minutes)
                valid = false
            }
        }
    }

    @Test
    fun codeFollowsSpec() = runTest {
        class Screen(val code: LoginCode, var end: Long)

        codeSpec.checkCode(
            create = { Screen(LoginCode(backgroundScope), end = currentTime) },
            observe = { Code(((it.end - currentTime) / 60_000).toInt(), it.code.valid) },
        ) {
            on("send") {
                it.code.send()
                it.end = currentTime + 180_000
                runCurrent()
            }
            on("a minute passes") {
                advanceTimeBy(1.minutes)
                runCurrent()
            }
        }
    }
}
