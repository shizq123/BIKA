plugins {
    alias(libs.plugins.bika.android.library)
    alias(libs.plugins.bika.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.shizq.bika.core.data"
}

dependencies {
    // 对外只暴露领域模型与通用工具；数据库、存储、网络是本模块的实现细节，
    // 上层只能通过这里的 Repository 接口访问，无法 import 到 DAO、DataStore 数据源或网络 DTO
    api(projects.core.common)
    api(projects.core.model)

    implementation(projects.core.database)
    implementation(projects.core.datastore)
    implementation(projects.core.network)

    // ChapterRepository 的公开签名里有 PagingData
    api(libs.androidx.paging.runtime)

    implementation(libs.coil.core)
    implementation(libs.kotlinx.datetime)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.ktor.client.content.negotiation)
    testImplementation(libs.ktor.serialization.kotlinx.json)
}