# Check real code

`checkCode` also checks code with state and side effects: view models, files, databases and screens. This page says where to run such a check, how to wait, and shows bugs that are easy to miss in other tests.

## Where to run it

| What you check | Where | Why |
|---|---|---|
| View models, order of answers, retries, timers | JVM or common test with `runTest` | It is the fastest, and you control time and coroutines. |
| Room, DataStore, files, a restart of the app | JVM or Robolectric, and once more on a device if it matters | Close the storage and open the same files again. |
| Compose screens, recreation of an activity | Robolectric, and a few specs on a device | The same test code runs in both. An emulator took more than 10 times as long as Robolectric in our test. |
| State after the system killed the process | A device test in a process of its own | A test in `androidTest` runs in the process of the app and would die with it. See [below](#the-system-kills-the-process). |
| Threads that change the same memory | Another tool, such as [Lincheck](https://kotlinlang.org/docs/lincheck-guide.html) | kt-la does not control when threads switch, so it finds such a bug only by luck. |

## How often the code starts

`checkCode` runs the code in two ways. First it takes new code along the shortest way to each transition. Then it goes from transition to transition with the same code, as long as it can.

On a device it can take a second to open a screen. Leave out the first way there:

```kotlin
orderSpec.checkCode(
    create = { ActivityScenario.launch(OrderActivity::class.java) },
    observe = { readScreen() },
    close = { it.close() },
    fewStarts = true,
) { ... }
```

On an emulator, a screen with 9 states and 29 transitions opened 30 times in 21 to 27 seconds with 0.1.0. With a prototype of `fewStarts = true`, it opened once in 5 to 7 seconds. `fewStarts` can miss a bug that an earlier step hides, so use it only where `create` is slow. kt-la does not switch it on by itself on a device, because the same test would then check less there than on your computer.

kt-la calls `close` once for each successful `create`, even on failure or cancellation. Cancellation can interrupt a suspending cleanup. If it must finish, use `close = { withContext(NonCancellable) { it.close() } }` from kotlinx.coroutines. Make sure the cleanup cannot wait forever.

## Wait for the code

The state is compared right after `on` returns. Let the code finish its work in `on`:

- **Coroutines in `runTest`:** call `runCurrent()`, or `advanceTimeBy` for a delay.
- **Coroutines on other threads:** join the jobs that the code started, for example `scope.coroutineContext.job.children.forEach { it.join() }`.
- **Compose:** the test rule waits for the screen by itself, but not for your coroutines on other threads.
- **Do not repeat `observe` until it shows the expected state.** If an action must not change anything, it already shows that state, and code that goes wrong a moment later passes.

`runTest` fails after 60 seconds. Raise its `timeout` for a long check, or use `runBlocking` on a device.

## States that look the same

A login code is valid for three minutes. Sending it again starts the three minutes again.

```kotlin
data class Code(val minutesLeft: Int = 0, val valid: Boolean = false)

val codeSpec = spec(Code()) {
    action("send") { Code(minutesLeft = 3, valid = true) }
    action("a minute passes", { minutesLeft > 0 }) {
        Code(minutesLeft - 1, valid = minutesLeft > 1)
    }
}
```

This code forgets to cancel the first timer:

```kotlin
class LoginCode(private val scope: CoroutineScope) {
    var valid = false

    fun send() {
        valid = true
        scope.launch {
            delay(3.minutes)
            valid = false
        }
    }
}
```

```kotlin
@Test
fun codeFollowsSpec() = runTest {
    class Screen(val code: LoginCode, var end: Long)

    codeSpec.checkCode(
        create = { Screen(LoginCode(backgroundScope), end = currentTime) },
        observe = { Code(((it.end - currentTime) / 60_000).toInt(), it.code.valid) },
    ) {
        on("send") {
            it.code.send()
            it.end = currentTime + 180_000
            runCurrent()
        }
        on("a minute passes") {
            advanceTimeBy(1.minutes)
            runCurrent()
        }
    }
}
```

```text
CODE_DIFFERS
order:
  start: Code(minutesLeft=0, valid=false)
  1. send: Code(minutesLeft=3, valid=true)
  2. a minute passes: Code(minutesLeft=2, valid=true)
  3. send: Code(minutesLeft=3, valid=true)
  4. a minute passes: Code(minutesLeft=2, valid=true)
  5. a minute passes: Code(minutesLeft=1, valid=true)
code: Code(minutesLeft=1, valid=false)
do: Show the order to the user. Fix the code, or ask the user whether the spec is wrong. Do not change the spec alone. The shortest way to the last step works, so the code keeps something from an earlier step that the state does not show.

states: 4
```

After steps 1 and 3 the state is the same, but the code is not: a timer still runs. Only the second kind of run finds such a bug, and it takes one long way, not every way. If the past matters for a rule, put it into the state, for example as `resent: Boolean`. Then kt-la checks everything that can happen after it.

## The app dies while it saves

A note has a text file, and an index lists all notes. Make the death between the two writes an action of its own. The spec says what must be there after a restart:

```kotlin
data class Library(val notes: Map<String, String> = emptyMap())

val librarySpec = spec(Library()) {
    for (title in listOf("a", "b")) {
        action("save $title", { title !in notes }) { Library(notes + (title to "text")) }
        action("save $title, dies between the writes", { title !in notes }) { this }
    }
    mayStop { notes.size == 2 }
}
```

```kotlin
class Died : Exception()

class NoteFiles(private val folder: File, private val betweenWrites: () -> Unit = {}) {
    private val index = File(folder, "index")

    fun save(title: String, text: String) {
        index.appendText("$title\n")
        betweenWrites()
        File(folder, title).writeText(text)
    }

    fun load() = Library(titles().associateWith { File(folder, it).takeIf(File::exists)?.readText() ?: "MISSING" })

    private fun titles() = if (index.exists()) index.readLines() else emptyList()
}
```

`observe` opens the files again, like a new process:

```kotlin
@Test
fun codeFollowsSpec() = runTest {
    librarySpec.checkCode(
        create = { Files.createTempDirectory("notes").toFile() },
        observe = { NoteFiles(it).load() },
        close = { it.deleteRecursively() },
    ) {
        for (title in listOf("a", "b")) {
            on("save $title") { NoteFiles(it).save(title, "text") }
            on("save $title, dies between the writes") {
                try {
                    NoteFiles(it, betweenWrites = { throw Died() }).save(title, "text")
                } catch (_: Died) {
                }
            }
        }
    }
}
```

```text
CODE_DIFFERS
order:
  start: Library(notes={})
  1. save a, dies between the writes: Library(notes={})
code: Library(notes={a=MISSING})
do: Show the order to the user. Fix the code, or ask the user whether the spec is wrong. Do not change the spec alone.

states: 4
```

Write the text first and the index last, and the check passes. It covers only a death between the writes. A file that is only half written needs an action of its own.

## An update changes the database

A test of a migration often starts with one hand-made database. Here every state of the old version is updated:

```kotlin
val updateSpec = spec(Tasks()) {
    for (task in listOf("a", "b")) {
        action("add $task", { version == 1 && task !in folders }) { copy(folders = folders + (task to null)) }
        action("move $task to work", { version == 1 && task in folders }) { copy(folders = folders + (task to "work")) }
        action("delete $task", { task in folders }) { copy(folders = folders - task) }
    }
    action("update the app", { version == 1 }) { copy(version = 2) }
    mayStop { version == 2 }
}
```

```kotlin
// The names of the folders move to a table of their own.
fun update() {
    run("CREATE TABLE folder (id INTEGER PRIMARY KEY, name TEXT UNIQUE)")
    run("INSERT INTO folder (name) SELECT DISTINCT folder FROM task WHERE folder IS NOT NULL")
    run("CREATE TABLE newTask (name TEXT PRIMARY KEY, folderId INTEGER)")
    run("INSERT INTO newTask SELECT task.name, folder.id FROM task JOIN folder ON folder.name = task.folder")
    run("DROP TABLE task")
    run("ALTER TABLE newTask RENAME TO task")
    version = 2
}
```

```text
CODE_DIFFERS
order:
  start: Tasks(version=1, folders={})
  1. add a: Tasks(version=1, folders={a=null})
  2. update the app: Tasks(version=2, folders={a=null})
code: Tasks(version=2, folders={})
do: Show the order to the user. Fix the code, or ask the user whether the spec is wrong. Do not change the spec alone.

states: 18
```

A task without a folder disappears, because `JOIN` leaves it out. `LEFT JOIN` keeps it. The [whole test](../kt-la/src/jvmTest/kotlin/io/github/l2hyunwoo/ktla/docs/TaskDatabase.kt) uses SQLite.

## The system kills the process

`ActivityScenario.recreate()` keeps the view model, so it does not show what is lost with the process. To see that, put the test into a module of its own with the `com.android.test` plugin. It then runs in another process than the app:

```kotlin
android {
    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}
```

Make the death an action that keeps the state, `action("process death") { this }`, and drive the app with UI Automator:

```kotlin
on("process death") {
    val before = device.executeShellCommand("pidof $APP")
    check(before.isNotBlank())
    device.pressHome()
    check(device.wait(Until.gone(By.pkg(APP)), 5_000))
    val deadline = android.os.SystemClock.elapsedRealtime() + 5_000
    while (device.executeShellCommand("pidof $APP") == before) {
        check(android.os.SystemClock.elapsedRealtime() < deadline) { "The app is still running" }
        device.executeShellCommand("am kill $APP")
        Thread.sleep(50)
    }
    context.startActivity(context.packageManager.getLaunchIntentForPackage(APP))
    check(device.wait(Until.hasObject(By.pkg(APP)), 10_000))
}
```

We tried this on emulators with Android 14 and 16. On Android 7, `am kill` did not end the app.
