pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "home-dashboard"
// core = UI-free data/logic (embeddable in another app)
// ui   = Compose composables (HomeDashboard(...)), embeddable library
// desktop = standalone window app + packaging
include(":core", ":ui", ":desktop")
