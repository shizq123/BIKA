pluginManagement {
    includeBuild("build-logic")
    repositories {
        gradlePluginPortal()
        google()
        // 与下面 dependencyResolutionManagement 同一个理由：CI 上 repo.maven.apache.org
        // 会回 429，插件侧的依赖解析同样会卡住。
        if (providers.environmentVariable("CI").isPresent) {
            maven("https://maven-central.storage-download.googleapis.com/maven2/") {
                name = "MavenCentralMirror"
            }
        }
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        // CI 的出口 IP 是共享的，repo.maven.apache.org 会直接回 HTTP 429，依赖解析阶段就失败。
        // Robolectric 的 nativeruntime-dist-compat（152 MB）最先中招，报错停在
        // hiltAggregateDepsDebugUnitTest，看起来像测试挂了，其实一个用例都没跑。
        // Google 的 Maven Central 镜像是完整副本：只放在 google() 之后（前者有 content
        // 过滤，不会为 androidx 之外的组请求它），mavenCentral() 留作兜底。
        // 本地构建不设置 CI 环境变量，仓库顺序保持不变。
        if (providers.environmentVariable("CI").isPresent) {
            maven("https://maven-central.storage-download.googleapis.com/maven2/") {
                name = "MavenCentralMirror"
            }
        }
        mavenCentral()
    }
}

rootProject.name = "BIKA"

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")
include(":app")
include(":benchmarks")
include(":core:common")
include(":core:data")
include(":core:database")
include(":core:datastore")
include(":core:designsystem")
include(":core:domain")
include(":core:download")
include(":core:logging")
include(":core:model")
include(":core:network")
include(":core:testing")
include(":core:ui")

include(":feature:comicdetail")
include(":feature:reader")
include(":feature:settings")

include(":sync:work")