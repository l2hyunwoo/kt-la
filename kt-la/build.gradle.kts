// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.mavenPublish)
}

group = "io.github.l2hyunwoo"
version = "0.2.0"

kotlin {
    explicitApi()

    @OptIn(ExperimentalAbiValidation::class)
    abiValidation {
        enabled = true
    }

    jvm {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
            freeCompilerArgs.add("-Xjdk-release=11")
        }
    }
    macosArm64()
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
        jvmTest.dependencies {
            implementation(libs.sqlite)
        }
    }
}

tasks.named("jvmTest") {
    // DocsTest compares these with real code and output.
    inputs.files(rootProject.file("README.md"), rootProject.file("README.ko.md"), rootProject.file("skills")).withPathSensitivity(PathSensitivity.RELATIVE)
}

mavenPublishing {
    publishToMavenCentral()
    // Without a key this allows publishToMavenLocal. Maven Central refuses unsigned files.
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()

    pom {
        name = "kt-la"
        description = "Checks every reachable state of a spec written in Kotlin, and checks that real code follows it."
        inceptionYear = "2026"
        url = "https://github.com/l2hyunwoo/kt-la"
        licenses {
            license {
                name = "The Apache License, Version 2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
                distribution = "repo"
            }
        }
        developers {
            developer {
                id = "l2hyunwoo"
                name = "HyunWoo Lee"
                url = "https://github.com/l2hyunwoo"
            }
        }
        scm {
            url = "https://github.com/l2hyunwoo/kt-la"
            connection = "scm:git:https://github.com/l2hyunwoo/kt-la.git"
            developerConnection = "scm:git:ssh://git@github.com/l2hyunwoo/kt-la.git"
        }
    }
}
