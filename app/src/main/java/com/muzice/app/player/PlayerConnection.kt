package com.muzice.app.player

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.muzice.app.data.extractor.YT
import com.muzice.app.data.model.Track
import com.muzice.app.data.store.Stores
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The UI's handle on playback. A MediaController may only be used on the thread it
 * was built on (main), so every call here runs on main; calls made before the
 * controller connects are queued and replayed.
 */
object PlayerConnection {

    data class QueueEntry(val index: Int, val track: Track)

    private val _current = MutableStateFlow<Track?>(null)
    private val _isPlaying = MutableStateFlow(false)
    private val _buffering = MutableStateFlow(false)
    private val _queue = MutableStateFlow<List<QueueEntry>>(emptyList())
    private val _currentIndex = MutableStateFlow(-1)
    private val _shuffle = MutableStateFlow(false)
    private val _repeat = MutableStateFlow(Player.REPEAT_MODE_OFF)
    private val _hasNext = MutableStateFlow(false)

    val current: StateFlow<Track?> = _current
    val isPlaying: StateFlow<Boolean> = _isPlaying
    val buffering: StateFlow<Boolean> = _buffering
    /** The queue in play order (shuffle order when shuffling). */
    val queue: StateFlow<List<QueueEntry>> = _queue
    val currentIndex: StateFlow<Int> = _currentIndex
    val shuffle: StateFlow<Boolean> = _shuffle
    val repeat: StateFlow<Int> = _repeat
    val hasNext: StateFlow<Boolean> = _hasNext

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()

    fun connect(context: Context) {
        if (future != null) return
        val app = context.applicationContext
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val f = MediaController.Builder(app, token).buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull() ?: run { future = null; return@addListener }
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = sync(player)
            })
            sync(c)
            pending.toList().forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(app))
    }

    private fun withController(block: (MediaController) -> Unit) {
        controller?.let(block) ?: pending.add(block)
    }

    private fun sync(p: Player) {
        _current.value = MediaItems.trackOf(p.currentMediaItem)
        _isPlaying.value = p.isPlaying
        _buffering.value = p.playbackState == Player.STATE_BUFFERING && p.playWhenReady
        _shuffle.value = p.shuffleModeEnabled
        _repeat.value = p.repeatMode
        _currentIndex.value = p.currentMediaItemIndex
        _hasNext.value = p.hasNextMediaItem()
        val tl = p.currentTimeline
        val order = mutableListOf<QueueEntry>()
        if (!tl.isEmpty) {
            var i = tl.getFirstWindowIndex(p.shuffleModeEnabled)
            while (i != C.INDEX_UNSET && order.size < tl.windowCount) {
                MediaItems.trackOf(p.getMediaItemAt(i))?.let { order += QueueEntry(i, it) }
                i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, p.shuffleModeEnabled)
            }
        }
        _queue.value = order
    }

    /** Plays downloaded copies from disk when they exist, so they work offline. */
    private fun itemFor(t: Track) = MediaItems.of(t, Stores.downloads.localUriFor(t.videoId))

    fun playList(tracks: List<Track>, startIndex: Int) {
        val list = tracks.filter { it.url.isNotBlank() || Stores.downloads.localUriFor(it.videoId) != null }
        if (list.isEmpty()) return
        val start = list.indexOf(tracks.getOrNull(startIndex)).coerceAtLeast(0)
        // Warm the next track in the queue while the current one starts playing.
        list.getOrNull(start + 1)
            ?.takeIf { it.url.isNotBlank() && Stores.downloads.localUriFor(it.videoId) == null }
            ?.let { YT.prefetch(listOf(it.url)) }
        withController { c ->
            c.shuffleModeEnabled = false
            c.setMediaItems(list.map(::itemFor), start, 0L)
            c.prepare()
            c.play()
        }
    }

    fun shufflePlay(tracks: List<Track>) = playList(tracks.shuffled(), 0)

    fun addToQueue(t: Track) = withController { c ->
        if (c.mediaItemCount == 0) playList(listOf(t), 0) else c.addMediaItem(itemFor(t))
    }

    fun playNext(t: Track) = withController { c ->
        if (c.mediaItemCount == 0) playList(listOf(t), 0) else c.addMediaItem(c.currentMediaItemIndex + 1, itemFor(t))
    }

    fun toggle() = withController { c ->
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            c.play()
        }
    }

    fun next() = withController { it.seekToNext() }
    fun previous() = withController { it.seekToPrevious() }
    fun seekTo(ms: Long) = withController { it.seekTo(ms) }
    fun skipTo(index: Int) = withController { it.seekToDefaultPosition(index); it.play() }
    fun remove(index: Int) = withController { it.removeMediaItem(index) }
    fun setShuffle(on: Boolean) = withController { it.shuffleModeEnabled = on }
    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun clearUpcoming() = withController { c ->
        val idx = c.currentMediaItemIndex
        if (idx + 1 < c.mediaItemCount) c.removeMediaItems(idx + 1, c.mediaItemCount)
    }

    fun positionMs(): Long = controller?.currentPosition?.coerceAtLeast(0) ?: 0
    fun durationMs(): Long = controller?.duration?.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
}
