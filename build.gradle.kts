import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    alias(libs.plugins.kotlin.jvm)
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
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
