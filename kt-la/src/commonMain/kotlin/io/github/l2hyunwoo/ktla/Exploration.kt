package io.github.l2hyunwoo.ktla

/** Breadth-first search, so the first path to a state is a shortest one. */
internal class Exploration<S : Any>(
    private val initial: List<S>,
    private val spec: SpecBuilder<S>,
    private val maxStates: Int,
) {
    private class Visit<S>(val state: S, val parent: Visit<S>?, val action: String?) {
        val depth: Int = if (parent == null) 0 else parent.depth + 1
    }

    private val visits = mutableListOf<Visit<S>>()
    private val seen = hashSetOf<S>()
    private val problems = mutableListOf<Problem>()
    private val broken = mutableSetOf<String>()
    private val reached = mutableSetOf<String>()
    private val happened = mutableSetOf<String>()
    private var stuck = false
    private var transitions = 0
    private var checked = 0

    fun run(): Checked {
        requireNames("action", spec.actions.map { it.name })
        requireNames("always", spec.always.map { it.name })
        requireNames("canReach", spec.canReach.map { it.name })

        initial.forEach { add(it, null, null) }
        while (checked < visits.size) {
            if (visits.size > maxStates) stop(Code.INCOMPLETE, "found more than $maxStates states at depth ${visits[checked].depth}\nlast state: ${visits.last().state}")
            visit(visits[checked])
            checked++
        }

        spec.canReach.filter { it.name !in reached }.forEach { problems += Problem(Code.NOT_REACHED, "state: ${it.name}") }
        spec.actions.filter { it.name !in happened }.forEach { problems += Problem(Code.NEVER_HAPPENS, "action: ${it.name}") }
        if (problems.isNotEmpty()) report()
        return Checked(visits.size, transitions, visits.last().depth)
    }

    private fun visit(at: Visit<S>) {
        val state = at.state
        val hash = state.hashCode()
        val text = state.toString()
        // Hashing a state costs more than a typical rule, so conditions are checked as a group.
        fun requireUnchanged(name: String) {
            if (state.hashCode() != hash) stop(Code.NOT_REPEATABLE, "in: $name changes the state in place\n${order(at)}")
        }

        spec.always.forEach { rule ->
            if (rule.name !in broken && !call(at, rule.name) { rule.holds(state) }) {
                broken += rule.name
                problems += Problem(Code.RULE_BROKEN, "rule: ${rule.name}\n${order(at)}")
            }
        }
        spec.canReach.forEach { if (it.name !in reached && call(at, it.name) { it.holds(state) }) reached += it.name }
        requireUnchanged("always or canReach")

        val possible = spec.actions.filter { action ->
            repeatable(at, action.name, call(at, action.name) { action.enabled(state) }) { action.enabled(state) }
        }
        requireUnchanged("enabled")

        possible.forEach { action ->
            val next = call(at, action.name) { action.next(state) }
            requireUnchanged(action.name)
            repeatable(at, action.name, next) { action.next(state) }
            transitions++
            happened += action.name
            add(next, at, action.name)
        }

        if (possible.isEmpty() && !stuck) {
            val mayStop = spec.mayStop.any { call(at, "mayStop") { it(state) } }
            requireUnchanged("mayStop")
            if (!mayStop) {
                stuck = true
                problems += Problem(Code.STUCK, order(at))
            }
        }
        // Different contents can share a hash: adding 0 to a HashSet keeps it.
        if (state.toString() != text) stop(Code.NOT_REPEATABLE, "in: a condition or action changes the state in place\n${order(at)}")
    }

    private fun add(state: S, parent: Visit<S>?, action: String?) {
        if (seen.add(state)) visits += Visit(state, parent, action)
    }

    private fun <T> call(at: Visit<S>, name: String, block: () -> T): T =
        try {
            block()
        } catch (error: Throwable) {
            stop(Code.THREW, "in: $name\nerror: $error\n${order(at)}")
        }

    private fun <T> repeatable(at: Visit<S>, name: String, result: T, again: () -> T): T {
        if (result != call(at, name, again)) stop(Code.NOT_REPEATABLE, "in: $name gives a different result each time\n${order(at)}")
        return result
    }

    private fun order(at: Visit<S>): String {
        val path = generateSequence(at) { it.parent }.toList().asReversed()
        return path.withIndex().joinToString("\n", prefix = "order:\n") { (step, visit) ->
            if (visit.action == null) "  start: ${visit.state}" else "  $step. ${visit.action}: ${visit.state}"
        }
    }

    private fun requireNames(kind: String, names: List<String>) {
        val bad = names.firstOrNull { name -> name.isBlank() || names.count { it == name } > 1 } ?: return
        stop(Code.BAD_SPEC, "duplicate or blank $kind: '$bad'")
    }

    private fun stop(code: Code, details: String): Nothing {
        problems.add(0, Problem(code, details))
        report()
    }

    private fun report(): Nothing = throw SpecError(problems.joinToString("\n\n", postfix = "\n\nstates: $checked"))
}
