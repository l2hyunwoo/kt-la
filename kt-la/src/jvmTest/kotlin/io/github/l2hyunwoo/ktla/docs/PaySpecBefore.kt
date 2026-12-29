// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.docs

import io.github.l2hyunwoo.ktla.spec
import kotlin.test.Test

/** The second example of the readme. The answer to a payment is lost, and the second tap charges again. */
internal abstract class PaySpecBefore {
    data class Pay(
        val screen: String = "ready",
        val taps: Int = 0,
        val onTheWay: Int = 0,
        val charges: Int = 0,
    )

    val paySpec = spec(Pay()) {
        action("tap Pay", { screen == "ready" && taps < 2 }) {
            copy(screen = "waiting", taps = taps + 1, onTheWay = onTheWay + 1)
        }
        action("server charges", { onTheWay > 0 }) {
            copy(onTheWay = onTheWay - 1, charges = charges + 1)
        }
        action("answer arrives", { screen == "waiting" && onTheWay == 0 }) {
            copy(screen = "paid")
        }
        action("connection drops", { screen == "waiting" }) {
            copy(screen = "ready")
        }

        always("the user pays at most once") { charges <= 1 }
        canReach("a finished payment") { screen == "paid" }
        mayStop { screen == "paid" || taps == 2 }
    }

    @Test
    fun payRulesHold() {
        println(paySpec.check())
    }
}
