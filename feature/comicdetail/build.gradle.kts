plugins {
    alias(libs.plugins.bika.android.feature.impl)
    alias(libs.plugins.bika.android.library.compose)
}

android {
    namespace = "com.shizq.bika.feature.comicdetail.impl"
}

dependencies {
    implementation(projects.core.domain)
    // 此前靠 domain -> data -> download 的 api 传递才编译得过，现在显式声明
    implementation(projects.core.download)

    implementation(libs.androidx.paging.compose)
    implementation(libs.coil.compose)
    implementation(libs.flowredux)
    implementation(libs.telephoto)

    testImplementation(libs.androidx.test.core)
    testImplementation(libs.robolectric)
    testImplementation(kotlin("test"))
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.coroutines.test)
}