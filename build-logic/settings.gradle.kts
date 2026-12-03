pluginManagement {
    repositories {
        google()
        // CI 出口 IP 共享，repo.maven.apache.org 会回 HTTP 429。Google 的 Maven Central
        // 镜像是完整副本，只在 CI 里插到前面；本地构建仓库顺序不变。
        if (providers.environmentVariable("CI").isPresent) {
            maven("https://maven-central.storage-download.googleapis.com/maven2/") {
                name = "MavenCentralMirror"
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        if (providers.environmentVariable("CI").isPresent) {
            maven("https://maven-central.storage-download.googleapis.com/maven2/") {
                name = "MavenCentralMirror"
            }
        }
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "build-logic"
include(":convention")
