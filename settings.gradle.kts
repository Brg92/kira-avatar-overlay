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

rootProject.name = "KiraAvatarOverlay"

include(":app")
include(":core:model")
include(":core:common")
include(":domain:environment")
include(":domain:behavior")
include(":rendering:api")
include(":rendering:photoreal2d")
include(":rendering:realistic3d")
include(":overlay")
