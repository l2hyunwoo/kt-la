package io.github.l2hyunwoo.ktla

/** Breadth-first search, so the first path to a state is a shortest one. */
internal class Exploration<S : Any>(
    private val initial: List<S>,
    private val spec: SpecBuilder<S>,
    private val maxStates: Int,
    private val maxLookalikes: Int = 100_000,
) {
    private val visits = mutableListOf<Visit<S>>()
    private val ids = hashMapOf<S, Int>()

    /** States that equal the explored state at an index but print differently, such as a Set in another order. */
    private val lookalikes = mutableListOf<Pair<Int, Visit<S>>>()
    private val lookalikeTexts = hashMapOf<Int, MutableSet<Long>>()
    private var lookalikeCount = 0
    private var skippedLookalikes = false
    private val problems = mutableListOf<Problem>()
    private val broken = mutableSetOf<String>()
    private val reached = mutableSetOf<String>()
    private val happened = mutableSetOf<String>()
    private var stuck = false
    private var transitionCount = 0
    private var checked = 0

    fun run(): Checked {
        requireNames("action", spec.actions.map { it.name })
        requireNames("always", spec.always.map { it.name })
        requireNames("canReach", spec.canReach.map { it.name })
        requireNames("eventually", spec.eventually.map { it.name })

        initial.forEach { add(it, null, null) }
        while (checked < visits.size) {
            if (visits.size > maxStates) stop(Code.INCOMPLETE, "found more than $maxStates states at depth ${visits[checked].depth}\nlast state: ${visits.last().state}")
            visit(visits[checked])
            checked++
        }

        checkLookalikes()
        spec.canReach.filter { it.name !in reached }.forEach { problems += Problem(Code.NOT_REACHED, "state: ${it.name}") }
        spec.actions.filter { it.name !in happened }.forEach { problems += Problem(Code.NEVER_HAPPENS, "action: ${it.name}") }
        checkEventually()
        if (problems.isNotEmpty()) report()
        return Checked(visits.size, transitionCount, visits.last().depth, comparedEveryOrder = !skippedLookalikes)
    }

    /**
     * Runs every condition and action once and compares the state after each group, then runs them again to compare results.
     * Repeating a call before the comparison would hide a change that the second call undoes.
     */
    private fun visit(at: Visit<S>) {
        val state = at.state
        val hash = state.hashCode()
        val text = at.text
        at.text = null
        // Different contents can share a hash: adding 0 to a HashSet keeps it.
        fun requireUnchanged(name: String) {
            if (state.hashCode() != hash || state.toString() != text) stop(Code.NOT_REPEATABLE, "in: $name changes the state in place\n${order(at)}")
        }

        spec.always.forEach { rule ->
            if (rule.name !in broken && !call(at, rule.name) { rule.holds(state) }) {
                broken += rule.name
                problems += Problem(Code.RULE_BROKEN, "rule: ${rule.name}\n${order(at)}")
            }
        }
        spec.canReach.forEach { if (it.name !in reached && call(at, it.name) { it.holds(state) }) reached += it.name }
        requireUnchanged("always, canReach or an earlier action")

        if (spec.eventually.isNotEmpty()) {
            at.after = BooleanArray(spec.eventually.size) { i -> spec.eventually[i].let { call(at, it.name) { it.after(state) } } }
            at.reached = BooleanArray(spec.eventually.size) { i -> spec.eventually[i].let { call(at, it.name) { it.reached(state) } } }
            requireUnchanged("eventually")
        }

        val possible = spec.actions.filter { call(at, it.name) { it.enabled(state) } }
        requireUnchanged("enabled")
        val next = possible.map { action ->
            call(at, action.name) { action.next(state) }.also { requireUnchanged(action.name) }
        }

        val possibleAgain = spec.actions.filter { call(at, it.name) { it.enabled(state) } }
        (possible - possibleAgain + (possibleAgain - possible)).firstOrNull()?.let { requireSame(at, it, false) }
        possible.forEachIndexed { i, action -> requireSame(at, action, next[i] == call(at, action.name) { action.next(state) }) }

        at.steps = possible.mapIndexed { i, action ->
            transitionCount++
            happened += action.name
            Step(spec.actions.indexOf(action), add(next[i], at, action.name))
        }

        if (!stuck && movesFrom(at).isEmpty()) {
            val mayStop = spec.mayStop.any { call(at, "mayStop") { it(state) } }
            requireUnchanged("mayStop")
            if (!mayStop) {
                stuck = true
                problems += Problem(Code.STUCK, order(at))
            }
        }
    }

    /** Every transition of the explored spec, in the order found, after the initial state on its own. */
    fun transitions(): Sequence<Visit<S>> = sequenceOf(visits.first()) + visits.asSequence().flatMap { at ->
        at.steps.asSequence().map { Visit(visits[it.to].state, "", at, spec.actions[it.action].name) }
    }

    fun requireDriver(connected: Set<String>, repeated: Set<String>) {
        val names = spec.actions.map { it.name }
        val starts = visits.count { it.parent == null }
        val wrong = (names - connected).map { "no on(\"$it\")" } +
            (connected - names.toSet()).map { "on(\"$it\") is not an action of the spec" } +
            repeated.map { "on(\"$it\") is written twice" } +
            if (starts > 1) listOf("checkCode needs one initial state, but the spec has $starts") else emptyList()
        if (wrong.isNotEmpty()) stop(Code.BAD_SPEC, wrong.joinToString("\n"))
    }

    /** Code that changes an object of a spec state would otherwise always agree with it. */
    fun requireStatesUnchanged() {
        val changed = visits.firstOrNull { textHash(it.state.toString()) != it.textHash } ?: return
        stop(Code.NOT_REPEATABLE, "in: the code changes a state of the spec in place\nstate: ${changed.state}")
    }

    fun codeDiffers(at: Visit<S>, code: String): Nothing = stop(Code.CODE_DIFFERS, "${order(at)}\ncode: $code")

    private fun add(state: S, parent: Visit<S>?, action: String?): Int {
        val known = ids[state]
        if (known != null && state === visits[known].state) return known
        val visit = Visit(state, state.toString(), parent, action)
        if (known != null) {
            addLookalike(known, visit)
            return known
        }
        ids[state] = visits.size
        visits += visit
        return visits.lastIndex
    }

    /** Keeps every lookalike up to [maxLookalikes], and after that only one for each state, because a Set of n elements has n! orders. */
    private fun addLookalike(known: Int, visit: Visit<S>) {
        if (visit.textHash == visits[known].textHash) return
        val texts = lookalikeTexts.getOrPut(known) { mutableSetOf() }
        if (visit.textHash in texts) return
        if (lookalikeCount >= maxLookalikes && texts.isNotEmpty()) {
            skippedLookalikes = true
        } else {
            texts += visit.textHash
            lookalikeCount++
            lookalikes += known to visit
        }
    }

    /** Only the first of several equal states is explored, so the others must not lead anywhere else. */
    private fun checkLookalikes() {
        while (lookalikes.isNotEmpty()) {
            // The newest first, so that a difference gets to the end of the spec before the limit.
            val (known, other) = lookalikes.removeAt(lookalikes.lastIndex)
            requireSameBehavior(visits[known], other).forEach { (step, state) ->
                addLookalike(step.to, Visit(state, state.toString(), other, spec.actions[step.action].name))
            }
        }
    }

    /** Returns what each step of [first] makes of [other]. */
    private fun requireSameBehavior(first: Visit<S>, other: Visit<S>): List<Pair<Step, S>> {
        fun <T> compare(name: String, block: S.() -> T): T {
            val result = call(other, name) { other.state.block() }
            if (result != call(first, name) { first.state.block() }) {
                stop(Code.NOT_REPEATABLE, "in: $name gives different results for equal states\nstate: ${first.state}\nstate: ${other.state}\n${order(other)}")
            }
            return result
        }
        (spec.always + spec.canReach).forEach { compare(it.name, it.holds) }
        spec.eventually.forEach {
            compare(it.name, it.after)
            compare(it.name, it.reached)
        }
        spec.actions.forEach { compare(it.name, it.enabled) }
        if (movesFrom(first).isEmpty()) compare("mayStop") { spec.mayStop.any { it(this) } }
        return first.steps.map { step -> spec.actions[step.action].let { step to compare(it.name, it.next) } }
    }

    /** Uses only the answers that [visit] stored, so it never runs a condition again. */
    private fun checkEventually() {
        if (spec.eventually.isEmpty()) return
        val guaranteed = spec.actions.indices.filter { spec.actions[it].guaranteed }
        val runs = EndlessRuns(visits.map { it.steps }, IntArray(visits.size) { visits[it].depth }, guaranteed)
        spec.eventually.forEachIndexed { i, goal ->
            val after = BooleanArray(visits.size) { visits[it].after[i] }
            if (after.none { it }) {
                problems += Problem(Code.NOT_REACHED, "goal: ${goal.name}\nstate: its `after` is never true")
                return@forEachIndexed
            }
            val run = runs.find(after, BooleanArray(visits.size) { visits[it].reached[i] }) ?: return@forEachIndexed
            problems += Problem(Code.MAY_NEVER_END, "goal: ${goal.name}\n${describe(run, i)}")
        }
    }

    private fun describe(run: EndlessRun, goal: Int): String {
        val start = visits[run.start]
        val end = visits[run.path.lastOrNull()?.to ?: run.start]
        val into = listOf(order(start)) + lines(run.path, start.depth)
        val states = pathTo(start) + run.path.map { visits[it.to] }
        val lastReached = states.indexOfLast { it.reached[goal] }
        val waiting = states.withIndex().first { (step, visit) -> step > lastReached && visit.after[goal] }.index
        val since = if (waiting == 0) "the start" else "step $waiting"
        if (run.loop.isEmpty()) {
            val possible = movesFrom(end)
            val why = if (possible.isEmpty()) "nothing can change this state" else "none of these is guaranteed: ${possible.joinToString { it.name }}"
            return (into + "then: waiting since $since, it can stay here forever, $why").joinToString("\n")
        }
        val taken = run.loop.map { spec.actions[it.action] }
        val avoided = run.loop.flatMap { movesFrom(visits[it.to]) }.distinct().filter { it.guaranteed && it !in taken }
        return (into + "then: waiting since $since, these steps can repeat forever" + lines(run.loop, start.depth + run.path.size) +
            avoided.map { "  ${it.name} is guaranteed only while it can change the state, and here it sometimes cannot" }).joinToString("\n")
    }

    /** The actions that change the state. An action that keeps it is not progress. */
    private fun movesFrom(visit: Visit<S>): List<Action<S>> = visit.steps.filter { visits[it.to] !== visit }.map { spec.actions[it.action] }

    private fun lines(steps: List<Step>, before: Int): List<String> =
        steps.mapIndexed { i, step -> "  ${before + i + 1}. ${spec.actions[step.action].name}: ${visits[step.to].state}" }

    private fun <T> call(at: Visit<S>, name: String, block: () -> T): T =
        try {
            block()
        } catch (error: Throwable) {
            stop(Code.THREW, "in: $name\nerror: $error\n${order(at)}")
        }

    private fun requireSame(at: Visit<S>, action: Action<S>, same: Boolean) {
        if (!same) stop(Code.NOT_REPEATABLE, "in: ${action.name} gives a different result each time\n${order(at)}")
    }

    fun pathTo(at: Visit<S>): List<Visit<S>> = generateSequence(at) { it.parent }.toList().asReversed()

    private fun order(at: Visit<S>): String =
        pathTo(at).withIndex().joinToString("\n", prefix = "order:\n") { (step, visit) ->
            if (visit.action == null) "  start: ${visit.state}" else "  $step. ${visit.action}: ${visit.state}"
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

private val none = BooleanArray(0)

/** A state and the first way that the search found to it. */
internal class Visit<S>(val state: S, text: String, val parent: Visit<S>?, val action: String?) {
    /** What the state prints when it is found. Cleared after the visit, because the text of every state takes a lot of memory. */
    var text: String? = text

    val textHash: Long = textHash(text)
    val depth: Int = if (parent == null) 0 else parent.depth + 1
    var steps: List<Step> = emptyList()
    var after: BooleanArray = none
    var reached: BooleanArray = none
}

// String.hashCode is the same for "[Aa, BB]" and "[BB, Aa]".
private fun textHash(text: String): Long = text.fold(0L) { hash, char -> hash * 1_000_003 + char.code }
