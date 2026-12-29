// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.internal

import io.github.l2hyunwoo.ktla.Action

/** The transition that [action] makes to the state [to]. */
internal class Step<S>(val action: Action<S>, val to: Visit<S>)

/** A state, and the first way that the search found to it: [action] from [parent]. */
internal class Visit<S>(val state: S, text: String, val parent: Visit<S>?, val action: Action<S>?) {
    /** What the state prints when it is found. Cleared after the visit, because the text of every state takes a lot of memory. */
    var text: String? = text
    val textHash: Long = textHash(text)
    val depth: Int = if (parent == null) 0 else parent.depth + 1

    /** False if something changed the state after it was found, as far as it prints that. */
    val isUnchanged: Boolean get() = textHash(state.toString()) == textHash

    /** The position in the order found. Only explored states have one. */
    var index: Int = -1
    var steps: List<Step<S>> = emptyList()

    /** The answers of each `eventually`. */
    var after: BooleanArray = none
    var reached: BooleanArray = none

    /** The steps that change the state. A step that keeps it is not progress. */
    val moves: List<Step<S>> get() = steps.filter { it.to !== this }

    fun path(): List<Visit<S>> = generateSequence(this) { it.parent }.toList().asReversed()

    /** The steps of [path]. */
    fun way(): List<Step<S>> = path().drop(1).map { Step(it.action!!, it) }

    fun order(): String = order(path().first(), way())
}

/** Lists the steps of [way] after the first [leftOut] steps, which nobody could read. */
internal fun <S> order(start: Visit<S>, way: List<Step<S>>, leftOut: Int = 0): String {
    val head = listOf("order:", "  start: ${start.state}") + if (leftOut > 0) listOf("  ... $leftOut steps") else emptyList()
    return (head + way.mapIndexed { i, step -> line(leftOut + i + 1, step.action, step.to.state) }).joinToString("\n")
}

internal fun <S> line(number: Int, action: Action<S>, state: S): String = "  $number. ${action.name}: $state"

// String.hashCode is the same for "[Aa, BB]" and "[BB, Aa]".
private fun textHash(text: String): Long = text.fold(0L) { hash, char -> hash * 1_000_003 + char.code }

private val none = BooleanArray(0)
