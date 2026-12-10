import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

group = "dev.natsu"
version = "0.0.1"

layout.buildDirectory.set(layout.projectDirectory.dir("build/gradle"))

extensions.configure<KotlinJvmProjectExtension> {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_1_8)
        javaParameters.set(true)
        freeCompilerArgs.add("-Xjsr305=strict")
        if (JavaVersion.current().majorVersion.toInt() >= 9) {
            freeCompilerArgs.add("-Xjdk-release=1.8")
        }
    }
}

extensions.configure<JavaPluginExtension> {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

dependencies {
    implementation(libs.asm)
    implementation(libs.opkode.core)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.asm.util)
    testRuntimeOnly(libs.junit.platform.launcher)
}

configurations.configureEach {
    // opkode is built against Kotlin 2.4.21; keep this project's stdlib at its pinned compiler version.
    resolutionStrategy.force("org.jetbrains.kotlin:kotlin-stdlib:${libs.versions.kotlin.get()}")
}

application {
    mainClass.set("dev.natsu.command.MainKt")
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    jvmArgs("-Dfile.encoding=UTF-8")
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}