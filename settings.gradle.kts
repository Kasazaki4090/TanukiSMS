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
    }
}

rootProject.name = "TanukiSMS"

// L1 & L2: Pure Kotlin/JVM shared layers (no Android SDK required)
include(":core-rules")
include(":ipc-bridge")

// L3: Zygisk agent (pure JVM + compileOnly android.jar stub -> converted to agent.dex via d8)
include(":zygisk-module:agent")

// L4: Android Management APK
include(":app")
