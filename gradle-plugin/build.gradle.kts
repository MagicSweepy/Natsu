import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    kotlin("jvm") version "2.3.0"
    `java-gradle-plugin`
}

group = "dev.natsu"
version = "0.0.1"

dependencies {
    implementation("dev.natsu:natsu:0.0.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation(kotlin("test-junit"))
    testImplementation(gradleTestKit())
}

gradlePlugin {
    plugins {
        create("natsu") {
            id = "dev.natsu"
            implementationClass = "dev.natsu.gradle.NatsuPlugin"
        }
    }
}

extensions.configure<JavaPluginExtension> {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

extensions.configure<KotlinJvmProjectExtension> {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_1_8)
        javaParameters.set(true)
        if (JavaVersion.current().majorVersion.toInt() >= 9) {
            freeCompilerArgs.add("-Xjdk-release=1.8")
        }
    }
}

tasks.test {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
