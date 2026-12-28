package io.github.l2hyunwoo.ktla

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private data class Search(val query: String? = null, val waiting: Set<String> = emptySet(), val shown: String? = null)

private fun searchSpec(serverAnswers: Boolean) = spec(Search()) {
    action("type a", { query == null }) { copy(query = "a", waiting = waiting + "a") }
    action("type ab", { query == "a" }) { copy(query = "ab", waiting = waiting + "ab") }
    for (q in listOf("a", "ab")) {
        action("server answers $q", { q in waiting }, guaranteed = serverAnswers) { copy(waiting = waiting - q, shown = if (q == query) q else shown) }
    }
    always("shows only the last query") { shown == null || shown == query || query == "ab" && shown == "a" }
    eventually("the last query is shown", after = { query == "ab" }) { shown == "ab" }
    mayStop { waiting.isEmpty() }
}

private data class Retry(val phase: String = "idle", val tries: Int = 0)

private fun retrySpec(limit: Int?, serverAnswers: Boolean = true) = spec(Retry()) {
    action("send", { phase == "idle" }, guaranteed = true) { copy(phase = "sent", tries = if (limit == null) 0 else tries + 1) }
    action("ok", { phase == "sent" }) { copy(phase = "done") }
    action("error", { phase == "sent" }, guaranteed = serverAnswers) { copy(phase = if (limit != null && tries >= limit) "gaveUp" else "idle") }
    eventually("a sent request ends", after = { phase == "sent" }) { phase == "done" || phase == "gaveUp" }
    mayStop { phase == "done" || phase == "gaveUp" }
}

class EventuallyTest {
    private fun problem(spec: Spec<*>): String {
        val message = assertFailsWith<SpecError> { spec.check() }.message!!
        assertEquals(2, message.split("\n\n").size, message)
        return message.substringBefore("\ndo: ")
    }

    private fun <S : Any> problem(initial: S, build: SpecBuilder<S>.() -> Unit) = problem(spec(initial, build = build))

    @Test
    fun retryWithLimitEnds() {
        assertEquals(10, retrySpec(limit = 3).check().states)
    }

    @Test
    fun retryWithoutLimitRepeatsForever() {
        assertEquals(
            """
            MAY_NEVER_END
            goal: a sent request ends
            order:
              start: Retry(phase=idle, tries=0)
              1. send: Retry(phase=sent, tries=0)
            then: waiting since step 1, these steps can repeat forever
              2. error: Retry(phase=idle, tries=0)
              3. send: Retry(phase=sent, tries=0)
            """.trimIndent(),
            problem(retrySpec(limit = null)),
        )
    }

    @Test
    fun answerThatIsNotGuaranteedMayNeverCome() {
        assertEquals(
            """
            MAY_NEVER_END
            goal: a sent request ends
            order:
              start: Retry(phase=idle, tries=0)
              1. send: Retry(phase=sent, tries=1)
            then: waiting since step 1, it can stay here forever, none of these is guaranteed: ok, error
            """.trimIndent(),
            problem(retrySpec(limit = 3, serverAnswers = false)),
        )
    }

    @Test
    fun lastQueryIsShownOnlyIfTheServerAnswers() {
        assertEquals("PASSED: all 8 states, 9 transitions, depth 4", searchSpec(serverAnswers = true).check().toString())
        assertEquals(
            """
            MAY_NEVER_END
            goal: the last query is shown
            order:
              start: Search(query=null, waiting=[], shown=null)
              1. type a: Search(query=a, waiting=[a], shown=null)
              2. type ab: Search(query=ab, waiting=[a, ab], shown=null)
            then: waiting since step 2, it can stay here forever, none of these is guaranteed: server answers a, server answers ab
            """.trimIndent(),
            problem(searchSpec(serverAnswers = false)),
        )
    }

    @Test
    fun actionThatKeepsTheStateIsNotProgress() {
        assertEquals(
            "MAY_NEVER_END\ngoal: ends\norder:\n  start: 0\nthen: waiting since the start, it can stay here forever, nothing can change this state",
            problem(0) {
                action("wait", guaranteed = true) { this }
                eventually("ends") { this == 1 }
            },
        )
    }

