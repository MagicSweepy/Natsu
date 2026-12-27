import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    id("org.jetbrains.intellij.platform") version "2.5.0"
    kotlin("jvm") version "2.3.0"
}

group = "dev.natsu"
version = "0.0.1"

val localPlatform = providers.gradleProperty("natsu.intellij.local").orNull

repositories {
    mavenCentral()
    maven {
        name = "MorphismMC Maven"
        url = uri("https://repo.morphismmc.net/releases")
    }
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    implementation("dev.natsu:natsu:0.0.1")
    intellijPlatform {
        if (localPlatform != null) {
            local(localPlatform)
        } else {
            intellijIdeaCommunity("2025.1")
        }
        testFramework(TestFrameworkType.Platform)
    }
    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test-junit"))
}

intellijPlatform {
    instrumentCode = false
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "233"
        }
    }
    pluginVerification {
        ides {
            if (localPlatform != null) {
                local(localPlatform)
            } else {
                recommended()
            }
        }
    }
}

extensions.configure<JavaPluginExtension> {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

extensions.configure<KotlinJvmProjectExtension> {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        if (JavaVersion.current().majorVersion.toInt() >= 17) {
            freeCompilerArgs.add("-Xjdk-release=17")
        }
    }
}

tasks.test {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
