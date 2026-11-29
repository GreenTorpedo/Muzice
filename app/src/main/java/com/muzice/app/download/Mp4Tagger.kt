package com.muzice.app.download

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer

/**
 * YouTube's M4A is a fragmented DASH file that some players mis-time and that has no
 * tags. [remux] rewrites it as a regular MP4; [tag] then adds iTunes-style title,
 * artist and cover atoms so music apps show proper metadata.
 */
object Mp4Tagger {

    fun remux(src: File, dst: File) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(src.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")
            } ?: error("No audio track in download")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val m = MediaMuxer(dst.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = m
            val out = m.addTrack(format)
            m.start()
            val size = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
            val buffer = ByteBuffer.allocate(maxOf(size, 256 * 1024))
            val info = MediaCodec.BufferInfo()
            while (true) {
                val n = extractor.readSampleData(buffer, 0)
                if (n < 0) break
                info.set(0, n, extractor.sampleTime, if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                m.writeSampleData(out, buffer, info)
                extractor.advance()
            }
            m.stop()
        } finally {
            runCatching { muxer?.release() }
            extractor.release()
        }
    }

    /**
     * Adds a moov/udta/meta/ilst box. Growing `moov` is only safe when nothing after
     * it holds sample offsets: either moov is the last box, or it is followed by a
     * `free` box big enough to absorb the growth. Otherwise the file is left alone.
     */
    fun tag(file: File, title: String, artist: String, cover: ByteArray?): Boolean {
        if (cover != null && tryTag(file, buildUdta(title, artist, cover))) return true
        return tryTag(file, buildUdta(title, artist, null))
    }

    private data class Box(val type: String, val pos: Long, val size: Long)

    private fun topLevelBoxes(raf: RandomAccessFile): List<Box>? {
        val boxes = mutableListOf<Box>()
        val len = raf.length()
        var pos = 0L
        val type = ByteArray(4)
        while (pos + 8 <= len) {
            raf.seek(pos)
            var size = raf.readInt().toLong() and 0xFFFFFFFFL
            raf.readFully(type)
            if (size == 1L) size = raf.readLong()
            else if (size == 0L) size = len - pos
            if (size < 8 || pos + size > len) return null
            boxes += Box(String(type, Charsets.ISO_8859_1), pos, size)
            pos += size
        }
        return boxes
    }

    private fun tryTag(file: File, udta: ByteArray): Boolean = RandomAccessFile(file, "rw").use { raf ->
        val boxes = topLevelBoxes(raf) ?: return false
        val i = boxes.indexOfFirst { it.type == "moov" }
        if (i < 0) return false
        val moov = boxes[i]
        raf.seek(moov.pos)
        if ((raf.readInt().toLong() and 0xFFFFFFFFL) != moov.size) return false   // 64-bit header: skip
        val newSize = moov.size + udta.size
        if (newSize > 0xFFFFFFFFL) return false
        val moovEnd = moov.pos + moov.size
        val nextBox = boxes.getOrNull(i + 1)
        when {
            nextBox == null -> {
                raf.seek(moov.pos); raf.writeInt(newSize.toInt())
                raf.seek(moovEnd); raf.write(udta)
            }
            nextBox.type == "free" && nextBox.size >= udta.size + 8 -> {
                raf.seek(moov.pos); raf.writeInt(newSize.toInt())
                raf.seek(moovEnd); raf.write(udta)
                raf.writeInt((nextBox.size - udta.size).toInt())
                raf.write("free".toByteArray(Charsets.ISO_8859_1))
            }
            else -> return false
        }
        true
    }

    private fun box(type: String, vararg parts: ByteArray): ByteArray {
        val payload = parts.fold(ByteArray(0)) { acc, b -> acc + b }
        val out = ByteArrayOutputStream()
        DataOutputStream(out).apply {
            writeInt(8 + payload.size)
            write(type.toByteArray(Charsets.ISO_8859_1))
            write(payload)
        }
        return out.toByteArray()
    }

    private fun int(v: Int) = ByteBuffer.allocate(4).putInt(v).array()

    /** data atom: type 1 = UTF-8 text, 13 = JPEG. */
    private fun data(type: Int, value: ByteArray) = box("data", int(type), int(0), value)

    private fun buildUdta(title: String, artist: String, cover: ByteArray?): ByteArray {
        val items = mutableListOf(
            box("©nam", data(1, title.toByteArray(Charsets.UTF_8))),
            box("©ART", data(1, artist.toByteArray(Charsets.UTF_8))),
            box("©too", data(1, "Muzice".toByteArray(Charsets.UTF_8)))
        )
        if (cover != null) items += box("covr", data(13, cover))
        val hdlr = box(
            "hdlr", int(0), int(0), "mdir".toByteArray(Charsets.ISO_8859_1), "appl".toByteArray(Charsets.ISO_8859_1),
            int(0), int(0), byteArrayOf(0)
        )
        val ilst = box("ilst", *items.toTypedArray())
        return box("udta", box("meta", int(0), hdlr, ilst))
    }
}