    @Test
    fun repeatedStepsTreatEveryGuaranteedActionFairly() {
        // "finish" is impossible only in 2, so the loop must go through 2 and not just between 0 and 1.
        val found = problem(0) {
            action("on", { this == 0 }, guaranteed = true) { 1 }
            action("off", { this == 1 }) { 0 }
            action("away", { this == 1 }) { 2 }
            action("back", { this == 2 }, guaranteed = true) { 0 }
            action("finish", { this < 2 }, guaranteed = true) { 9 }
            eventually("finishes") { this == 9 }
            mayStop { this == 9 }
        }
        assertEquals(
            """
            MAY_NEVER_END
            goal: finishes
            order:
              start: 0
            then: waiting since the start, these steps can repeat forever
              1. on: 1
              2. away: 2
              3. back: 0
              finish is guaranteed only while it can change the state, and here it sometimes cannot
            """.trimIndent(),
            found,
        )
    }

    @Test
    fun explainsWhyAGuaranteedActionMayStayAway() {
        val found = problem(0) {
            action("on", { this == 0 }, guaranteed = true) { 1 }
            action("off", { this == 1 }, guaranteed = true) { 0 }
            action("finish", { this == 0 }, guaranteed = true) { 9 }
            eventually("finishes") { this == 9 }
            mayStop { this == 9 }
        }
        assertEquals(
            """
            then: waiting since the start, these steps can repeat forever
              1. on: 1
              2. off: 0
              finish is guaranteed only while it can change the state, and here it sometimes cannot
            """.trimIndent(),
            found.substringAfter("start: 0\n"),
        )
    }

    @Test
    fun guaranteedActionPossibleInTheWholeLoopEndsIt() {
        val checked = spec(0) {
            action("on", { this == 0 }) { 1 }
            action("off", { this == 1 }) { 0 }
            action("finish", { this < 2 }, guaranteed = true) { 9 }
            eventually("finishes") { this == 9 }
            mayStop { this == 9 }
        }.check()
        assertEquals(3, checked.states)
    }

    @Test
    fun goalReachedOnceIsEnough() {
        // The goal holds in 1 and never again, and `after` holds again only together with it.
        val checked = spec(0) {
            action("go", { this < 2 }, guaranteed = true) { this + 1 }
            eventually("passes 1", after = { this < 2 }) { this == 1 }
            mayStop { this == 2 }
        }.check()
        assertEquals(3, checked.states)
    }

    @Test
    fun goalMustBeReachedAgainAfterEachStart() {
        val found = problem(0) {
            action("go", { this < 2 }, guaranteed = true) { this + 1 }
            eventually("passes 1", after = { this != 1 }) { this == 1 }
            mayStop { this == 2 }
        }
        assertEquals("order:\n  start: 0\n  1. go: 1\n  2. go: 2", found.substringAfter("passes 1\n").substringBefore("\nthen: "))
    }

    @Test
    fun reportsTheShortestWayAndEveryGoal() {
        val message = assertFailsWith<SpecError> {
            spec(0) {
                action("long", { this in 0..3 }) { this + 1 }
                action("short", { this == 0 }) { 10 }
                action("slip", { this == 10 }) { 11 }
                always("not 4") { this != 4 }
                eventually("leaves the end", after = { this == 1 || this == 10 }) { this in 1..3 || this == 10 }
                eventually("never stuck at the end", after = { this == 1 || this == 10 }) { this == 99 }
                eventually("stops being 4 or 11", after = { this == 4 || this == 11 }) { false }
                mayStop { this == 4 || this == 11 }
            }.check()
        }.message!!
        val found = message.split("\n\n").dropLast(1)
        assertEquals(listOf("RULE_BROKEN", "MAY_NEVER_END", "MAY_NEVER_END"), found.map { it.lines().first() })
        assertEquals("order:\n  start: 0\n  1. long: 1", found[1].substringAfter("at the end\n").substringBefore("\nthen: "))
        assertEquals("order:\n  start: 0\n  1. short: 10\n  2. slip: 11", found[2].substringAfter("4 or 11\n").substringBefore("\nthen: "))
    }

