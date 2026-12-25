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
        mavenCentral()
        maven("https://jitpack.io")
    }
}

rootProject.name = "aim-android"
include(":app")
include(":core:common")
include(":core:model")
include(":core:design")
include(":core:storage")
include(":core:navigation")
include(":core:aim-sdk")
include(":core:rtc")
include(":core:notification")
include(":feature:auth")
include(":feature:conversations")
include(":feature:chat")
include(":feature:contacts")
include(":feature:calls")
include(":feature:search")
include(":feature:profile")
include(":feature:sticker")
include(":feature:discovery")
include(":feature:qr")
include(":feature:browser")