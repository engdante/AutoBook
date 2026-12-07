package com.audiobook.reader.export

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.OutputStream

/** Mono float PCM -> MP3 (CBR) through LAME. Not thread-safe. */
class Mp3Encoder(sampleRate: Int, kbps: Int, quality: Int = 2) : Closeable {
    private var ptr: Long = nativeInit(sampleRate, kbps, quality)

    init {
        require(ptr != 0L) { "Cannot initialise the MP3 encoder ($sampleRate Hz, $kbps kbps)" }
    }

    fun encode(samples: FloatArray, out: OutputStream) {
        var off = 0
        val chunk = 48_000
        while (off < samples.size) {
            val n = minOf(chunk, samples.size - off)
            val part = if (off == 0 && n == samples.size) samples else samples.copyOfRange(off, off + n)
            out.write(nativeEncode(ptr, part, n) ?: throw IllegalStateException("MP3 encoding failed"))
            off += n
        }
    }

    fun finish(out: OutputStream) {
        out.write(nativeFlush(ptr))
    }

    override fun close() {
        if (ptr != 0L) {
            nativeClose(ptr)
            ptr = 0
        }
    }

    companion object {
        init {
            System.loadLibrary("mp3enc")
        }

        @JvmStatic private external fun nativeInit(sampleRate: Int, kbps: Int, quality: Int): Long
        @JvmStatic private external fun nativeEncode(ptr: Long, pcm: FloatArray, n: Int): ByteArray?
        @JvmStatic private external fun nativeFlush(ptr: Long): ByteArray
        @JvmStatic private external fun nativeClose(ptr: Long)
    }
}

/** Writes a small ID3v2.3 tag so players show the book, chapter and track number. */
object Id3 {
    fun tag(title: String, album: String, artist: String, track: Int, totalTracks: Int): ByteArray {
        val frames = ByteArrayOutputStream()
        fun frame(id: String, text: String) {
            if (text.isEmpty()) return
            // Encoding 1 = UTF-16 with BOM (the widest-supported Unicode option in ID3v2.3).
            val body = byteArrayOf(1) + byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)
            frames.write(id.toByteArray(Charsets.ISO_8859_1))
            frames.write(int32(body.size))
            frames.write(byteArrayOf(0, 0))
            frames.write(body)
        }
        frame("TIT2", title)
        frame("TALB", album)
        frame("TPE1", artist)
        frame("TPE2", artist)
        frame("TRCK", "$track/$totalTracks")
        frame("TCON", "Audiobook")
        val body = frames.toByteArray()
        val header = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0) + syncsafe(body.size)
        return header + body
    }

    private fun int32(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    private fun syncsafe(v: Int) = byteArrayOf(
        ((v ushr 21) and 0x7F).toByte(), ((v ushr 14) and 0x7F).toByte(),
        ((v ushr 7) and 0x7F).toByte(), (v and 0x7F).toByte(),
    )
}
