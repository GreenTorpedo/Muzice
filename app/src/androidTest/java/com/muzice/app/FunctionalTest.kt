package com.muzice.app

import android.Manifest
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToLog
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.muzice.app.data.model.DownloadEntry
import com.muzice.app.data.model.DownloadFormat
import com.muzice.app.data.model.DownloadState
import com.muzice.app.ui.theme.ThemeMode
import com.muzice.app.data.store.Stores
import com.muzice.app.player.PlayerConnection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * End-to-end checks on a real device: drives the UI like a user (search, menus, the
 * download sheet, the player) and then verifies the outcome — files in Music/Muzice
 * with their tags, the download store, the player queue. Needs network access.
 *
 *   gradlew :app:connectedDebugAndroidTest
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class FunctionalTest {

    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(
            if (Build.VERSION.SDK_INT >= 33) GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
            else GrantPermissionRule.grant()
        )
        .around(compose)

    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext

    // ---------- helpers ----------

    private fun log(msg: String) = Log.i(TAG, msg)

    private fun waitForText(text: String, timeoutMs: Long = NET_TIMEOUT, substring: Boolean = false) =
        compose.waitUntil(timeoutMs) { compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForDesc(desc: String, timeoutMs: Long = NET_TIMEOUT) =
        compose.waitUntil(timeoutMs) { compose.onAllNodesWithContentDescription(desc).fetchSemanticsNodes().isNotEmpty() }

    private fun tab(label: String) {
        compose.onAllNodesWithText(label).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun searchField(): SemanticsNodeInteraction = compose.onAllNodes(hasSetTextAction()).onFirst()

    private fun search(query: String) {
        tab("Home")
        val field = searchField()
        field.performTextReplacement(query)
        field.performImeAction()
        // Filter chips appear once a search is submitted; results replace the spinner.
        waitForText("Songs")
        compose.waitUntil(NET_TIMEOUT) { compose.onAllNodesWithContentDescription("More").fetchSemanticsNodes().isNotEmpty() }
    }

    /** Opens the ⋮ menu of the [index]th result row and picks [item]. */
    private fun rowMenu(index: Int, item: String) {
        compose.onAllNodesWithContentDescription("More")[index].performScrollTo().performClick()
        waitForText(item, 5_000)
        compose.onAllNodesWithText(item).onFirst().performClick()
        compose.waitForIdle()
    }

    /** In the open download sheet: choose a format and confirm. */
    private fun confirmSheet(format: DownloadFormat, button: String) {
        waitForText("FORMAT", 10_000)
        compose.onAllNodesWithText(format.label).onLast().performClick()
        compose.onAllNodesWithText(button).fetchSemanticsNodes().also { assertTrue("no '$button' button", it.isNotEmpty()) }
        // The sheet's confirm button is the last node with this label (the row menu is closed).
        val nodes = compose.onAllNodesWithText(button)
        nodes[nodes.fetchSemanticsNodes().size - 1].performClick()
        compose.waitForIdle()
    }

    private fun waitForDownloads(ids: Collection<String>, since: Long, timeoutMs: Long): Map<String, DownloadEntry> {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val e = Stores.downloads.entries.value
            val finished = ids.mapNotNull { id -> e[id]?.takeIf { it.updatedAt >= since && (it.state == DownloadState.DONE || it.state == DownloadState.FAILED) } }
            if (finished.size == ids.size) return finished.associateBy { it.videoId }
            Thread.sleep(1_000)
        }
        val e = Stores.downloads.entries.value
        error("downloads not finished: " + ids.joinToString { "$it=${e[it]?.state}/${e[it]?.progress}%" })
    }

    private fun newDownloadIds(before: Map<String, DownloadEntry>, since: Long, expected: Int): List<String> {
        compose.waitUntil(15_000) {
            Stores.downloads.entries.value.values.count { it.updatedAt >= since && before[it.videoId]?.updatedAt != it.updatedAt } >= expected
        }
        return Stores.downloads.entries.value.values
            .filter { it.updatedAt >= since && before[it.videoId]?.updatedAt != it.updatedAt }
            .map { it.videoId }
    }

    /** Checks the saved file: in Music/Muzice, right type, plausible length, tags. */
    private fun verifyFile(e: DownloadEntry, format: DownloadFormat) {
        assertEquals("${e.title}: ${e.error}", DownloadState.DONE, e.state)
        val uri = Uri.parse(e.fileUri)
        val resolver = ctx.contentResolver
        var relPath = ""; var size = 0L; var mime = ""; var name = ""
        resolver.query(uri, arrayOf(MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.MIME_TYPE, MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)!!.use {
            assertTrue("file row missing for ${e.title}", it.moveToFirst())
            relPath = it.getString(0); size = it.getLong(1); mime = it.getString(2); name = it.getString(3)
        }
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, uri)
            val durSec = (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0) / 1000
            val title = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val artist = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val cover = r.embeddedPicture
            val bitrate = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
            log("FILE ${format.name} '$name' $relPath $mime ${size / 1024} KB ${durSec}s ${bitrate}bps title='$title' artist='$artist' cover=${cover?.size}")
            assertTrue("not in Music/Muzice: $relPath", relPath.trimEnd('/').endsWith("Music/Muzice"))
            assertTrue("bad extension: $name", name.endsWith("." + format.extension))
            assertTrue("tiny file: $size", size > 300_000)
            if (e.durationSec > 0) assertTrue("duration ${durSec}s vs ${e.durationSec}s", kotlin.math.abs(durSec - e.durationSec) <= 3)
            if (format == DownloadFormat.M4A) {
                assertEquals("audio/mp4", mime)
                assertTrue("no title tag", !title.isNullOrBlank())
                assertTrue("no artist tag", !artist.isNullOrBlank())
                assertNotNull("no cover art", cover)
            }
        } finally {
            r.release()
        }
    }

    // ---------- tests ----------

    @Test
    fun t01_homeLoadsRecommendations() {
        waitForText("Recommended")
        waitForDesc("More")
        log("PASS home: recommended list loaded")
    }

    @Test
    fun t02_suggestionsAndSearchFilters() {
        tab("Home")
        val field = searchField()
        field.performTextInput("billie ei")
        // Live suggestions: each row has a "Use" arrow.
        compose.waitUntil(NET_TIMEOUT) { compose.onAllNodesWithContentDescription("Use").fetchSemanticsNodes().isNotEmpty() }
        val n = compose.onAllNodesWithContentDescription("Use").fetchSemanticsNodes().size
        log("PASS suggestions: $n shown")

        search("zara larsson lush life")
        compose.onNodeWithText("Videos").performClick()
        compose.waitUntil(NET_TIMEOUT) { compose.onAllNodesWithContentDescription("More").fetchSemanticsNodes().isNotEmpty() }
        log("PASS filter Videos")
        compose.onNodeWithText("Playlists").performClick()
        compose.waitUntil(NET_TIMEOUT) {
            compose.onAllNodesWithText("No playlists found").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithText("Zara", substring = true, ignoreCase = true).fetchSemanticsNodes().size > 1
        }
        log("PASS filter Playlists")
        compose.onNodeWithText("Songs").performClick()
        compose.waitUntil(NET_TIMEOUT) { compose.onAllNodesWithContentDescription("More").fetchSemanticsNodes().isNotEmpty() }
        log("PASS filter Songs")
    }

    @Test
    fun t03_downloadSingleM4a() = downloadSingle(DownloadFormat.M4A, resultIndex = 0)

    @Test
    fun t04_downloadSingleOpus() = downloadSingle(DownloadFormat.OPUS, resultIndex = 1)

    private fun downloadSingle(format: DownloadFormat, resultIndex: Int) {
        search("zara larsson lush life")
        val before = Stores.downloads.entries.value
        val since = System.currentTimeMillis()
        rowMenu(resultIndex, "Download")
        confirmSheet(format, "Download")
        val ids = newDownloadIds(before, since, 1)
        val done = waitForDownloads(ids, since, 5 * 60_000)
        done.values.forEach { verifyFile(it, format) }
        log("PASS single ${format.name}: ${done.values.joinToString { it.title }}")
    }

    @Test
    fun t05_playlistOpenSaveAndDownloadAll() {
        tab("Library")
        val link = compose.onAllNodes(hasSetTextAction()).onFirst()
        link.performTextReplacement(PLAYLIST)
        compose.onNodeWithText("Open").performClick()
        waitForDesc("Download all")
        compose.waitUntil(NET_TIMEOUT) { compose.onAllNodesWithContentDescription("More").fetchSemanticsNodes().size >= 3 }

        // Save to library, check it's stored, then restore the previous state.
        val wasSaved = compose.onAllNodesWithContentDescription("Remove from library").fetchSemanticsNodes().isNotEmpty()
        val count0 = Stores.saved.items.value.size
        val (on, off) = if (wasSaved) "Remove from library" to "Save to library" else "Save to library" to "Remove from library"
        compose.onNodeWithContentDescription(on).performClick()
        compose.waitUntil(5_000) { Stores.saved.items.value.size == count0 + (if (wasSaved) -1 else 1) }
        log("PASS playlist save toggle: ${Stores.saved.items.value.map { it.name }}")
        compose.onNodeWithContentDescription(off).performClick()
        compose.waitUntil(5_000) { Stores.saved.items.value.size == count0 }

        val before = Stores.downloads.entries.value
        val since = System.currentTimeMillis()
        compose.onNodeWithContentDescription("Download all").performClick()
        waitForText("Download playlist", 10_000)
        val buttonNode = compose.onAllNodes(hasText("Download ", substring = true) and hasText("tracks", substring = true))
        val label = buttonNode.fetchSemanticsNodes().last().config.let { cfg ->
            cfg[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("")
        }
        val count = Regex("\\d+").find(label)!!.value.toInt()
        log("sheet button: '$label'")
        confirmSheet(PLAYLIST_FORMAT, label)
        val ids = newDownloadIds(before, since, count)
        assertEquals(count, ids.size)
        val done = waitForDownloads(ids, since, 15 * 60_000)
        val failed = done.values.filter { it.state != DownloadState.DONE }
        failed.forEach { log("FAILED ${it.title}: ${it.error}") }
        done.values.filter { it.state == DownloadState.DONE }.forEach { verifyFile(it, PLAYLIST_FORMAT) }
        assertTrue("${failed.size}/$count failed", failed.isEmpty())
        log("PASS playlist download: $count tracks")

        // The Library's Downloads tab lists them.
        tab("Library")
        try {
            waitForText("Downloads ·", 10_000, substring = true)
        } catch (e: Throwable) {
            compose.onAllNodes(isRoot()).printToLog(TAG)
            throw e
        }
        log("PASS library downloads tab")
    }

    @Test
    fun t06_playbackQueueAndControls() {
        search("coldplay")
        // Tap the first result row (its merged text holds "Coldplay · 4:39") to play it.
        compose.onAllNodes(hasClickAction() and hasText("Coldplay", substring = true)).onFirst().performClick()
        compose.waitUntil(NET_TIMEOUT) { PlayerConnection.isPlaying.value }
        val playing = PlayerConnection.current.value
        log("PASS play from search: ${playing?.title}")

        rowMenu(2, "Add to queue")
        compose.waitUntil(5_000) { PlayerConnection.queue.value.size >= 2 }
        rowMenu(3, "Play next")
        compose.waitUntil(5_000) { PlayerConnection.queue.value.size >= 3 }
        val queue = PlayerConnection.queue.value
        log("PASS queue: ${queue.size} items")

        // Full player screen: the mini player (drawn after the list) opens it.
        compose.onAllNodesWithText(playing!!.title).onLast().performClick()
        waitForDesc("Close player", 10_000)
        compose.onNodeWithContentDescription("Next").performClick()
        compose.waitUntil(NET_TIMEOUT) { PlayerConnection.current.value?.videoId != playing.videoId && PlayerConnection.isPlaying.value }
        log("PASS next -> ${PlayerConnection.current.value?.title}")
        compose.onNodeWithContentDescription("Previous").performClick()
        compose.waitUntil(NET_TIMEOUT) { PlayerConnection.current.value?.videoId == playing.videoId && PlayerConnection.isPlaying.value }
        log("PASS previous")
        waitForDesc("Pause", 10_000)
        compose.onNodeWithContentDescription("Pause").performClick()
        compose.waitUntil(5_000) { !PlayerConnection.isPlaying.value }
        compose.onNodeWithContentDescription("Play").performClick()
        compose.waitUntil(10_000) { PlayerConnection.isPlaying.value }
        log("PASS pause/play")
        val shuffle0 = PlayerConnection.shuffle.value
        compose.onNodeWithContentDescription("Shuffle").performClick()
        compose.waitUntil(5_000) { PlayerConnection.shuffle.value != shuffle0 }
        compose.onNodeWithContentDescription("Shuffle").performClick()
        compose.waitUntil(5_000) { PlayerConnection.shuffle.value == shuffle0 }
        log("PASS shuffle toggle")
        val repeat0 = PlayerConnection.repeat.value
        val seen = mutableSetOf(repeat0)
        repeat(3) {
            compose.onNodeWithContentDescription("Repeat").performClick()
            compose.waitForIdle(); Thread.sleep(400)
            seen += PlayerConnection.repeat.value
        }
        assertEquals("repeat should cycle through 3 modes", 3, seen.size)
        assertEquals(repeat0, PlayerConnection.repeat.value)
        log("PASS repeat cycle")
        compose.onNodeWithContentDescription("Queue").performClick()
        waitForText("Queue", 5_000)
        log("PASS queue sheet opens")
        compose.onNodeWithContentDescription("Pause").performClick()
    }

    @Test
    fun t07_downloadedTrackPlaysFromFile() {
        val done = Stores.downloads.entries.value.values.firstOrNull { it.state == DownloadState.DONE && it.fileUri.isNotBlank() }
        assertNotNull("no finished download to play", done)
        compose.runOnUiThread { PlayerConnection.playList(listOf(done!!.toTrack()), 0) }
        compose.waitUntil(20_000) { PlayerConnection.isPlaying.value && PlayerConnection.current.value?.videoId == done!!.videoId }
        assertEquals(done!!.fileUri, Stores.downloads.localUriFor(done.videoId))
        log("PASS offline file playback: ${done.title} from ${done.fileUri}")
        compose.runOnUiThread { PlayerConnection.toggle() }
    }

    @Test
    fun t08_settingsThemeAndDefaultFormat(): Unit = runBlocking {
        val theme0 = Stores.settings.themeMode.first()
        val format0 = Stores.settings.downloadFormat.first()
        tab("Settings")
        waitForText("Default format", 5_000)
        try {
            for (m in listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.SYSTEM)) {
                compose.onNodeWithText(m.name.lowercase().replaceFirstChar { it.uppercase() }).performClick()
                compose.waitUntil(5_000) { runBlocking { Stores.settings.themeMode.first() } == m }
            }
            log("PASS theme switch light/dark/system")
            for (f in listOf(DownloadFormat.OPUS, DownloadFormat.M4A)) {
                compose.onAllNodesWithText(f.label).onFirst().performScrollTo().performClick()
                compose.waitUntil(5_000) { runBlocking { Stores.settings.downloadFormat.first() } == f }
            }
            log("PASS default format switch")
        } finally {
            Stores.settings.setTheme(theme0)
            Stores.settings.setDownloadFormat(format0)
        }
    }

    @Test
    fun t09_shareLinkOpensPlaylist() {
        // Same intent the YouTube app's share sheet sends; singleTop delivers it to onNewIntent.
        ctx.startActivity(
            android.content.Intent(android.content.Intent.ACTION_SEND)
                .setClassName(ctx, MainActivity::class.java.name)
                .setType("text/plain")
                .putExtra(android.content.Intent.EXTRA_TEXT, "Listen: $PLAYLIST&si=x")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        waitForDesc("Download all")
        log("PASS share playlist link opens playlist screen")
    }

    @Test
    fun t10_uiUsableAfterDownloadSheet() {
        search("zara larsson lush life")
        rowMenu(0, "Download")
        confirmSheet(DownloadFormat.M4A, "Download")
        Thread.sleep(1_500)
        val roots = compose.onAllNodes(isRoot()).fetchSemanticsNodes().size
        log("roots after sheet closed: $roots")
        tab("Library")
        try {
            waitForText("Downloads ·", 10_000, substring = true)
        } catch (e: Throwable) {
            compose.onAllNodes(isRoot()).printToLog(TAG)
            log("SCREENSHOT NOW")
            Thread.sleep(20_000)
            throw e
        }
        log("PASS UI usable after download sheet")
    }

    companion object {
        private const val TAG = "MuziceTest"
        private const val NET_TIMEOUT = 45_000L
        /** Format for the playlist download test (both are supported; switch to cover the other). */
        private val PLAYLIST_FORMAT = DownloadFormat.OPUS
        private const val PLAYLIST = "https://www.youtube.com/playlist?list=PLlqgnXAGtHnzDYg0tpBBWwINMBE3ht1m8"
    }
}
