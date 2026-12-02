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
        maven { url = uri("https://jitpack.io") }      // the keyboard's colour picker (HeliBoard)
    }
}

rootProject.name = "Wingman"
include(":app")
include(":keyboard")   // the Wingman Keyboard: HeliBoard (GPL-3.0) with Wingman's replies
