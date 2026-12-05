pluginManagement {
    // Convention plugins (build logic shared by all modules).
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "nexus-ai-studio"

// Entry point
include(":app")

// Foundation modules — features depend on these, never the other way round.
include(":core:common")
include(":core:designsystem")
