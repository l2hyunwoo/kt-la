// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

import org.jetbrains.kotlin.lexer.KotlinLexer
import org.jetbrains.kotlin.lexer.KtTokens

buildscript {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
    dependencies {
        val libs = project.extensions.getByType<org.gradle.api.artifacts.VersionCatalogsExtension>().named("libs")
        classpath("com.diffplug.spotless:spotless-plugin-gradle:${libs.findPlugin("spotless").get().get().version}")
        classpath("org.jetbrains.kotlin:kotlin-compiler-embeddable:${libs.findVersion("kotlin").get()}")
    }
}

apply<com.diffplug.gradle.spotless.SpotlessPlugin>()

configure<com.diffplug.gradle.spotless.SpotlessExtension> {
    val compactStatements = mapOf("ktlint_standard_statement-wrapping" to "disabled", "ktlint_standard_no-semi" to "disabled")
    kotlin {
        target("kt-la/src/*/kotlin/**/*.kt", "kt-la-plus/src/*/kotlin/**/*.kt")
        targetExclude("**/generated/**", "**/vendor/**", "**/third_party/**")
        custom("Kotlin layout", KotlinLayout)
        ktlint("1.8.0").setEditorConfigPath(".editorconfig").editorConfigOverride(compactStatements)
    }
    kotlinGradle {
        target("*.gradle.kts", "gradle/spotless.gradle.kts", "kt-la/build.gradle.kts", "kt-la-plus/build.gradle.kts")
        custom("Kotlin layout", KotlinLayout)
        ktlint("1.8.0").setEditorConfigPath(".editorconfig").editorConfigOverride(compactStatements)
    }
}

object KotlinLayout : com.diffplug.spotless.FormatterFunc, java.io.Serializable {
    private const val header = "// Copyright 2026 HyunWoo Lee\n// SPDX-License-Identifier: Apache-2.0\n\n"

    override fun apply(source: String): String = buildString {
        val notice = source.lineSequence().takeWhile {
            val line = it.trimStart()
            line.isEmpty() || line.startsWith("//") || line.startsWith("/*") || line.startsWith("*")
        }
        if (notice.none { it.contains("Copyright", ignoreCase = true) }) append(header)

        val lexer = KotlinLexer()
        lexer.start(source)
        var previous = KtTokens.WHITE_SPACE
        var before = KtTokens.WHITE_SPACE
        var composable = false
        while (lexer.tokenType != null) {
            val type = lexer.tokenType!!
            val token = lexer.tokenText
            lexer.advance()
            if (type == KtTokens.WHITE_SPACE) {
                when {
                    previous == KtTokens.EQ -> append(' ')
                    before == KtTokens.CLASS_KEYWORD && previous == KtTokens.IDENTIFIER && lexer.tokenType == KtTokens.AT -> append(' ')
                    lexer.tokenType == KtTokens.AT && source.startsWith("@Composable ", lexer.tokenStart) && '\n' !in token -> append('\n')
                    composable && '\n' !in token -> append('\n')
                    else -> append(token)
                }
            } else {
                append(token)
                composable = previous == KtTokens.AT && token == "Composable"
                before = previous
                previous = type
            }
        }
    }
}
