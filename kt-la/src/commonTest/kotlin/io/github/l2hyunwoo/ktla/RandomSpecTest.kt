// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla

import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Compares `check` with slow answers that share no code with it, to find specs that pass but should not. */
class RandomSpecTest {
    private val random = Random(1)

    private fun messageOf(spec: Spec<*>): String = try {
        spec.check().toString()
    } catch (error: SpecError) {
        error.message!!
    }

    private class Graph(val next: List<List<Int?>>, val guaranteed: List<Boolean>, val after: List<Boolean>, val reached: List<Boolean>) {
        private val actions = guaranteed.indices

        private fun reachable(from: Set<Int>, inside: (Int) -> Boolean): Set<Int> {
            val found = from.toMutableSet()
            while (found.addAll(found.flatMap { next[it].filterNotNull() }.filter(inside))) Unit
            return found
        }

        /** Tries every set of states as the states that a run visits forever. */
        fun mayNeverEnd(): Boolean {
            val starts = reachable(setOf(0)) { true }.filter { after[it] && !reached[it] }.toSet()
            val waiting = reachable(starts) { !reached[it] }.toList()
            return (1 until (1 shl waiting.size)).any { mask ->
                val states = waiting.filterIndexed { i, _ -> mask shr i and 1 == 1 }.toSet()
                states.all { reachable(setOf(it)) { to -> to in states } == states } && actions.all { action ->
                    !guaranteed[action] || states.any { next[it][action].let { to -> to == null || to == it || to in states } }
                }
            }
        }
    }

    @Test
    fun eventuallyAgreesWithTryingEverySetOfStates() {
        val answers = List(1_000) {
            val size = random.nextInt(1, 7)
            val density = random.nextDouble(0.2, 0.9)
            val actions = random.nextInt(1, 5)
            fun flags(count: Int, share: Double) = List(count) { random.nextDouble() < share }
            val graph = Graph(
                next = List(size) { List(actions) { if (random.nextDouble() < density) random.nextInt(size) else null } },
                guaranteed = flags(actions, 0.7),
                after = flags(size, 0.5),
                reached = flags(size, 0.3),
            )
            val spec = spec(0) {
                for (a in 0 until actions) action("$a", { graph.next[this][a] != null }, graph.guaranteed[a]) { graph.next[this][a]!! }
                eventually("goal", { graph.after[this] }) { graph.reached[this] }
                mayStop { true }
            }
            graph.mayNeverEnd().also { assertEquals(it, "MAY_NEVER_END" in messageOf(spec), "${graph.next} ${graph.guaranteed} ${graph.after} ${graph.reached}") }
        }
        assertTrue(answers.count { it } in 200..800)
    }

    private data class Room(val joined: Set<String> = emptySet(), val ready: Map<String, Boolean> = emptyMap(), val phase: Int = 0, val host: String? = null)

    private class Move(val name: String, val enabled: Room.() -> Boolean, val next: Room.() -> Room)

    private fun moves(): List<Move> {
        fun phases() = (0..1).filter { random.nextDouble() < 0.8 }
        val names = listOf("a", "b", "c").take(random.nextInt(2, 4))
        val gathering = names.flatMap { name ->
            val join = phases()
            val ready = phases()
            listOf(
                Move("join $name", { host == null && phase in join && name !in joined }) { copy(joined = joined + name) },
                Move("ready $name", { host == null && phase in ready && name in joined && name !in this.ready }) { copy(ready = this.ready + (name to true)) },
            )
        }
        val fromMap = random.nextBoolean()
        val choose = listOf<(Collection<String>) -> String>({ it.first() }, { it.last() }, { it.min() }).random(random)
        val count = random.nextInt(1, names.size + 1)
        val start = Move("start", { host == null && ready.size >= count }) { copy(host = choose(if (fromMap) ready.keys else joined)) }
        return (gathering + start + Move("next phase", { phase == 0 }) { copy(phase = 1) }).shuffled(random)
    }

    /** Explores every order of every state, and looks for two equal states with different next states. */
    private fun dependsOnOrder(moves: List<Move>): Boolean {
        val nextStates = mutableMapOf<Room, List<Room?>>()
        val texts = mutableSetOf(Room().toString())
        val queue = ArrayDeque(listOf(Room()))
        while (queue.isNotEmpty()) {
            val state = queue.removeFirst()
            val next = moves.map { if (it.enabled(state)) it.next(state) else null }
            if (nextStates.getOrPut(state) { next } != next) return true
            next.filterNotNull().filterTo(queue) { texts.add(it.toString()) }
        }
        return false
    }

    @Test
    fun everyDependenceOnTheOrderOfASetIsFound() {
        val answers = List(200) {
            val moves = moves()
            val spec = spec(Room()) {
                moves.forEach { action(it.name, it.enabled, next = it.next) }
                mayStop { true }
            }
            dependsOnOrder(moves).also { assertEquals(it, "NOT_REPEATABLE" in messageOf(spec), "${moves.map { move -> move.name }}") }
        }
        assertTrue(answers.count { it } in 40..160)
    }

    private class Machine(val next: List<List<Int?>>) {
        var state = 0
        fun run(action: Int) {
            state = next[state][action]!!
        }
    }

    @Test
    fun everyWrongTransitionOfTheCodeIsFound() = runTest {
        var wrongCodes = 0
        repeat(100) {
            val size = random.nextInt(2, 7)
            val actions = random.nextInt(1, 4)
            val next = List(size) { List(actions) { if (random.nextDouble() < 0.6) random.nextInt(size) else null } }
            val spec = spec(0) {
                for (a in 0 until actions) action("$a", { next[this][a] != null }) { next[this][a]!! }
                mayStop { true }
            }
            if ("PASSED" !in messageOf(spec)) return@repeat
            suspend fun check(code: List<List<Int?>>, ran: MutableSet<Pair<Int, Int>> = mutableSetOf()) = spec.checkCode({ Machine(code) }, { it.state }) {
                for (a in 0 until actions) on("$a") { ran += it.state to a; it.run(a) }
            }

            val ran = mutableSetOf<Pair<Int, Int>>()
            assertEquals(check(next, ran).transitions, ran.size)
            for ((state, action) in ran) {
                val wrong = next.map { it.toMutableList() }
                wrong[state][action] = (next[state][action]!! + random.nextInt(1, size)) % size
                val message = assertFailsWith<SpecError> { check(wrong) }.message!!
                assertTrue(message.startsWith("CODE_DIFFERS") && message.contains("\ncode: ${wrong[state][action]}\n"), message)
                wrongCodes++
            }
        }
        assertTrue(wrongCodes > 200)
    }
}
