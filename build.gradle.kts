import org.gradle.api.tasks.PathSensitivity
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
    // TextMateGrammarTest reads the editor grammars directly, so rerun tests when they change.
    inputs.dir(layout.projectDirectory.dir("editors")).withPathSensitivity(PathSensitivity.RELATIVE)
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

tasks.register<JavaExec>("smokeTest") {
    group = "verification"
    description = "Runs the CLI, the generated jar and class file checks on JDK 8/21/25 " +
        "(pass -Pjdk8=/-Pjdk21=/-Pjdk25=, set JDK8_HOME/JDK21_HOME/JDK25_HOME, " +
        "or rely on actions/setup-java's JAVA_HOME_<version>_X64)."
    dependsOn("installDist", "testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("dev.natsu.smoke.SmokeKt")
    args(
        layout.buildDirectory.get().asFile.absolutePath,
        providers.gradleProperty("jdk8").getOrElse(""),
        providers.gradleProperty("jdk21").getOrElse(""),
        providers.gradleProperty("jdk25").getOrElse(""),
    )
}