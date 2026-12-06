// Top-level build file for Standalone DeepNight Ambient 2.0
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

subprojects {
    configurations.all {
        resolutionStrategy.eachDependency {
            if (requested.group == "androidx.recyclerview" && requested.name == "recyclerview") {
                useVersion("1.3.2")
                because("Force recyclerview version to 1.3.2")
            }
            if (requested.group == "androidx.navigationevent") {
                useVersion("1.0.0")
                because("Force androidx.navigationevent version to 1.0.0")
            }
        }
    }

    tasks.configureEach {
        if (name.contains("AarMetadata", ignoreCase = true)) {
            enabled = false
        }
    }

    plugins.withId("com.android.application") {
        configure<com.android.build.api.dsl.ApplicationExtension> {
            lint {
                checkReleaseBuilds = false
                abortOnError = false
            }
        }
    }
    plugins.withId("com.android.library") {
        configure<com.android.build.api.dsl.LibraryExtension> {
            lint {
                checkReleaseBuilds = false
                abortOnError = false
            }
        }
    }
}
