import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
}

fun resolveAndroidJar(): File? {
    val localProps = rootProject.file("local.properties")
    val sdkFromProps = if (localProps.exists()) {
        Properties().apply { localProps.inputStream().use(::load) }.getProperty("sdk.dir")
    } else null

    val candidates = listOfNotNull(
        sdkFromProps,
        System.getenv("ANDROID_HOME"),
        System.getenv("ANDROID_SDK_ROOT"),
        System.getenv("LOCALAPPDATA")?.let { "$it\\Android\\Sdk" },
        System.getenv("HOME")?.let { "$it/Android/Sdk" },
    )
    for (root in candidates) {
        val platformsDir = File(root, "platforms")
        if (!platformsDir.isDirectory) continue
        val jar = platformsDir.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("android-") }
            ?.sortedByDescending { it.name }
            ?.map { File(it, "android.jar") }
            ?.firstOrNull { it.isFile }
        if (jar != null) return jar
    }
    return null
}

val androidJar: File? = resolveAndroidJar()

dependencies {
    implementation(project(":ipc-bridge"))
    implementation(libs.kotlinx.serialization.json)
    if (androidJar != null) {
        compileOnly(files(androidJar))
        testImplementation(files(androidJar))
    } else {
        logger.warn("Android SDK android.jar not found; set ANDROID_HOME or local.properties sdk.dir")
    }
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
}

tasks.register<Jar>("agentFatJar") {
    archiveBaseName.set("tanukisms-agent")
    archiveClassifier.set("all")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith(".jar") }
            .map { zipTree(it) }
    })
}
