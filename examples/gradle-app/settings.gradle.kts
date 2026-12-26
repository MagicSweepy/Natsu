pluginManagement {
    includeBuild("../../gradle-plugin")
    repositories {
        gradlePluginPortal()
        mavenCentral()
        maven {
            name = "MorphismMC Maven"
            url = uri("https://repo.morphismmc.net/releases")
        }
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven {
            name = "MorphismMC Maven"
            url = uri("https://repo.morphismmc.net/releases")
        }
    }
}

rootProject.name = "natsu-gradle-example"
