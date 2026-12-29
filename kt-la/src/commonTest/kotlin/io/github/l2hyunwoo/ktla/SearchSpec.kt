// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

internal data class Search(val query: String? = null, val waiting: Set<String> = emptySet(), val shown: String? = null)

internal fun searchSpec(serverAnswers: Boolean = true) = spec(Search()) {
    action("type a", { query == null }) { copy(query = "a", waiting = waiting + "a") }
    action("type ab", { query == "a" }) { copy(query = "ab", waiting = waiting + "ab") }
    for (q in listOf("a", "ab")) {
        action("server answers $q", { q in waiting }, guaranteed = serverAnswers) { copy(waiting = waiting - q, shown = if (q == query) q else shown) }
    }
    always("shows only the last query") { shown == null || shown == query || (query == "ab" && shown == "a") }
    eventually("the last query is shown", after = { query == "ab" }) { shown == "ab" }
    mayStop { waiting.isEmpty() }
}
