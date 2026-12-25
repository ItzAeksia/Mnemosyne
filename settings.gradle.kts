pluginManagement {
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
rootProject.name = "Mnemosyne"
include(":core")
// The model tests run on a machine without the Android tools.
if (System.getenv("CORE_ONLY") == null) include(":app")
