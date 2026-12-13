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
        // The PICO Spatial SDK is published here.
        maven("https://artifact.bytedance.com/repository/Volcengine") { content { includeGroupByRegex("com\\.pico.*") } }
    }
}

rootProject.name = "dry-run"

include(":core", ":server")

// The headset app needs the Android SDK; the planner's container is built without it.
if (System.getenv("PLANNER_ONLY") == null) include(":app")
