pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        mavenCentral()
        maven {
            name = "MorphismMC Maven"
            url = uri("https://repo.morphismmc.net/releases")
        }
    }
}

rootProject.name = "natsu-gradle-plugin"

includeBuild("..")
