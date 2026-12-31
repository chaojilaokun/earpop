plugins {
    id("org.jetbrains.kotlin.jvm")
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

tasks.test {
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

val ktlint by configurations.creating

dependencies {
    ktlint("com.pinterest.ktlint:ktlint-cli:1.5.0")
}

tasks.register<JavaExec>("ktlint") {
    group = "verification"
    description = "Runs ktlint on the protocol module sources."
    mainClass.set("com.pinterest.ktlint.Main")
    classpath = ktlint
    workingDir = project.projectDir
    args("src/main/kotlin", "src/test/kotlin")
}

tasks.register<JavaExec>("ktlintFormat") {
    group = "verification"
    description = "Formats the protocol module sources with ktlint."
    mainClass.set("com.pinterest.ktlint.Main")
    classpath = ktlint
    workingDir = project.projectDir
    args("--format", "src/main/kotlin", "src/test/kotlin")
}
