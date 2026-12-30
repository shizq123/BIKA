package com.shizq.bika

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.tasks.testing.Test
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.kotlin.dsl.assign
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.extra
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinBaseExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/**
 * Configure base Kotlin with Android options
 */
internal fun Project.configureKotlinAndroid(
    commonExtension: CommonExtension,
) {
    // Force disable JDK image generation to avoid jlink errors on some systems.
    extra.set("android.jdk.generate_jdk_image", "false")
    extra.set("android.generateJdkImage", "false")
    extra.set("android.jdk.generateJdkImage", "false")

    commonExtension.apply {
        compileSdk = 37

        defaultConfig.apply {
            minSdk = 26
        }

        compileOptions.apply {
            // https://developer.android.com/studio/write/java11-minimal-support-table
            sourceCompatibility = JavaVersion.VERSION_21
            targetCompatibility = JavaVersion.VERSION_21
        }
    }

    // Use Java Toolchain to ensure the correct JDK is used, avoiding JREs from IDE extensions.
    extensions.configure<JavaPluginExtension> {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(21))
        }
    }

    configureKotlin<KotlinAndroidProjectExtension>()
    configureRobolectricMirror()
}

/**
 * Configure Robolectric's runtime Maven artifact repository on CI.
 *
 * `settings.gradle.kts` mirrors only Gradle dependency resolution; Robolectric downloads
 * `android-all-instrumented` directly from `repo1.maven.org` inside the forked test JVM,
 * which frequently fails with HTTP 429 on GitHub Actions shared egress IPs.
 */
private fun Project.configureRobolectricMirror() {
    val explicitRepoUrl = providers.systemProperty("robolectric.dependency.repo.url").orNull
    val repoUrl = explicitRepoUrl ?: providers.environmentVariable("CI")
        .map { "https://maven-central.storage-download.googleapis.com/maven2" }
        .orNull
    if (repoUrl != null) {
        tasks.withType<Test>().configureEach {
            if (!systemProperties.containsKey("robolectric.dependency.repo.url")) {
                systemProperty("robolectric.dependency.repo.url", repoUrl)
            }
        }
    }
}

/**
 * Configure base Kotlin options for JVM (non-Android)
 */
internal fun Project.configureKotlinJvm() {
    extensions.configure<JavaPluginExtension> {
        // https://developer.android.com/studio/write/java11-minimal-support-table
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(21))
        }
    }

    configureKotlin<KotlinJvmProjectExtension>()
}

/**
 * Configure base Kotlin options
 */
private inline fun <reified T : KotlinBaseExtension> Project.configureKotlin() = configure<T> {
    // Treat all Kotlin warnings as errors (disabled by default)
    // Override by setting warningsAsErrors=true in your ~/.gradle/gradle.properties
    val warningsAsErrors = providers.gradleProperty("warningsAsErrors").map {
        it.toBoolean()
    }.orElse(false)
    when (this) {
        is KotlinAndroidProjectExtension -> compilerOptions
        is KotlinJvmProjectExtension -> compilerOptions
        else -> TODO("Unsupported project extension $this ${T::class}")
    }.apply {
        jvmTarget = JvmTarget.JVM_21
        allWarningsAsErrors = warningsAsErrors
        freeCompilerArgs.add(
            "-opt-in=kotlin.uuid.ExperimentalUuidApi",
        )
        freeCompilerArgs.add(
            /**
             * Remove this args after Phase 3.
             * https://kotlinlang.org/api/latest/jvm/stdlib/kotlin/-consistent-copy-visibility/#deprecation-timeline
             *
             * Deprecation timeline
             * Phase 3. (Supposedly Kotlin 2.2 or Kotlin 2.3).
             * The default changes.
             * Unless ExposedCopyVisibility is used, the generated 'copy' method has the same visibility as the primary constructor.
             * The binary signature changes. The error on the declaration is no longer reported.
             * '-Xconsistent-data-class-copy-visibility' compiler flag and ConsistentCopyVisibility annotation are now unnecessary.
             */
            "-Xconsistent-data-class-copy-visibility",
        )
    }
}