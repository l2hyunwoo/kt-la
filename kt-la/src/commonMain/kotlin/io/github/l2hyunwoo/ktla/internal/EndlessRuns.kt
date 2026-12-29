// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.internal

import io.github.l2hyunwoo.ktla.Action

/** Goes from the state [start] along [path], then stops there if [loop] is empty, or repeats [loop] forever. */
internal class EndlessRun<S>(val start: Visit<S>, val path: List<Step<S>>, val loop: List<Step<S>>)

/**
 * Finds runs that never reach a goal, as TLA+ decides `after ~> reached` under weak fairness of each action in [guaranteed]:
 * a run may avoid such an action forever only if the action keeps becoming impossible.
 *
 * An action that leaves the state as it is counts as impossible there, as in TLA+.
 */
internal class EndlessRuns<S>(private val visits: List<Visit<S>>, private val guaranteed: List<Action<S>>) {
    /** By the index of a visit, as every other array and list here. */
    private val moves = visits.map { it.moves }

    /** Returns the run with the shortest way into a stop or a loop, or null if every run gets to the goal with this number. */
    fun find(goal: Int): EndlessRun<S>? {
        val from = IntArray(visits.size) { NONE }
        val via = arrayOfNulls<Step<S>>(visits.size)
        val waiting = shortestFirst(goal, from, via)
        val component = components(waiting, goal)
        val endless = waiting.groupBy { component[it] }.filterValues { canStayIn(it, component) }.keys
        val end = waiting.firstOrNull { component[it] in endless } ?: return null

        val states = generateSequence(end) { state -> from[state].takeIf { it != NONE } }.toList().asReversed()
        return EndlessRun(visits[states.first()], states.drop(1).map { via[it]!! }, loop(end, component))
    }

    /** Every state a run can be in while it waits for the goal, by the length of the whole run up to it. */
    private fun shortestFirst(goal: Int, from: IntArray, via: Array<Step<S>?>): List<Int> {
        val starts = ArrayDeque(visits.indices.filter { visits[it].after[goal] && !visits[it].reached[goal] })
        val length = IntArray(visits.size) { NONE }
        starts.forEach { length[it] = visits[it].depth }
        val queue = ArrayDeque<Int>()
        val found = mutableListOf<Int>()
        while (true) {
            val startIsNext = starts.isNotEmpty() && (queue.isEmpty() || visits[starts.first()].depth <= length[queue.first()])
            val at = (if (startIsNext) starts else queue).removeFirstOrNull() ?: return found
            found += at
            for (step in moves[at]) {
                val to = step.to.index
                if (step.to.reached[goal] || length[to] != NONE) continue
                length[to] = length[at] + 1
                from[to] = at
                via[to] = step
                queue += to
            }
        }
    }

    private fun canStayIn(states: List<Int>, component: IntArray): Boolean = guaranteed.all { action ->
        states.any { state ->
            val step = moves[state].firstOrNull { it.action == action }
            step == null || component[step.to.index] == component[state]
        }
    }

    /** A closed walk from [end] that treats every guaranteed action fairly. Empty if the run may simply stop at [end]. */
    private fun loop(end: Int, component: IntArray): List<Step<S>> {
        val loop = mutableListOf<Step<S>>()
        fun at() = loop.lastOrNull()?.to?.index ?: end
        for (action in guaranteed) {
            val fair = isImpossible(action, end) || loop.any { it.action == action || isImpossible(action, it.to.index) }
            if (!fair) loop += walk(at(), component) { it.action == action || isImpossible(action, it.to.index) }
        }
        if (at() != end) loop += walk(at(), component) { it.to.index == end }
        return loop
    }

    private fun isImpossible(action: Action<S>, state: Int) = moves[state].none { it.action == action }

    /** The shortest walk inside the component of [start] whose last step is [wanted]. */
    private fun walk(start: Int, component: IntArray, wanted: (Step<S>) -> Boolean): List<Step<S>> {
        val came = mutableMapOf<Int, Pair<Int, Step<S>>>()
        val queue = ArrayDeque(listOf(start))
        while (true) {
            val at = queue.removeFirst()
            for (step in moves[at]) {
                val to = step.to.index
                if (component[to] != component[start]) continue
                if (wanted(step)) {
                    val before = generateSequence(came[at]) { (from) -> came[from] }.map { it.second }.toList().asReversed()
                    return before + step
                }
                if (to != start && to !in came) {
                    came[to] = at to step
                    queue += to
                }
            }
        }
    }

    /** Tarjan's strongly connected components of [states], where the goal is not reached, without recursion because runs can be long. */
    private fun components(states: List<Int>, goal: Int): IntArray {
        val component = IntArray(visits.size) { NONE }
        val index = IntArray(visits.size) { NONE }
        val low = IntArray(visits.size)
        val nextMove = IntArray(visits.size)
        val open = mutableListOf<Int>()
        val calls = mutableListOf<Int>()
        var count = 0

        fun enter(state: Int) {
            index[state] = count
            low[state] = count++
            open += state
            calls += state
        }

        for (root in states) {
            if (index[root] == NONE) enter(root)
            while (calls.isNotEmpty()) {
                val state = calls.last()
                if (nextMove[state] < moves[state].size) {
                    val to = moves[state][nextMove[state]++].to.index
                    when {
                        visits[to].reached[goal] -> Unit
                        index[to] == NONE -> enter(to)
                        component[to] == NONE -> low[state] = minOf(low[state], index[to])
                    }
                } else {
                    calls.removeAt(calls.lastIndex)
                    calls.lastOrNull()?.let { low[it] = minOf(low[it], low[state]) }
                    if (low[state] == index[state]) {
                        do {
                            val member = open.removeAt(open.lastIndex)
                            component[member] = state
                        } while (member != state)
                    }
                }
            }
        }
        return component
    }

    private companion object {
        const val NONE = -1
    }
}
