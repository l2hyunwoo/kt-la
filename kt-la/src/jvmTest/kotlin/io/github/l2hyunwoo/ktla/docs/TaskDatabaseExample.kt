// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.docs

import io.github.l2hyunwoo.ktla.spec
import kotlinx.coroutines.test.runTest
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.Test

internal abstract class TaskDatabaseExample {
    data class Tasks(val version: Int = 1, val folders: Map<String, String?> = emptyMap())

    val updateSpec = spec(Tasks()) {
        for (task in listOf("a", "b")) {
            action("add $task", { version == 1 && task !in folders }) { copy(folders = folders + (task to null)) }
            action("move $task to work", { version == 1 && task in folders }) { copy(folders = folders + (task to "work")) }
            action("delete $task", { task in folders }) { copy(folders = folders - task) }
        }
        action("update the app", { version == 1 }) { copy(version = 2) }
        mayStop { version == 2 }
    }

    class TaskDatabase : AutoCloseable {
        private val db: Connection = DriverManager.getConnection("jdbc:sqlite::memory:")
        private var version = 1

        init {
            run("CREATE TABLE task (name TEXT PRIMARY KEY, folder TEXT)")
        }

        fun run(sql: String) = db.createStatement().use { it.executeUpdate(sql) }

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

        fun load(): Tasks {
            val sql = if (version == 1) "SELECT name, folder FROM task" else "SELECT task.name, folder.name FROM task LEFT JOIN folder ON folder.id = folderId"
            return db.createStatement().use { statement ->
                val rows = statement.executeQuery(sql)
                Tasks(version, buildMap { while (rows.next()) put(rows.getString(1), rows.getString(2)) })
            }
        }

        override fun close() = db.close()
    }

    @Test
    fun codeFollowsSpec() = runTest {
        updateSpec.checkCode(
            create = { TaskDatabase() },
            observe = { it.load() },
            close = { it.close() },
        ) {
            for (task in listOf("a", "b")) {
                on("add $task") { it.run("INSERT INTO task VALUES ('$task', NULL)") }
                on("move $task to work") { it.run("UPDATE task SET folder = 'work' WHERE name = '$task'") }
                on("delete $task") { it.run("DELETE FROM task WHERE name = '$task'") }
            }
            on("update the app") { it.update() }
        }
    }
}
