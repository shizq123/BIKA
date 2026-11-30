plugins {
    alias(libs.plugins.bika.android.library)
    alias(libs.plugins.bika.hilt)
}

android {
    namespace = "com.shizq.bika.core.download"

    testOptions.unitTests.isIncludeAndroidResources = true
}

dependencies {
    // DownloadTask 的公开字段用到 core:model 的 DownloadStatus / DownloadErrorCode
    api(projects.core.common)
    api(projects.core.model)

    implementation(projects.core.database)
    implementation(projects.core.datastore)
    implementation(projects.core.network)

    implementation(libs.androidx.core.ktx)

    api(libs.kotlinx.datetime)

    implementation(libs.okhttp)
    implementation(libs.okio)

    implementation(libs.androidx.tracing.ktx)
    implementation(libs.androidx.work.ktx)
    implementation(libs.hilt.ext.work)
    ksp(libs.hilt.ext.compiler)

    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
}