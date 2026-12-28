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
            twins.explored.steps.forEach { step ->
                val next = twins.compare(step.action.name, step.action.next)
                add(step.to, Visit(next, next.toString(), twins.other, step.action))
            }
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

    /** Returns the result for the other state. */
    private fun <T> Twins<S>.compare(name: String, block: S.() -> T): T {
        val result = report.call(other, name) { other.state.block() }
        if (result != report.call(explored, name) { explored.state.block() }) {
            report.stop(Code.NOT_REPEATABLE, "in: $name gives different results for equal states\nstate: ${explored.state}\nstate: ${other.state}\n${other.order()}")
        }
        return result
    }
}
