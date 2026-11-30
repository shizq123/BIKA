plugins {
    alias(libs.plugins.bika.android.feature.impl)
    alias(libs.plugins.bika.android.library.compose)
}

android {
    namespace = "com.shizq.bika.feature.reader.impl"
}

dependencies {
    implementation(projects.core.domain)
    implementation(projects.core.download)

    implementation(libs.androidx.paging.compose)
    implementation(libs.coil.compose)
    implementation(libs.flowredux)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.telephoto)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.robolectric)
    // 测试把真实的 data 层实现接到假的 HTTP 引擎与内存存储上，需要直接构造底层数据源。
    // 仅测试作用域：生产代码仍然只能经由 Repository 接口访问这些模块
    testImplementation(projects.core.database)
    testImplementation(projects.core.datastore)
    testImplementation(projects.core.network)
}