// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.internal

import io.github.l2hyunwoo.ktla.SpecBuilder

/**
 * States that equal an explored state but print differently, such as a Set in another order.
 *
 * Only the first of several equal states is explored, so the others must not lead anywhere else.
 */
internal class Lookalikes<S : Any>(private val spec: SpecBuilder<S>, private val report: Report, private val max: Int) {
    private class Twins<S>(val explored: Visit<S>, val other: Visit<S>)

    private val waiting = mutableListOf<Twins<S>>()
    private val texts = hashMapOf<Visit<S>, MutableSet<Long>>()
    private var count = 0

    var skippedSome = false
        private set

    /** Keeps every lookalike up to [max], and after that only one for each state, because a Set of n elements has n! orders. */
    fun add(explored: Visit<S>, other: Visit<S>) {
        if (other.textHash == explored.textHash) return
        val seen = texts.getOrPut(explored) { mutableSetOf() }
        if (other.textHash in seen) return
        if (count >= max && seen.isNotEmpty()) {
            skippedSome = true
        } else {
            seen += other.textHash
            count++
            waiting += Twins(explored, other)
        }
    }

    fun requireSameBehavior() {
        while (waiting.isNotEmpty()) {
            // The newest first, so that a difference gets to the end of the spec before the limit.
            val twins = waiting.removeAt(waiting.lastIndex)
            requireSameAnswers(twins)
            val next = twins.explored.steps.map { it to twins.compare(it.action.name, it.action.next) }
            requireUnchanged(twins)
            next.forEach { (step, state) -> add(step.to, Visit(state, state.toString(), twins.other, step.action)) }
        }
    }

    private fun requireSameAnswers(twins: Twins<S>) {
        (spec.always + spec.canReach).forEach { twins.compare(it.name, it.holds) }
        spec.eventually.forEach {
            twins.compare(it.name, it.after)
            twins.compare(it.name, it.reached)
        }
        spec.actions.forEach { twins.compare(it.name, it.enabled) }
        if (twins.explored.moves.isEmpty()) twins.compare("mayStop") { spec.mayStop.any { it(this) } }
    }

    /** Finds a change in place that the search did not see, because only this order makes it or because the search had its answer already. */
    private fun requireUnchanged(twins: Twins<S>) {
        if (twins.other.isUnchanged && twins.explored.isUnchanged) return
        report.stop(Code.NOT_REPEATABLE, "in: a condition or an action changes the state in place\n${twins.other.order()}")
    }

    /** Returns the result for the other state. */
    private fun <T> Twins<S>.compare(name: String, block: S.() -> T): T {
        val result = report.call(other, name) { other.state.block() }
        if (result != report.call(explored, name) { explored.state.block() }) {
            report.stop(Code.NOT_REPEATABLE, "in: $name gives different results for equal states\nstate: ${explored.state}\nstate: ${other.state}\n${other.order()}")
        }
        return result
    }
}
