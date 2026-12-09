import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

application {
    mainClass.set("dev.expenselogger.email.probe.MainKt")
}

tasks.named<JavaExec>("run") {
    // Resolve relative paths like --output probe-output/coverage.csv from repo root.
    workingDir = rootProject.projectDir
}

dependencies {
    implementation(project(":core"))
    testImplementation("junit:junit:4.13.2")
}
