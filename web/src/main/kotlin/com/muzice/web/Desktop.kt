package com.muzice.web

import io.ktor.server.engine.embeddedServer
import java.awt.Desktop
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentHashMap

private const val DESKTOP_PROPERTY = "muzice.desktop"

/**
 * The UI keeps history, playlists and settings in the window's localStorage, which
 * is scoped to the origin — so the port must stay the same between launches. A
 * random port per launch (the old behaviour) wiped all of it every time.
 */
private const val DEFAULT_PORT = 47390

val desktopMode: Boolean
    get() = System.getProperty(DESKTOP_PROPERTY) == "1" || System.getenv("MUZICE_DESKTOP") == "1"

private val dataDir = File(System.getProperty("user.home"), ".muzice").apply { mkdirs() }

/**
 * Decides when the app should quit. Every open page pings with its own id and sends
 * a beacon when it closes. A beacon alone doesn't quit — a reload sends one too —
 * the app exits only once no page has been alive for a short grace period, so a
 * reload or a second window keeps it running. Hidden windows get their timers
 * throttled to about one per minute, hence the generous ping timeout.
 */
object DesktopShell {
    private const val CLOSE_GRACE_MS = 8_000L
    private const val PING_TIMEOUT_MS = 4 * 60_000L

    private val pages = ConcurrentHashMap<String, Long>()
    private val seenPage = AtomicBoolean(false)
    private val exiting = AtomicBoolean(false)

    fun ping(id: String) {
        pages[id.take(64)] = System.currentTimeMillis()
        seenPage.set(true)
    }

    fun windowClosed(id: String) {
        pages.remove(id.take(64))
    }

    fun startWatchdog() {
        Thread {
            var emptySince = 0L
            var lastTick = System.currentTimeMillis()
            while (true) {
                Thread.sleep(1_000)
                val now = System.currentTimeMillis()
                // After the PC wakes from sleep every ping looks stale; give pages a
                // fresh window to check in rather than quitting under the user.
                if (now - lastTick > 15_000) pages.replaceAll { _, _ -> now }
                lastTick = now
                pages.entries.removeIf { now - it.value > PING_TIMEOUT_MS }
                if (!seenPage.get() || pages.isNotEmpty()) {
                    emptySince = 0
                } else if (emptySince == 0L) {
                    emptySince = now
                } else if (now - emptySince > CLOSE_GRACE_MS) {
                    exit()
                }
            }
        }.apply { isDaemon = true; name = "muzice-watchdog"; start() }
    }

    private fun exit() {
        if (!exiting.compareAndSet(false, true)) return
        println("All windows closed — shutting down.")
        Thread {
            Thread.sleep(1_500)
            Runtime.getRuntime().halt(0)
        }.apply { isDaemon = true; start() }
        System.exit(0)
    }
}

fun main() {
    System.setProperty(DESKTOP_PROPERTY, "1")
    // The packaged app has no console, so keep a log the user can send along.
    System.setProperty("org.slf4j.simpleLogger.logFile", File(dataDir, "muzice.log").absolutePath)
    System.setProperty("org.slf4j.simpleLogger.showDateTime", "true")
    File(dataDir, "muzice.log").takeIf { it.length() > 5_000_000 }?.delete()

    val open = System.getenv("MUZICE_DESKTOP_OPEN") != "0"
    val wanted = System.getenv("MUZICE_PORT")?.toIntOrNull() ?: DEFAULT_PORT

    // Single instance: a second launch just brings up a window on the running one.
    if (isMuzice(wanted)) {
        if (open) openWindow(wanted)
        return
    }
    val port = if (portFree(wanted)) wanted else ServerSocket(0).use { it.localPort }

    val server = embeddedServer(MuziceNetty, port = port, host = "127.0.0.1") { module() }
    server.start(wait = false)
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { server.stop(200, 600) } })

    if (!waitForServer(port, 60_000)) {
        System.err.println("Muzice could not start on port $port.")
        Runtime.getRuntime().halt(1)
    }

    println("Muzice ${APP_VERSION} is running at http://127.0.0.1:$port")
    println("FFmpeg:  " + (ffmpegPath ?: "not found (MP3/WAV disabled)"))
    println("yt-dlp:  " + (YtDlp.version() ?: "not found (using the built-in extractor)"))
    if (open) {
        openWindow(port)
        DesktopShell.startWatchdog()
    }

    CountDownLatch(1).await()
}

private fun portFree(port: Int): Boolean = try {
    ServerSocket().use { it.bind(InetSocketAddress("127.0.0.1", port)); true }
} catch (e: Exception) {
    false
}

private fun isMuzice(port: Int): Boolean = try {
    val c = URL("http://127.0.0.1:$port/api/config").openConnection() as HttpURLConnection
    c.connectTimeout = 600
    c.readTimeout = 1500
    val ok = c.responseCode == 200 && c.inputStream.bufferedReader().readText().contains("\"Muzice\"")
    c.disconnect()
    ok
} catch (e: Exception) {
    false
}

private fun waitForServer(port: Int, timeoutMs: Long): Boolean {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        if (isMuzice(port)) return true
        Thread.sleep(150)
    }
    return false
}

private fun browserExe(): String? {
    val local = System.getenv("LOCALAPPDATA")
    val programFiles = System.getenv("ProgramFiles")
    val programFilesX86 = System.getenv("ProgramFiles(x86)")
    val candidates = listOfNotNull(
        programFilesX86?.let { "$it\\Microsoft\\Edge\\Application\\msedge.exe" },
        programFiles?.let { "$it\\Microsoft\\Edge\\Application\\msedge.exe" },
        local?.let { "$it\\Microsoft\\Edge\\Application\\msedge.exe" },
        programFiles?.let { "$it\\Google\\Chrome\\Application\\chrome.exe" },
        programFilesX86?.let { "$it\\Google\\Chrome\\Application\\chrome.exe" },
        local?.let { "$it\\Google\\Chrome\\Application\\chrome.exe" },
        programFiles?.let { "$it\\BraveSoftware\\Brave-Browser\\Application\\brave.exe" },
        local?.let { "$it\\BraveSoftware\\Brave-Browser\\Application\\brave.exe" }
    )
    return candidates.firstOrNull { File(it).exists() }
}

/** Opens the UI as a chromeless app window with its own profile. */
private fun openWindow(port: Int) {
    val url = "http://127.0.0.1:$port"
    val exe = browserExe()
    if (exe != null) {
        val started = runCatching {
            ProcessBuilder(
                exe,
                "--app=$url",
                "--user-data-dir=${File(dataDir, "ui").absolutePath}",
                "--window-size=1280,860",
                "--no-first-run",
                "--no-default-browser-check",
                "--disable-features=Translate",
                "--autoplay-policy=no-user-gesture-required"
            ).start()
        }.isSuccess
        if (started) return
    }
    runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI(url)) }
}
