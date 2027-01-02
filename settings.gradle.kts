pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Google이 운영하는 Maven Central의 공식 미러. 여러 사람이 IP를 나눠 쓰는 곳에서는 원본이 자주 막힌다(429).
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
    }
}
rootProject.name = "Caerbannog"
include(":app")
