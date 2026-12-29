// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.payment

import io.github.l2hyunwoo.ktla.SpecError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Every number here was produced by TLC 1.7.4 from the TLA+ version of this model. */
class PaymentRequestTest {
    @Test
    fun visitsAsManyStatesAsTlc() {
        assertEquals(6_489, paymentSpec(pageRepeats = false).check().states)
        assertEquals(29_049, paymentSpec(pageRepeats = true).check().states)
    }

    @Test
    fun findsTheSameShortestCounterexamplesAsTlc() {
        val expected = mapOf(
            setOf("ReleaseOnCancel") to ("CancelledDoesNotBlock" to 2),
            setOf("FailWaiting") to ("FailedWidgetHasNoWaiter" to 3),
            setOf("RejectDisposed") to ("DisposedWidgetHasNoWaiter" to 2),
            setOf("MatchOrder") to ("ResultMatchesRequest" to 5),
            setOf("FailUrlHasOrder") to ("ResultMatchesRequest" to 5),
            setOf("AcceptUnnamed", "FailUrlHasOrder") to ("WaitingRequestCanEnd" to 3),
            setOf("TrackHost") to ("WaitingRequestCanEnd" to 4),
            setOf("EndOnReload") to ("WaitingRequestCanEnd" to 7),
            setOf("PublishLate") to ("SuccessReportedOnce" to 4),
            setOf("PublishOnCancel") to ("SuccessReportedOnce" to 4),
            setOf("ReportOnce") to ("SuccessReportedOnce" to 5),
        )
        val actual = expected.mapValues { (without, broken) ->
            val message = assertFailsWith<SpecError> { paymentSpec(pageRepeats = true, without).check() }.message!!
            val problem = message.split("\n\n").single { it.startsWith("RULE_BROKEN\nrule: ${broken.first}\n") }
            broken.first to problem.lines().count { Regex("^  \\d+\\. ").containsMatchIn(it) }
        }
        assertEquals(expected, actual)
    }
}
