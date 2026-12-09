import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("org.jetbrains.kotlin.jvm")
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

dependencies {
    // Pure-JVM Jakarta Mail (IMAPS / READ_ONLY / BODY.PEEK) + Gmail IMAP extensions (X-GM-MSGID / X-GM-RAW)
    implementation("org.eclipse.angus:angus-mail:2.0.3")
    implementation("org.eclipse.angus:gimap:2.0.3")
    // Pure-JVM HTML parsing & table flattening for bank alert emails
    implementation("org.jsoup:jsoup:1.18.3")

    testImplementation("junit:junit:4.13.2")
}
