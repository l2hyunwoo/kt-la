// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

import io.github.l2hyunwoo.ktla.Delivery.Ready
import io.github.l2hyunwoo.ktla.Delivery.Shipped
import io.github.l2hyunwoo.ktla.Payment.Paid
import io.github.l2hyunwoo.ktla.Payment.Refunded
import io.github.l2hyunwoo.ktla.Payment.Unpaid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private enum class Payment { Unpaid, Paid, Refunded }
private enum class Delivery { Ready, Shipped }
private data class Order(val payment: Payment = Unpaid, val delivery: Delivery = Ready)

private fun orderSpec(canRefund: Order.() -> Boolean) = spec(Order()) {
    action("pay", { payment == Unpaid }) { copy(payment = Paid) }
    action("ship", { payment == Paid && delivery == Ready }) { copy(delivery = Shipped) }
    action("refund", canRefund) { copy(payment = Refunded) }

    always("a refunded order is not shipped") { !(payment == Refunded && delivery == Shipped) }
    canReach("a refund") { payment == Refunded }
    mayStop { payment == Refunded || delivery == Shipped }
}

class OrderTest {
    @Test
    fun findsRefundAfterShipping() {
        val error = assertFailsWith<SpecError> { orderSpec { payment == Paid }.check() }
        assertEquals(
            """
            RULE_BROKEN
            rule: a refunded order is not shipped
            order:
              start: Order(payment=Unpaid, delivery=Ready)
              1. pay: Order(payment=Paid, delivery=Ready)
              2. ship: Order(payment=Paid, delivery=Shipped)
              3. refund: Order(payment=Refunded, delivery=Shipped)
            do: Show the order to the user. Change the actions, or ask the user whether the rule is right. Do not weaken the rule alone.

            states: 5
            """.trimIndent(),
            error.message,
        )
    }

    @Test
    fun passesWhenOnlyUnshippedOrdersAreRefunded() {
        val checked = orderSpec { payment == Paid && delivery == Ready }.check()
        assertEquals("PASSED: all 4 states, 3 transitions, depth 2", checked.toString())
    }
}
