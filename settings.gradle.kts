// Copyright 2026 HyunWoo Lee
// SPDX-License-Identifier: Apache-2.0

rootProject.name = "kt-la"

pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

include(":kt-la", ":kt-la-plus")
