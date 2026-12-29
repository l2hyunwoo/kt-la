// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.docs

import io.github.l2hyunwoo.ktla.spec
import kotlin.test.Test

/** Only the answer to the current text changes the screen. */
internal abstract class SearchSpecAfter {
    data class Search(
        val typed: String? = null,
        val waiting: Set<String> = emptySet(),
        val shown: String? = null,
    )

    val searchSpec = spec(Search()) {
        action("type c", { typed == null }) {
            copy(typed = "c", waiting = waiting + "c")
        }
        action("type ca", { typed == "c" }) {
            copy(typed = "ca", waiting = waiting + "ca")
        }
        for (q in listOf("c", "ca")) {
            action("answer $q", { q in waiting }) {
                copy(
                    waiting = waiting - q,
                    shown = if (q == typed) q else shown,
                )
            }
        }

        always("the last text wins") {
            waiting.isNotEmpty() || shown == typed
        }
        mayStop { waiting.isEmpty() }
    }

    @Test
    fun searchRulesHold() {
        println(searchSpec.check())
    }
}
