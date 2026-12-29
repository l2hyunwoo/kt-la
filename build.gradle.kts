// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

plugins {
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.mavenPublish) apply false
    base
}

apply(from = "gradle/spotless.gradle.kts")
