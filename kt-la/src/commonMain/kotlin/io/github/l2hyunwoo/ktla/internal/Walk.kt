// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.internal

/** Plans how one run after another takes every step of the graph, with few starts and few steps that were already taken. */
internal class Walk<S>(private val visits: List<Visit<S>>) {
    /** How many steps of each state are taken. They are taken in order. */
    private val taken = IntArray(visits.size)

    /** States that can only reach taken steps. That stays so, so no search looks at them again. */
    private val finished = BooleanArray(visits.size)

    private var firstLeft = 0
    private var here = visits.first()

    private val seenIn = IntArray(visits.size)
    private var search = 0
    private val cameFrom = arrayOfNulls<Visit<S>>(visits.size)
    private val cameBy = arrayOfNulls<Step<S>>(visits.size)

    /** Starts a new run and returns the shortest way to a step that is left and that step, or null if every step is taken. */
    fun start(): List<Step<S>>? {
        while (firstLeft < visits.size && !hasLeft(visits[firstLeft])) firstLeft++
        val target = visits.getOrNull(firstLeft) ?: return null
        return target.way() + take(target)
    }

    /** Returns the way from the last step to the nearest step that is left, or null if this run can reach none. */
    fun goOn(): List<Step<S>>? {
        search++
        val queue = ArrayDeque<Visit<S>>()
        fun see(at: Visit<S>) {
            if (finished[at.index] || seenIn[at.index] == search) return
            seenIn[at.index] = search
            queue += at
        }

        val from = here
        see(from)
        val seen = mutableListOf<Visit<S>>()
        while (queue.isNotEmpty()) {
            val at = queue.removeFirst()
            if (hasLeft(at)) return wayBack(from, at) + take(at)
            seen += at
            for (step in at.steps) {
                val to = step.to
                if (finished[to.index] || seenIn[to.index] == search) continue
                cameFrom[to.index] = at
                cameBy[to.index] = step
                see(to)
            }
        }
        seen.forEach { finished[it.index] = true }
        return null
    }

    private fun hasLeft(at: Visit<S>) = taken[at.index] < at.steps.size

    private fun take(at: Visit<S>): Step<S> = at.steps[taken[at.index]++].also { here = it.to }

    private fun wayBack(from: Visit<S>, to: Visit<S>): List<Step<S>> {
        val way = mutableListOf<Step<S>>()
        var at = to
        while (at !== from) {
            way += cameBy[at.index]!!
            at = cameFrom[at.index]!!
        }
        return way.asReversed()
    }
}
