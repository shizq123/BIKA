plugins {
    alias(libs.plugins.bika.android.library)
    alias(libs.plugins.bika.hilt)
}

android {
    namespace = "com.shizq.bika.core.domain"
}

dependencies {
    // 用例的公开签名里出现 data 层的 Repository 接口与模型，所以这里是 api；
    // data 自己已不再向外传递数据库、存储、网络模块
    api(projects.core.data)
    api(projects.core.model)

    testImplementation(projects.core.testing)
}