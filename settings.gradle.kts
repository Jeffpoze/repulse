pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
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

rootProject.name = "repulse"

include(":mobile")
include(":wear")
include(":core:model")
include(":core:workout")
include(":core:database")
include(":core:sync")
include(":core:lan-sync")
include(":core:activity")
include(":core:nj-sync")
include(":core:fitness")
include(":core:ai")
include(":shared")
