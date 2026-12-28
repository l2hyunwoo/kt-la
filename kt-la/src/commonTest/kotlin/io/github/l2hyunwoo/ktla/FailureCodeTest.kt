package io.github.l2hyunwoo.ktla

import io.github.l2hyunwoo.ktla.internal.Exploration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FailureCodeTest {
    private fun <S : Any> problems(maxStates: Int = 1_000, initial: S, build: SpecBuilder<S>.() -> Unit): List<String> {
        val blocks = assertFailsWith<SpecError> { spec(initial, build = build).check(maxStates) }.message!!.split("\n\n")
        assertTrue(blocks.last().startsWith("states: "))
        return blocks.dropLast(1).onEach { assertTrue("\ndo: " in it, it) }
    }

    private fun <S : Any> problem(maxStates: Int = 1_000, initial: S, build: SpecBuilder<S>.() -> Unit): List<String> =
        problems(maxStates, initial, build).single().substringBefore("\ndo: ").lines()

    @Test
    fun reportsEveryBrokenRuleAndTheStuckState() {
        val found = problems(initial = 0) {
            action("add", { this < 2 }) { this + 1 }
            always("not 1") { this != 1 }
            always("not 2") { this != 2 }
        }
        assertEquals(
            listOf(
                "RULE_BROKEN\nrule: not 1\norder:\n  start: 0\n  1. add: 1",
                "RULE_BROKEN\nrule: not 2\norder:\n  start: 0\n  1. add: 1\n  2. add: 2",
                "STUCK\norder:\n  start: 0\n  1. add: 1\n  2. add: 2",
            ),
            found.map { it.substringBefore("\ndo: ") },
        )
    }

    @Test
    fun actionsThatKeepTheStateDoNotHideThatItIsStuck() {
        val found = problem(initial = 0) {
            action("add", { this < 1 }) { this + 1 }
            action("tap again") { this }
        }
        assertEquals(listOf("STUCK", "order:", "  start: 0", "  1. add: 1"), found)
        assertEquals(2, spec(0) { action("add", { this < 1 }) { this + 1 }; action("tap again") { this }; mayStop { this == 1 } }.check().states)
    }

    @Test
    fun anyMayStopAllowsTheEnd() {
        val checked = spec(0) {
            action("add", { this == 0 }) { 1 }
            mayStop { this == 1 }
            mayStop { this == 2 }
        }.check()
        assertEquals(2, checked.states)
    }

    @Test
    fun checksEveryInitialState() {
        val found = assertFailsWith<SpecError> {
            spec(0, 5) {
                action("stay") { this }
                mayStop { true }
                always("below 5") { this < 5 }
            }.check()
        }
        assertTrue("order:\n  start: 5\n" in found.message!!)
    }

    @Test
    fun reportsStatesNeverReachedAndActionsThatNeverHappen() {
        val found = problems(initial = 0) {
            action("stay") { this }
            mayStop { true }
            action("jump", { this == 5 }) { 6 }
            canReach("six") { this == 6 }
        }
        assertEquals(listOf("NOT_REACHED\nstate: six", "NEVER_HAPPENS\naction: jump"), found.map { it.substringBefore("\ndo: ") })
    }

    @Test
    fun reportsEventuallyThatNeverStarts() {
        val found = problem(initial = 0) {
            action("stay") { this }
            mayStop { true }
            eventually("goal", after = { this == 5 }) { false }
        }
        assertEquals(listOf("NOT_REACHED", "goal: goal", "state: its `after` is never true"), found)
    }

    @Test
    fun stopsAtMaxStatesAndKeepsEarlierProblems() {
        val found = problems(maxStates = 10, initial = 0) {
            action("add") { this + 1 }
            always("not 3") { this != 3 }
        }
        assertEquals(listOf("INCOMPLETE", "RULE_BROKEN"), found.map { it.lines().first() })
        val incomplete = assertFailsWith<SpecError> { spec(0) { action("add") { this + 1 } }.check(maxStates = 10) }
        assertTrue(incomplete.message!!.endsWith("\n\nstates: 10"))
        assertEquals(10, spec(0) { action("add", { this < 9 }) { this + 1 }; mayStop { this == 9 } }.check(maxStates = 10).states)
    }

    @Test
    fun detectsStatesChangedInPlace() {
        fun check(build: SpecBuilder<Flags>.() -> Unit) = problem(initial = Flags(), build = build).take(2)
        assertEquals(listOf("NOT_REPEATABLE", "in: add changes the state in place"), check { action("add") { apply { flags += "on" } } })
        assertEquals(listOf("NOT_REPEATABLE", "in: toggle changes the state in place"), check { action("toggle") { apply { if (!flags.add("on")) flags.remove("on") } } })
        assertEquals(listOf("NOT_REPEATABLE", "in: enabled changes the state in place"), check { action("open", { flags.add("on"); true }) { this } })
        assertEquals(listOf("NOT_REPEATABLE", "in: always, canReach or an earlier action changes the state in place"), check { action("stay") { this }; always("rule") { flags.add("on") } })
        assertEquals(listOf("NOT_REPEATABLE", "in: always, canReach or an earlier action changes the state in place"), check { action("stay") { this }; canReach("goal") { flags.add("on") } })
        assertEquals(listOf("NOT_REPEATABLE", "in: mayStop changes the state in place"), check { mayStop { flags.add("on") } })
        val inEventually = listOf("NOT_REPEATABLE", "in: eventually changes the state in place")
        assertEquals(inEventually, check { action("stay") { this }; eventually("goal", after = { flags.add("on") }) { true } })
        assertEquals(inEventually, check { action("stay") { this }; eventually("goal") { flags.add("on") } })
    }

    @Test
    fun detectsChangesThatKeepTheHash() {
        fun Ids.toggle() = apply { if (!used.add(0)) used.remove(0) }
        fun check(build: SpecBuilder<Ids>.() -> Unit) = problem(initial = Ids(), build = build).take(2)
        assertEquals(listOf("NOT_REPEATABLE", "in: use 0 changes the state in place"), check { action("use 0") { apply { used += 0 } } })
        assertEquals(listOf("NOT_REPEATABLE", "in: use 0 changes the state in place"), check { action("use 0") { used += 0; Ids(used.toMutableSet()) } })
        assertEquals(listOf("NOT_REPEATABLE", "in: toggle changes the state in place"), check { action("toggle") { toggle() } })
        assertEquals(listOf("NOT_REPEATABLE", "in: enabled changes the state in place"), check { action("toggle", { toggle(); true }) { this } })
        assertEquals(listOf("NOT_REPEATABLE", "in: always, canReach or an earlier action changes the state in place"), check { action("stay") { this }; always("rule") { toggle(); true } })
    }

    @Test
    fun detectsChangesThatToStringDoesNotShow() {
        val found = problem(initial = Hidden(0)) { action("add") { apply { value++ } } }
        assertEquals(listOf("NOT_REPEATABLE", "in: add changes the state in place"), found.take(2))
    }

    @Test
    fun keepsEarlierProblemsWhenItStops() {
        val found = problems(initial = 0) {
            action("go", { this < 2 }) { if (this == 1) error("no") else this + 1 }
            always("not 0") { this != 0 }
        }
        assertEquals(listOf("THREW", "RULE_BROKEN"), found.map { it.lines().first() })
    }

    @Test
    fun rejectsSpecCallsInsideActions() {
        val found = problem(initial = 0) {
            val builder = this
            action("go") { builder.mayStop { true }; this }
        }
        assertEquals(listOf("THREW", "in: go"), found.take(2))
    }

    @Test
    fun detectsResultsThatDiffer() {
        var calls = 0
        val changing = listOf("NOT_REPEATABLE", "in: go gives a different result each time")
        assertEquals(changing, problem(initial = 0) { action("go", { calls++ > 0 }) { 1 } }.take(2))
        assertEquals(changing, problem(initial = NoEquals()) { action("go") { NoEquals() } }.take(2))
    }

    @Test
    fun detectsResultsThatDependOnTheOrderOfASet() {
        fun check(build: SpecBuilder<Set<String>>.() -> Unit) = problem(initial = emptySet<String>()) {
            for (x in listOf("a", "b")) action("add $x", { x !in this && size < 2 }) { this + x }
            mayStop { size >= 2 }
            build()
        }.take(8)
        fun differs(name: String) = listOf(
            "NOT_REPEATABLE", "in: $name gives different results for equal states", "state: [a, b]", "state: [b, a]",
            "order:", "  start: []", "  1. add b: [b]", "  2. add a: [b, a]",
        )
        assertEquals(differs("take"), check { action("take", { size == 2 }) { setOf(first(), "x", "y") } })
        assertEquals(differs("take"), check { action("take", { size == 2 && first() == "b" }) { this } })
        assertEquals(differs("rule"), check { always("rule") { size < 2 || first() == "a" } })
        assertEquals(differs("goal"), check { canReach("goal") { size == 2 && first() == "a" } })
        assertEquals(differs("goal"), check { eventually("goal", after = { size == 2 && first() == "b" }) { false } })
        assertEquals(differs("goal"), check { eventually("goal") { size == 2 && first() == "b" } })
        assertEquals(differs("mayStop"), problem(initial = emptySet<String>()) {
            for (x in listOf("a", "b")) action("add $x", { x !in this }) { this + x }
            mayStop { size == 2 && first() == "a" }
        }.take(8))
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

    @Test
    fun namesTheCodeThatThrew() {
        fun check(build: SpecBuilder<Int>.() -> Unit) = problem(initial = 0, build = build).take(2)
        assertEquals(listOf("THREW", "in: go"), check { action("go") { error("no") } })
        assertEquals(listOf("THREW", "in: go"), check { action("go", { error("no") }) { this } })
        assertEquals(listOf("THREW", "in: go"), check { action("go") { TODO() } })
        assertEquals(listOf("THREW", "in: rule"), check { always("rule") { error("no") } })
        assertEquals(listOf("THREW", "in: goal"), check { canReach("goal") { error("no") } })
        assertEquals(listOf("THREW", "in: mayStop"), check { mayStop { error("no") } })
        assertEquals(listOf("THREW", "in: goal"), check { eventually("goal", after = { error("no") }) { true } })
        assertEquals(listOf("THREW", "in: goal"), check { eventually("goal", after = { false }) { error("no") } })
    }

    @Test
    fun rejectsDuplicateAndBlankNames() {
        fun check(build: SpecBuilder<Int>.() -> Unit) = problem(initial = 0, build = build)
        assertEquals(listOf("BAD_SPEC", "duplicate or blank action: 'go'"), check { action("go") { 0 }; action("go") { 1 } })
        assertEquals(listOf("BAD_SPEC", "duplicate or blank action: ' '"), check { action(" ") { 0 } })
        assertEquals(listOf("BAD_SPEC", "duplicate or blank always: 'rule'"), check { always("rule") { true }; always("rule") { false } })
        assertEquals(listOf("BAD_SPEC", "duplicate or blank canReach: 'goal'"), check { canReach("goal") { true }; canReach("goal") { false } })
        assertEquals(listOf("BAD_SPEC", "duplicate or blank eventually: 'goal'"), check { eventually("goal") { true }; eventually("goal") { false } })
        assertEquals(listOf("BAD_SPEC", "duplicate or blank eventually: ''"), check { eventually("") { true } })
    }
}

private data class Room(val waiting: Set<String> = emptySet(), val ready: Boolean = false, val closed: Boolean = false, val served: String? = null)

private data class Lobby(val joined: Set<String> = emptySet(), val ready: Set<String> = emptySet(), val host: String? = null)

private data class Flags(val flags: MutableSet<String> = mutableSetOf())

private data class Ids(val used: MutableSet<Int> = mutableSetOf())

private class NoEquals

private class Hidden(var value: Int) {
    override fun equals(other: Any?) = other is Hidden && other.value == value
    override fun hashCode() = value
    override fun toString() = "Hidden"
}
