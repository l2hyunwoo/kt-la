// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

@file:OptIn(ExperimentalCoroutinesApi::class)

package io.github.l2hyunwoo.ktla.docs

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test

/** The view model cancels the earlier request. */
internal abstract class SearchCodeAfter : SearchSpecAfter() {
    class SearchViewModel(
        private val scope: CoroutineScope,
        private val load: suspend (String) -> String,
    ) {
        var typed: String? = null
        var shown: String? = null

        private var request: Job? = null

        fun type(text: String) {
            typed = text
            request?.cancel()
            request = scope.launch { shown = load(text) }
        }
    }

    class Screen(scope: CoroutineScope) {
        private val answers = mutableMapOf<String, CompletableDeferred<String>>()
        private val model = SearchViewModel(scope) { text -> answers.getValue(text).await() }

        fun type(text: String) {
            answers[text] = CompletableDeferred()
            model.type(text)
        }

        fun answer(text: String) {
            answers.getValue(text).complete(text)
        }

        fun state() = Search(model.typed, answers.filterValues { it.isActive }.keys, model.shown)
    }

    @Test
    fun codeFollowsSpec() = runTest {
        val result = searchSpec.checkCode(
            create = { Screen(backgroundScope) },
            observe = { it.state() },
        ) {
            for (q in listOf("c", "ca")) {
                on("type $q") { it.type(q); runCurrent() }
                on("answer $q") { it.answer(q); runCurrent() }
            }
        }
        println(result)
    }
}
