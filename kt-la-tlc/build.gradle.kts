import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.mavenPublish)
}

group = "io.github.l2hyunwoo"
evaluationDependsOn(":kt-la")
version = project(":kt-la").version

kotlin {
    explicitApi()

    @OptIn(ExperimentalAbiValidation::class)
    abiValidation {
        enabled = true
    }

    compilerOptions {
        jvmTarget = JvmTarget.JVM_11
        freeCompilerArgs.add("-Xjdk-release=11")
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

dependencies {
    api(project(":kt-la"))
    testImplementation(kotlin("test"))
    testImplementation(libs.coroutines.test)
}

tasks.test {
    inputs.dir("src/test/tlc").withPathSensitivity(PathSensitivity.RELATIVE)
    // With a TLC jar the tests read graphs that this TLC writes, else the recorded ones.
    inputs.property("tlcJar", providers.environmentVariable("TLC_JAR").orElse(""))
}

mavenPublishing {
    publishToMavenCentral()
    // Without a key this allows publishToMavenLocal. Maven Central refuses unsigned files.
    if (providers.gradleProperty("signingInMemoryKey").isPresent) signAllPublications()

    pom {
        name = "kt-la-tlc"
        description = "Reads the state graph of a TLA+ spec from TLC, so that kt-la checks Kotlin code against it."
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
