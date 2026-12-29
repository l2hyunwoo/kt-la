// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.internal

import io.github.l2hyunwoo.ktla.Action
import io.github.l2hyunwoo.ktla.CheckResult
import io.github.l2hyunwoo.ktla.Goal
import io.github.l2hyunwoo.ktla.SpecBuilder

/** Visits every reachable state of [spec], breadth first, so the first way to a state is a shortest one. */
internal class Exploration<S : Any>(
    private val initial: List<S>,
    val spec: SpecBuilder<S>,
    private val maxStates: Int,
    maxLookalikes: Int = 100_000,
) {
    val report = Report()

    /** Every state once, in the order found. */
    val visits = mutableListOf<Visit<S>>()
    private val known = hashMapOf<S, Visit<S>>()
    private val lookalikes = Lookalikes(spec, report, maxLookalikes)

    private val broken = mutableSetOf<String>()
    private val reached = mutableSetOf<String>()
    private val happened = mutableSetOf<String>()
    private var stuck = false
    private var transitions = 0

    fun run(): CheckResult {
        requireNames("action", spec.actions.map { it.name })
        requireNames("always", spec.always.map { it.name })
        requireNames("canReach", spec.canReach.map { it.name })
        requireNames("eventually", spec.eventually.map { it.name })

        initial.forEach { visitOf(it, null, null) }
        while (report.checkedStates < visits.size) {
            val at = visits[report.checkedStates]
            if (visits.size > maxStates) report.stop(Code.INCOMPLETE, "found more than $maxStates states at depth ${at.depth}\nlast state: ${visits.last().state}")
            visit(at)
            report.checkedStates++
        }

        lookalikes.requireSameBehavior()
        spec.canReach.filter { it.name !in reached }.forEach { report.add(Code.NOT_REACHED, "state: ${it.name}") }
        spec.actions.filter { it.name !in happened }.forEach { report.add(Code.NEVER_HAPPENS, "action: ${it.name}") }
        checkGoals(spec, visits, report)
        report.failIfAny()
        return CheckResult(visits.size, transitions, visits.last().depth, comparedEveryOrder = !lookalikes.skippedSome)
    }

    private fun requireNames(kind: String, names: List<String>) {
        val bad = names.firstOrNull { name -> name.isBlank() || names.count { it == name } > 1 } ?: return
        report.stop(Code.BAD_SPEC, "duplicate or blank $kind: '$bad'")
    }

    /** Returns the explored visit of [state], which is a new one if no equal state was found before. */
    private fun visitOf(state: S, parent: Visit<S>?, action: Action<S>?): Visit<S> {
        val first = known[state]
        if (first != null && state === first.state) return first
        val visit = Visit(state, state.toString(), parent, action)
        if (first != null) {
            lookalikes.add(first, visit)
            return first
        }
        visit.index = visits.size
        known[state] = visit
        visits += visit
        return visit
    }

    private fun visit(at: Visit<S>) {
        val unchanged = UnchangedState(at)
        checkRules(at)
        unchanged.require("always, canReach or an earlier action")
        if (spec.eventually.isNotEmpty()) {
            at.after = answers(at) { it.after }
            at.reached = answers(at) { it.reached }
            unchanged.require("eventually")
        }
        at.steps = nextStates(at, unchanged).map { (action, next) ->
            transitions++
            happened += action.name
            Step(action, visitOf(next, at, action))
        }
        if (!stuck && at.moves.isEmpty()) {
            val mayStop = spec.mayStop.any { report.call(at, "mayStop") { it(at.state) } }
            unchanged.require("mayStop")
            if (!mayStop) {
                stuck = true
                report.add(Code.STUCK, at.order())
            }
        }
    }

    private fun checkRules(at: Visit<S>) {
        spec.always.forEach { rule ->
            if (rule.name !in broken && !report.call(at, rule.name) { rule.holds(at.state) }) {
                broken += rule.name
                report.add(Code.RULE_BROKEN, "rule: ${rule.name}\n${at.order()}")
            }
        }
        spec.canReach.forEach { if (it.name !in reached && report.call(at, it.name) { it.holds(at.state) }) reached += it.name }
    }

    private fun answers(at: Visit<S>, question: (Goal<S>) -> S.() -> Boolean) = BooleanArray(spec.eventually.size) { i ->
        val goal = spec.eventually[i]
        report.call(at, goal.name) { question(goal)(at.state) }
    }

    /**
     * Runs every action once and compares the state after each call, then runs them again to compare the results.
     * Repeating a call before the comparison would hide a change that the second call undoes.
     */
    private fun nextStates(at: Visit<S>, unchanged: UnchangedState): List<Pair<Action<S>, S>> {
        fun possible() = spec.actions.filter { report.call(at, it.name) { it.enabled(at.state) } }
        fun next(action: Action<S>) = report.call(at, action.name) { action.next(at.state) }
        fun differs(action: Action<S>): Nothing = report.stop(Code.NOT_REPEATABLE, "in: ${action.name} gives a different result each time\n${at.order()}")

        val actions = possible()
        unchanged.require("enabled")
        val results = actions.map { action -> action to next(action).also { unchanged.require(action.name) } }

        val again = possible()
        (actions - again + (again - actions)).firstOrNull()?.let { differs(it) }
        results.forEach { (action, result) -> if (result != next(action)) differs(action) }
        return results
    }

    /** Finds conditions and actions that change the state of [at] instead of returning a new one. */
    private inner class UnchangedState(private val at: Visit<S>) {
        private val hash = at.state.hashCode()
        private val text = at.text.also { at.text = null }

        fun require(name: String) {
            // Different contents can share a hash: adding 0 to a HashSet keeps it.
            if (at.state.hashCode() != hash || at.state.toString() != text) {
                report.stop(Code.NOT_REPEATABLE, "in: $name changes the state in place\n${at.order()}")
            }
        }
    }
}