    /** Every pair is a guaranteed action, so only the states without one and the loops can be endless. */
    private fun graph(vararg moves: Pair<Int, Int>, after: Set<Int>, reached: Set<Int>) = spec(0) {
        for ((from, to) in moves) action("$from-$to", { this == from }, guaranteed = true) { to }
        eventually("goal", { this in after }) { this in reached }
        mayStop { true }
    }

    private fun steps(spec: Spec<Int>) = problem(spec).substringBefore("\nthen: ").lines().drop(4).map { it.substringAfterLast(": ").toInt() }

    @Test
    fun reportsTheShortestOrderWhereverTheGoalStarts() {
        val late = arrayOf(0 to 1, 1 to 2, 0 to 3, 3 to 4, 4 to 5)
        assertEquals(listOf(1, 2), steps(graph(*late, after = setOf(0, 2), reached = setOf(1))))
        val early = arrayOf(0 to 1, 1 to 2, 2 to 6, 0 to 3, 3 to 4)
        assertEquals(listOf(3, 4), steps(graph(*early, after = setOf(0, 6), reached = setOf(1, 2))))
        val afterLateStart = arrayOf(0 to 1, 1 to 2, 2 to 6, 6 to 7, 0 to 3, 3 to 4, 4 to 5)
        assertEquals(listOf(3, 4, 5), steps(graph(*afterLateStart, after = setOf(0, 6), reached = setOf(1, 2))))
        val twoLateStarts = arrayOf(0 to 1, 1 to 2, 2 to 3, 3 to 4, 1 to 5, 5 to 6)
        assertEquals(listOf(1, 5, 6), steps(graph(*twoLateStarts, after = setOf(2, 6), reached = setOf(1, 5))))
    }

    @Test
    fun saysSinceWhenTheGoalWaits() {
        fun since(after: Set<Int>, reached: Set<Int>) =
            problem(graph(0 to 1, 1 to 2, 2 to 3, after = after, reached = reached)).substringAfter("waiting since ").substringBefore(",")
        assertEquals("the start", since(after = setOf(0, 1, 2, 3), reached = setOf(9)))
        assertEquals("step 1", since(after = setOf(1, 3), reached = setOf(0)))
        assertEquals("step 2", since(after = setOf(0, 2, 3), reached = setOf(1)))
    }

    @Test
    fun numbersTheStepsOfTheWholeRun() {
        val found = problem(graph(0 to 1, 1 to 2, 2 to 3, 3 to 4, 4 to 3, after = setOf(1), reached = setOf(9)))
        assertEquals(
            """
            order:
              start: 0
              1. 0-1: 1
              2. 1-2: 2
              3. 2-3: 3
            then: waiting since step 1, these steps can repeat forever
              4. 3-4: 4
              5. 4-3: 3
            """.trimIndent(),
            found.substringAfter("goal: goal\n"),
        )
    }

    @Test
    fun startsAtTheNearestInitialState() {
        val found = problem(
            spec(0, 1) {
                action("go", { this == 0 }) { 1 }
                action("leave", { this == 0 }, guaranteed = true) { 2 }
                eventually("is 2") { this == 2 }
                mayStop { true }
            },
        )
        assertEquals("order:\n  start: 1", found.substringAfter("is 2\n").substringBefore("\nthen: "))
    }

    @Test
    fun passesWhenEveryWayLeadsToTheGoal() {
        assertEquals(4, graph(0 to 1, 0 to 2, 2 to 1, 1 to 3, after = setOf(0), reached = setOf(3)).check().states)
        assertEquals(2, graph(0 to 1, 1 to 0, after = setOf(0), reached = setOf(1)).check().states)
    }

    @Test
    fun longLoopsDoNotOverflowTheStack() {
        val size = 20_000
        val found = problem(0) {
            action("next", guaranteed = true) { (this + 1) % size }
            eventually("ends") { false }
        }
        assertEquals("  $size. next: 0", found.lines().last())
    }
}
