import com.android.build.api.variant.FilterConfiguration
import com.android.build.api.variant.impl.VariantOutputImpl
import java.util.Properties

plugins {
    alias(libs.plugins.bika.android.application)
    alias(libs.plugins.bika.android.application.compose)
    alias(libs.plugins.bika.hilt)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "com.shizq.bika"

    defaultConfig {
        applicationId = "com.shizq.bika"
        versionCode = 79
        versionName = "1.11.28"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        val localProps = Properties().apply {
            val f = rootProject.file("local.properties")
            if (f.exists()) load(f.inputStream())
        }
        create("keyStore") {
            storeFile = file(localProps.getProperty("STORE_FILE", "appkey.jks"))
            storePassword = localProps.getProperty("STORE_PASSWORD", "123456")
            keyAlias = localProps.getProperty("KEY_ALIAS", "shizq")
            keyPassword = localProps.getProperty("KEY_PASSWORD", "123456")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("keyStore")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            signingConfig = signingConfigs.getByName("keyStore")
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = false
        }
    }

    buildFeatures {
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    androidResources {
        // 应用自带文案只有中文，其余语言全部来自 AppCompat / Material / Coil 等库。
        // 只保留中文（简/繁/港）；库里的其它语言变体在 resources.arsc 里是按语言
        // 整块存储、无法再压缩的体积，对中文用户没有价值，删掉后会回退到库的英文默认值。
        // 注意 aapt2 的 -c 参数要求 region 用 `r` 前缀（zh-rCN），不能写 zh-CN。
        localeFilters += setOf("zh-rCN", "zh-rTW", "zh-rHK")
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/DEPENDENCIES"
            excludes += "/META-INF/LICENSE"
            excludes += "/META-INF/LICENSE.txt"
            excludes += "/META-INF/license.txt"
            excludes += "/META-INF/NOTICE"
            excludes += "/META-INF/NOTICE.txt"
            excludes += "/META-INF/notice.txt"
            excludes += "/META-INF/ASL2.0"
            // 各依赖 AAR 里逐份重复的 LICENSE.txt（每个 10 KB，共 9 份约 32 KB 压缩体积）。
            // 只保留根目录的一份 NOTICE，许可证信息不会丢。
            excludes += "META-INF/**/LICENSE.txt"
        }
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val abi = output.filters.find { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
            val suffix = when (abi) {
                "arm64-v8a" -> "_arm64-v8a"
                "armeabi-v7a" -> "_armeabi-v7a"
                else -> if (!abi.isNullOrEmpty()) "_$abi" else ""
            }
            (output as? VariantOutputImpl)?.outputFileName = "BIKA_v${output.versionName.get()}$suffix.apk"
        }
    }
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.download)
    implementation(projects.core.domain)
    implementation(projects.core.logging)
    implementation(projects.core.ui)
    implementation(projects.sync.work)

    implementation(projects.feature.comicdetail)
    implementation(projects.feature.reader)
    implementation(projects.feature.settings)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation.layout)
    implementation(libs.androidx.compose.material.iconsExtended)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material3.adaptive.layout)
    implementation(libs.androidx.compose.material3.adaptive.navigation)
    implementation(libs.androidx.compose.material3.windowSizeClass)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.lifecycle.runtimeCompose)
    implementation(libs.androidx.lifecycle.viewModel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.savedstate.compose)
    implementation(libs.androidx.tracing.ktx)
    implementation(libs.androidx.window.core)
    implementation(libs.coil.kt)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.appcompat)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)

    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)

    implementation(libs.coil.compose)

    implementation(libs.reorderable)

    implementation(libs.flowredux)

    // Baseline Profile 的生产者。缺了这一行，generateReleaseBaselineProfile 不会运行
    // :benchmarks 里的任何生成器，只会空跑并打印 variantHasNoBaselineProfileDependency 警告
    baselineProfile(projects.benchmarks)

    // 测试框架依赖：仅测试作用域，避免打进 release APK
    testImplementation(kotlin("test"))
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.androidx.compose.ui.test)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.ktor.client.content.negotiation)
    testImplementation(libs.ktor.serialization.kotlinx.json)
    // 测试把真实的 data 层实现接到假的 HTTP 引擎与内存存储上，需要直接构造底层数据源。
    // 仅测试作用域：生产代码仍然只能经由 Repository 接口访问这些模块
    testImplementation(projects.core.database)
    testImplementation(projects.core.datastore)
    testImplementation(projects.core.network)

    // Compose UI 交互测试（instrumented）
    androidTestImplementation(libs.androidx.compose.ui.test)
    debugImplementation(libs.androidx.compose.ui.testManifest)
}

baselineProfile {
    // Don't build on every iteration of a full assemble.
    // Instead enable generation directly for the release build variant.
    automaticGenerationDuringBuild = false

    // Make use of Dex Layout Optimizations via Startup Profiles
    dexLayoutOptimization = true
}