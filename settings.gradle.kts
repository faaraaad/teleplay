pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        google()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        mavenCentral()
        google()
        // Only NewPipe Extractor is published here.
        maven {
            url = uri("https://jitpack.io")
            content { includeGroupByRegex("com\\.github\\.(teamnewpipe|TeamNewPipe).*") }
        }
    }
}

rootProject.name = "TelePlay"
include(":app")
