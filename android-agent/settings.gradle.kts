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
        // Chỉ cho file Android giả lập của Robolectric (~150 MB): dùng bản đã có trên máy nếu có,
        // tránh tải lại từ Maven Central (hay bị giới hạn 429). Mọi thư viện khác vẫn lấy từ mạng.
        mavenLocal { content { includeModule("org.robolectric", "android-all-instrumented") } }
        google()
        mavenCentral()
    }
}
rootProject.name = "MotNgumAgent"
include(":app", ":grab-simulator")
