plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
    application
}

val ktorVersion = "2.3.12"

dependencies {
    implementation("io.ktor:ktor-server-core:$ktorVersion")
    implementation("io.ktor:ktor-server-netty:$ktorVersion")
    implementation("io.ktor:ktor-server-content-negotiation:$ktorVersion")
    implementation("io.ktor:ktor-server-auto-head-response:$ktorVersion")
    implementation("io.ktor:ktor-serialization-kotlinx-json:$ktorVersion")

    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.26.5")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.slf4j:slf4j-simple:2.0.16")
}

application {
    mainClass.set("com.muzice.web.MainKt")
}

val desktopMainClass = "com.muzice.web.DesktopKt"

tasks.register<JavaExec>("runDesktop") {
    group = "application"
    description = "Run Muzice as a desktop app (local server + app window)."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set(desktopMainClass)
}

val stageDesktopInput by tasks.registering(Sync::class) {
    group = "distribution"
    description = "Collects the runtime jars for jpackage."
    from(tasks.named("jar"))
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("desktop-input"))
}

/**
 * FFmpeg (MP3/WAV, tags, cover art) and yt-dlp (optional engine) ship inside the app
 * image when present under tools/. jpackage creates the destination itself, so they
 * are copied in afterwards.
 */
val toolsDir = layout.projectDirectory.dir("../tools")
val stageDesktopTools by tasks.registering(Copy::class) {
    group = "distribution"
    description = "Places FFmpeg and yt-dlp inside the app image."
    from(toolsDir) {
        include("ffmpeg/ffmpeg.exe", "yt-dlp/yt-dlp.exe")
    }
    into(layout.buildDirectory.dir("desktop/MuZice/tools"))
}

val packageDesktop by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Builds a Windows MuZice.exe app image with jpackage."
    dependsOn(stageDesktopInput)
    finalizedBy(stageDesktopTools)
    outputs.upToDateWhen { false }
    // jpackage refuses to write into an existing directory.
    doFirst { layout.buildDirectory.dir("desktop").get().asFile.deleteRecursively() }
    val javaHome = System.getenv("JAVA_HOME")?.takeIf { it.isNotBlank() } ?: System.getProperty("java.home")
    val jpackage = file("$javaHome/bin/jpackage.exe").takeIf { it.exists() }?.absolutePath ?: "jpackage"
    val input = layout.buildDirectory.dir("desktop-input").get().asFile
    val dest = layout.buildDirectory.dir("desktop").get().asFile
    inputs.dir(input)
    outputs.dir(dest)
    commandLine(
        jpackage,
        "--type", "app-image",
        "--name", "MuZice",
        "--app-version", "1.1.0",
        "--vendor", "Muzice",
        "--description", "Search, stream and download music",
        "--icon", layout.projectDirectory.file("packaging/muzice.ico").asFile.absolutePath,
        "--input", input.absolutePath,
        "--main-jar", "web.jar",
        "--main-class", desktopMainClass,
        "--dest", dest.absolutePath,
        // $ROOTDIR is expanded by the launcher at run time, so the app keeps finding
        // its bundled tools after the folder is moved to another machine.
        "--java-options", "-Dfile.encoding=UTF-8 -Dmuzice.home=\$ROOTDIR -Xmx512m"
    )
}

tasks.register<Zip>("zipDesktop") {
    group = "distribution"
    description = "Zips the Windows app image into a single file to share."
    dependsOn(packageDesktop, stageDesktopTools)
    from(layout.buildDirectory.dir("desktop"))
    archiveFileName.set("MuZice-windows-1.1.0.zip")
    destinationDirectory.set(layout.buildDirectory.dir("dist"))
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
