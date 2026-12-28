package io.github.l2hyunwoo.ktla.tlc

import java.io.File
import java.nio.file.Files

/** The files of TLC for a spec in `src/test/tlc`: new ones if TLC_JAR is set, else the recorded ones. */
class Graphs(private val name: String, private val spec: String = name, private val config: String = name, private val dump: String = "dot,actionlabels") {
    private val folder = File("src/test/tlc")
    private val files: File by lazy {
        val jar = System.getenv("TLC_JAR").orEmpty()
        if (jar.isEmpty() || name == "QueueOldTlc") File(folder, "recorded") else runTlc(File(jar))
    }

    fun <S : Any> read(config: File = File(folder, "${this.config}.cfg"), toState: (Map<String, Any>) -> S): TlcGraph<S> =
        readTlcGraph(File(files, "$name.dot"), File(files, "$name.log"), config, toState)

    private fun runTlc(jar: File): File {
        val out = Files.createTempDirectory("tlc").toFile()
        folder.listFiles { file -> file.extension in setOf("tla", "cfg") }!!.forEach { it.copyTo(File(out, it.name)) }
        val java = File(System.getProperty("java.home"), "bin/java").path
        ProcessBuilder(
            java, "-Djava.io.tmpdir=$out", "-cp", jar.absolutePath, "tlc2.TLC", "-deadlock", "-workers", "1",
            "-dump", dump, "$name.dot", "-config", "$config.cfg", "$spec.tla",
        ).directory(out).redirectErrorStream(true).redirectOutput(File(out, "$name.log")).start().waitFor()
        return out
    }
}
