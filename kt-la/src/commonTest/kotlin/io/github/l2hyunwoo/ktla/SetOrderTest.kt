// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

import io.github.l2hyunwoo.ktla.internal.Exploration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private data class Room(val waiting: Set<String> = emptySet(), val ready: Boolean = false, val closed: Boolean = false, val served: String? = null)

private data class Lobby(val joined: Set<String> = emptySet(), val ready: Set<String> = emptySet(), val host: String? = null)

private data class Team(val names: Set<String> = emptySet(), val log: MutableList<String> = mutableListOf())

class SetOrderTest {
    @Test
    fun detectsAChangeInPlaceThatOnlyAnotherOrderMakes() {
        fun check(rule: (Team) -> Unit = {}, next: (Team) -> Unit = {}) = problem(initial = Team()) {
            for (x in listOf("a", "b")) action("add $x", { x !in names }) { copy(names = names + x) }
            action("again") { also(next) }
            always("rule") { rule(this); true }
            mayStop { true }
        }.take(2)
        val logIfOther: (Team) -> Unit = { if (it.names.firstOrNull() == "b" && it.names.size == 2) it.log += "b" }
        val expected = listOf("NOT_REPEATABLE", "in: a condition or an action changes the state in place")
        assertEquals(expected, check(rule = logIfOther))
        assertEquals(expected, check(next = logIfOther))
    }

    @Test
    fun detectsResultsThatDependOnTheOrderOfASet() {
        fun check(build: SpecBuilder<Set<String>>.() -> Unit) = problem(initial = emptySet<String>()) {
            for (x in listOf("a", "b")) action("add $x", { x !in this && size < 2 }) { this + x }
            mayStop { size >= 2 }
            build()
        }.take(8)
        fun differs(name: String) = listOf(
            "NOT_REPEATABLE",
            "in: $name gives different results for equal states",
            "state: [a, b]",
            "state: [b, a]",
            "order:",
            "  start: []",
            "  1. add b: [b]",
            "  2. add a: [b, a]",
        )
        assertEquals(differs("take"), check { action("take", { size == 2 }) { setOf(first(), "x", "y") } })
        assertEquals(differs("take"), check { action("take", { size == 2 && first() == "b" }) { this } })
        assertEquals(differs("rule"), check { always("rule") { size < 2 || first() == "a" } })
        assertEquals(differs("goal"), check { canReach("goal") { size == 2 && first() == "a" } })
        assertEquals(differs("goal"), check { eventually("goal", after = { size == 2 && first() == "b" }) { false } })
        assertEquals(differs("goal"), check { eventually("goal") { size == 2 && first() == "b" } })
        assertEquals(
            differs("mayStop"),
            problem(initial = emptySet<String>()) {
                for (x in listOf("a", "b")) action("add $x", { x !in this }) { this + x }
                mayStop { size == 2 && first() == "a" }
            }.take(8),
        )
    }

    @Test
    fun detectsAnOrderThatMattersOnlyLater() {
        fun check(names: List<String>) = problem(initial = Room()) {
            for (x in names) action("join $x", { !closed && x !in waiting }) { copy(waiting = waiting + x) }
            action("prepare", { waiting.size == names.size && !ready }) { copy(ready = true) }
            action("close", { !closed && ready && waiting.size == names.size }) { copy(closed = true) }
            action("serve first", { closed && served == null }) { copy(served = waiting.first()) }
            mayStop { served != null }
        }.take(2)
        val expected = listOf("NOT_REPEATABLE", "in: serve first gives different results for equal states")
        assertEquals(expected, check(listOf("a", "b")))
        assertEquals(expected, check(listOf("Aa", "BB")))
        assertEquals(expected, check(listOf("a", "b", "c")))
    }

    @Test
    fun detectsTheOrderOfOneOfTwoSets() {
        val names = listOf("a", "b", "c")
        val found = problem(initial = Lobby()) {
            for (x in names) {
                action("join $x", { x !in joined }) { copy(joined = joined + x) }
                action("ready $x", { x in joined && x !in ready }) { copy(ready = ready + x) }
            }
            action("start", { host == null && ready.size == names.size }) { copy(host = joined.first()) }
            mayStop { host != null }
        }
        assertEquals(listOf("NOT_REPEATABLE", "in: start gives different results for equal states"), found.take(2))
    }

    @Test
    fun checksOneOtherOrderOfEachStateBeyondTheLimit() {
        fun run(choose: Set<String>.() -> String) = runCatching {
            val build = SpecBuilder<Lobby>().apply {
                for (x in listOf("a", "b", "c")) action("join $x", { x !in joined }) { copy(joined = joined + x) }
                action("start", { host == null && joined.size == 2 }) { copy(host = joined.choose()) }
                mayStop { true }
            }
            Exploration(listOf(Lobby()), build, maxStates = 1_000, maxLookalikes = 0).run()
        }
        assertTrue("NOT_REPEATABLE" in run { first() }.exceptionOrNull()!!.message!!)
        val passed = run { min() }.getOrThrow().toString()
        assertTrue(passed.startsWith("PASSED: all 13 states, 18 transitions, depth 4. Equal states had too many orders"), passed)
    }

    @Test
    fun checksEachOrderOfASetOnce() {
        fun ruleCalls(names: List<String>, maxLookalikes: Int): Int {
            var calls = 0
            val build = SpecBuilder<Room>().apply {
                for (x in names) action("join $x", { x !in waiting }) { copy(waiting = waiting + x) }
                action("toggle") { copy(ready = !ready) }
                always("counts") { calls++ >= 0 }
            }
            Exploration(listOf(Room()), build, maxStates = 1_000, maxLookalikes).run()
            return calls
        }
        // One call for each state, and two for each other order: one for the order and one for the state it equals.
        assertEquals(8 + 2 * 2, ruleCalls(listOf("a", "b"), maxLookalikes = 100))
        assertEquals(16 + 2 * 16, ruleCalls(listOf("a", "b", "c"), maxLookalikes = 100))
        assertEquals(16 + 2 * 8, ruleCalls(listOf("a", "b", "c"), maxLookalikes = 0))
    }

    @Test
    fun detectsAnEndThatDependsOnTheOrderOfASet() {
        val found = problem(initial = emptySet<String>()) {
            for (x in listOf("a", "b")) action("add $x", { x !in this }) { this + x }
            action("tap again") { this }
            mayStop { first() == "a" }
        }
        assertEquals(listOf("NOT_REPEATABLE", "in: mayStop gives different results for equal states"), found.take(2))
    }

    @Test
    fun acceptsSetsBuiltInAnyOrder() {
        val checked = spec(emptySet<String>()) {
            for (x in listOf("a", "b", "c")) action("add $x", { x !in this }) { this + x }
            mayStop { size == 3 }
        }.check()
        assertEquals("PASSED: all 8 states, 12 transitions, depth 3", checked.toString())
    }

    @Test
    fun acceptsSetsBuiltInAnyOrderInsideALoop() {
        val checked = spec(Room()) {
            for (x in listOf("a", "b", "c")) action("join $x", { x !in waiting }) { copy(waiting = waiting + x) }
            action("toggle") { copy(ready = !ready) }
        }.check()
        assertEquals("PASSED: all 16 states, 40 transitions, depth 4", checked.toString())
    }
}
