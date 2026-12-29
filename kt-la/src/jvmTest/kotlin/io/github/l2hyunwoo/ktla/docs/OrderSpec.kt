// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.docs

import io.github.l2hyunwoo.ktla.spec
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

/** The example of the skill for coding agents. */
internal abstract class OrderSpec {
    enum class Payment { Unpaid, Paid, Refunded }
    data class Order(val payment: Payment = Payment.Unpaid, val shipped: Boolean = false)

    val orderSpec = spec(Order()) {
        action("pay", { payment == Payment.Unpaid }) { copy(payment = Payment.Paid) }
        action("ship", { payment == Payment.Paid && !shipped }) { copy(shipped = true) }
        action("refund", { payment == Payment.Paid }) { copy(payment = Payment.Refunded) }

        always("a refunded order is not shipped") { !(payment == Payment.Refunded && shipped) }
        canReach("a refund") { payment == Payment.Refunded }
        mayStop { payment == Payment.Refunded || shipped }
    }

    @Test
    fun orderRulesHold() {
        println(orderSpec.check())
    }

    @Test
    fun codeFollowsSpec() = runTest {
        println(
            orderSpec.checkCode(create = { OrderViewModel() }, observe = { it.toOrder() }) {
                on("pay") { it.pay() }
                on("ship") { it.ship() }
                on("refund") { it.refund() }
            },
        )
    }

    class OrderViewModel {
        private var order = Order()

        fun pay() {
            order = order.copy(payment = Payment.Paid)
        }

        fun ship() {
            order = order.copy(shipped = true)
        }

        fun refund() {
            order = order.copy(payment = Payment.Refunded)
        }

        fun toOrder() = order
    }
}
