// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

import io.github.l2hyunwoo.ktla.internal.Exploration
import io.github.l2hyunwoo.ktla.internal.Step
import io.github.l2hyunwoo.ktla.internal.Visit
import io.github.l2hyunwoo.ktla.internal.Walk
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class WalkTest {
    private fun explore(edges: List<List<Int>>): List<Visit<Int>> {
        val definition = SpecBuilder<Int>().apply {
            repeat(edges.maxOf { it.size }) { i -> action("$i", { i < edges[this].size }) { edges[this][i] } }
            mayStop { true }
        }
        val exploration = Exploration(listOf(0), definition, 1_000)
        runCatching { exploration.run() } // An action that never happens does not matter here.
        return exploration.visits
    }

    private fun runs(visits: List<Visit<Int>>): List<List<Step<Int>>> {
        val walk = Walk(visits)
        return generateSequence { walk.start()?.let { start -> start + generateSequence { walk.goOn() }.flatten() } }.toList()
    }

    @Test
    fun takesEveryStepInRunsWithoutJumps() {
        repeat(2_000) { seed ->
            val random = Random(seed)
            val size = random.nextInt(1, 9)
            val visits = explore(List(size) { List(random.nextInt(0, 4)) { random.nextInt(size) } })
            val runs = runs(visits)
            for (run in runs) {
                var at = visits.first()
                for (step in run) {
                    assertTrue(at.steps.any { it.action === step.action && it.to === step.to }, "seed $seed jumps at $at")
                    at = step.to
                }
            }
            val taken = runs.flatMap { run -> run.runningFold(visits.first() to "") { (at, _), step -> step.to to "${at.state} ${step.action.name}" }.drop(1).map { it.second } }.toSet()
            assertEquals(visits.sumOf { it.steps.size }, taken.size, "seed $seed")
        }
    }

    @Test
    fun startsOnceIfEveryStateCanBeReachedAgain() {
        val runs = runs(explore(List(50) { at -> listOf((at + 1) % 50, 0, at) }))
        assertEquals(1, runs.size)
    }

    @Test
    fun startsAgainOnlyForStepsThatCannotBeReached() {
        assertEquals(listOf(2, 1), runs(explore(listOf(listOf(1, 2), listOf(3), emptyList(), emptyList()))).map { it.size })
    }

    @Test
    fun hasNothingToTakeWithoutActions() {
        val visits = explore(listOf(emptyList(), listOf(0)))
        assertSame(null, Walk(visits).start())
    }
}
