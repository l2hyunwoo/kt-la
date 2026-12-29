// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.internal

import io.github.l2hyunwoo.ktla.Action
import io.github.l2hyunwoo.ktla.SpecBuilder

/** Checks each `eventually`. Uses only the answers stored in [visits], so it never runs a condition again. */
internal fun <S : Any> checkGoals(spec: SpecBuilder<S>, visits: List<Visit<S>>, report: Report) {
    if (spec.eventually.isEmpty()) return
    val runs = EndlessRuns(visits, spec.actions.filter { it.guaranteed })
    spec.eventually.forEachIndexed { i, goal ->
        if (visits.none { it.after[i] }) {
            report.add(Code.NOT_REACHED, "goal: ${goal.name}\nstate: its `after` is never true")
        } else {
            runs.find(i)?.let { report.add(Code.MAY_NEVER_END, "goal: ${goal.name}\n${describe(it, i)}") }
        }
    }
}

private fun <S> describe(run: EndlessRun<S>, goal: Int): String {
    val wayIn = listOf(run.start.order()) + lines(run.path, run.start.depth)
    val waiting = "then: waiting since ${waitingSince(run, goal)}"
    val ending = if (run.loop.isEmpty()) {
        listOf("$waiting, it can stay here forever, ${whyItStays(run.path.lastOrNull()?.to ?: run.start)}")
    } else {
        listOf("$waiting, these steps can repeat forever") + lines(run.loop, run.start.depth + run.path.size) +
            avoided(run).map { "  ${it.name} is guaranteed only while it can change the state, and here it sometimes cannot" }
    }
    return (wayIn + ending).joinToString("\n")
}

/** The guaranteed actions that are possible somewhere in the loop but not taken. */
private fun <S> avoided(run: EndlessRun<S>): List<Action<S>> {
    val taken = run.loop.map { it.action }
    return run.loop.flatMap { step -> step.to.moves.map { it.action } }.distinct().filter { it.guaranteed && it !in taken }
}

private fun <S> lines(steps: List<Step<S>>, before: Int) = steps.mapIndexed { i, step -> line(before + i + 1, step.action, step.to.state) }

/** The first step where `after` holds and the goal is not reached from there on. */
private fun <S> waitingSince(run: EndlessRun<S>, goal: Int): String {
    val states = run.start.path() + run.path.map { it.to }
    val lastReached = states.indexOfLast { it.reached[goal] }
    val step = states.withIndex().first { (step, visit) -> step > lastReached && visit.after[goal] }.index
    return if (step == 0) "the start" else "step $step"
}

private fun <S> whyItStays(end: Visit<S>): String = if (end.moves.isEmpty()) "nothing can change this state" else "none of these is guaranteed: ${end.moves.joinToString { it.action.name }}"
