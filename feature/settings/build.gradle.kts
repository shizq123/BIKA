plugins {
    alias(libs.plugins.bika.android.feature.impl)
    alias(libs.plugins.bika.android.library.compose)
}

android {
    namespace = "com.shizq.bika.feature.settings.impl"
}

dependencies {
    implementation(projects.core.domain)
    implementation(projects.core.download)

    implementation(libs.coil.compose)
    implementation(libs.flowredux)
    implementation(libs.androidx.activity.compose)
    testImplementation(libs.kotlinx.coroutines.test)
    // 测试把真实的 data 层实现接到假的 HTTP 引擎与内存存储上，需要直接构造底层数据源。
    // 仅测试作用域：生产代码仍然只能经由 Repository 接口访问这些模块
    testImplementation(projects.core.datastore)
}
