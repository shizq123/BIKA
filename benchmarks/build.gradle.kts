plugins {
    alias(libs.plugins.baselineprofile)
    alias(libs.plugins.bika.android.test)
}

android {
    namespace = "com.shizq.bika.benchmarks"

    defaultConfig {
        minSdk = 28
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "APP_BUILD_TYPE_SUFFIX", "\"\"")
    }

    buildFeatures {
        buildConfig = true
    }

    // Use the same flavor dimensions as the application to allow generating Baseline Profiles on prod,
    // which is more close to what will be shipped to users (no fake data), but has ability to run the
    // benchmarks on demo, so we benchmark on stable data.
//    configureFlavors(this) { flavor ->
//        buildConfigField(
//            "String",
//            "APP_FLAVOR_SUFFIX",
//            "\"${flavor.applicationIdSuffix ?: ""}\""
//        )
//    }

    testOptions.managedDevices.localDevices {
        create("pixel6Api33") {
            device = "Pixel 6"
            apiLevel = 33
            systemImageSource = "aosp"
        }
    }

    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

// 默认用 GMD，保证本地与 CI 一致。手头已有设备或模拟器时，可加
// -Pbika.baselineProfile.useConnectedDevices=true 直接在它上面生成
// （需要已 root，或 Android 13+）。首页路径只有在已登录的设备上才采集得到。
val onConnectedDevices = providers.gradleProperty("bika.baselineProfile.useConnectedDevices")
    .map(String::toBoolean)
    .getOrElse(false)

baselineProfile {
    // This specifies the managed devices to use that you run the tests on.
    managedDevices.clear()
    if (!onConnectedDevices) managedDevices += "pixel6Api33"

    useConnectedDevices = onConnectedDevices
}

dependencies {
    implementation(libs.androidx.benchmark.macro)
    implementation(libs.androidx.test.core)
    implementation(libs.androidx.test.espresso.core)
    implementation(libs.androidx.test.ext)
    implementation(libs.androidx.test.rules)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.uiautomator)
}