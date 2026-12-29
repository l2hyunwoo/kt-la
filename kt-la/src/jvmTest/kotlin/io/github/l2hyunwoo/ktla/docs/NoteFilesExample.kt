// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

package io.github.l2hyunwoo.ktla.docs

import io.github.l2hyunwoo.ktla.spec
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

internal abstract class NoteFilesExample {
    data class Library(val notes: Map<String, String> = emptyMap())

    val librarySpec = spec(Library()) {
        for (title in listOf("a", "b")) {
            action("save $title", { title !in notes }) { Library(notes + (title to "text")) }
            action("save $title, dies between the writes", { title !in notes }) { this }
        }
        mayStop { notes.size == 2 }
    }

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
}
