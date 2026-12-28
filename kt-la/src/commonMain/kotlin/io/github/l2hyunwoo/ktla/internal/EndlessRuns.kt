package io.github.l2hyunwoo.ktla.internal

/** The transition that [action] makes to the state [to]. Both are indexes in the order the search found them. */
internal class Step(val action: Int, val to: Int)

/** Goes from the state [start] along [path], then stops there if [loop] is empty, or repeats [loop] forever. */
internal class EndlessRun(val start: Int, val path: List<Step>, val loop: List<Step>)

/**
 * Finds runs that never reach a goal, as TLA+ decides `after ~> reached` under weak fairness of each guaranteed action:
 * a run may avoid such an action forever only if the action keeps becoming impossible.
 *
 * An action that leaves the state as it is counts as impossible there, as in TLA+.
 */
internal class EndlessRuns(steps: List<List<Step>>, private val depths: IntArray, private val guaranteed: List<Int>) {
    private val moves: List<List<Step>> = steps.mapIndexed { state, all -> all.filter { it.to != state } }

    /** Returns the run with the shortest way into a stop or a loop, or null if every run from [after] gets to [reached]. */
    fun find(after: BooleanArray, reached: BooleanArray): EndlessRun? {
        val from = IntArray(moves.size) { NONE }
        val via = arrayOfNulls<Step>(moves.size)
        val waiting = shortestFirst(after, reached, from, via)
        val component = components(waiting, reached)
        val endless = waiting.groupBy { component[it] }.filterValues { canStayIn(it, component) }.keys
        val end = waiting.firstOrNull { component[it] in endless } ?: return null

        val states = generateSequence(end) { state -> from[state].takeIf { it != NONE } }.toList().asReversed()
        return EndlessRun(states.first(), states.drop(1).map { via[it]!! }, loop(end, component))
    }

    /** Every state a run can be in after [after] held and before [reached] does, by the length of the whole run up to it. */
    private fun shortestFirst(after: BooleanArray, reached: BooleanArray, from: IntArray, via: Array<Step?>): List<Int> {
        val starts = ArrayDeque(moves.indices.filter { after[it] && !reached[it] })
        val length = IntArray(moves.size) { NONE }
        starts.forEach { length[it] = depths[it] }
        val queue = ArrayDeque<Int>()
        val found = mutableListOf<Int>()
        while (true) {
            val startIsNext = starts.isNotEmpty() && (queue.isEmpty() || depths[starts.first()] <= length[queue.first()])
            val at = (if (startIsNext) starts else queue).removeFirstOrNull() ?: return found
            found += at
            for (step in moves[at]) {
                if (reached[step.to] || length[step.to] != NONE) continue
                length[step.to] = length[at] + 1
                from[step.to] = at
                via[step.to] = step
                queue += step.to
            }
        }
    }

    private fun canStayIn(states: List<Int>, component: IntArray): Boolean = guaranteed.all { action ->
        states.any { state ->
            val step = moves[state].firstOrNull { it.action == action }
            step == null || component[step.to] == component[state]
        }
    }

    /** A closed walk from [end] that treats every guaranteed action fairly. Empty if the run may simply stop at [end]. */
    private fun loop(end: Int, component: IntArray): List<Step> {
        val loop = mutableListOf<Step>()
        fun at() = loop.lastOrNull()?.to ?: end
        for (action in guaranteed) {
            val fair = isImpossible(action, end) || loop.any { it.action == action || isImpossible(action, it.to) }
            if (!fair) loop += walk(at(), component) { it.action == action || isImpossible(action, it.to) }
        }
        if (at() != end) loop += walk(at(), component) { it.to == end }
        return loop
    }

    private fun isImpossible(action: Int, state: Int) = moves[state].none { it.action == action }

    /** The shortest walk inside the component of [start] whose last step is [wanted]. */
    private fun walk(start: Int, component: IntArray, wanted: (Step) -> Boolean): List<Step> {
        val came = mutableMapOf<Int, Pair<Int, Step>>()
        val queue = ArrayDeque(listOf(start))
        while (true) {
            val at = queue.removeFirst()
            for (step in moves[at]) {
                if (component[step.to] != component[start]) continue
                if (wanted(step)) {
                    val before = generateSequence(came[at]) { (from) -> came[from] }.map { it.second }.toList().asReversed()
                    return before + step
                }
                if (step.to != start && step.to !in came) {
                    came[step.to] = at to step
                    queue += step.to
                }
            }
        }
    }

    /** Tarjan's strongly connected components of [states], without recursion because runs can be long. */
    private fun components(states: List<Int>, reached: BooleanArray): IntArray {
        val component = IntArray(moves.size) { NONE }
        val index = IntArray(moves.size) { NONE }
        val low = IntArray(moves.size)
        val nextMove = IntArray(moves.size)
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
                    val to = moves[state][nextMove[state]++].to
                    when {
                        reached[to] -> Unit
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
