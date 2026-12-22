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

rootProject.name = "UniversalIPTV"

include(
    ":core",
    ":core-model",
    ":core-network",
    ":core-database",
    ":core-player",
    ":core-ui",
    ":provider-m3u",
    ":provider-xtream",
    ":provider-stalker",
    ":provider-json",
    ":feature-home",
    ":feature-live-tv",
    ":feature-movies",
    ":feature-series",
    ":feature-epg",
    ":feature-playlists",
    ":feature-settings",
    ":app"
)
