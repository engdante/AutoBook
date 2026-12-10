package com.audiobook.reader.export

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.OutputStream

/**
 * Writes an .m4b audiobook: one AAC track made of the chapters' frames (see [AacEncoder]) plus
 *  - chapter marks twice, as Nero `chpl` (VLC, most Android players) and as a QuickTime text
 *    chapter track (Apple Books, iOS, ffmpeg), the same pair ffmpeg writes;
 *  - iTunes tags (title, author, genre, media kind "Audiobook") and the cover.
 * Layout: ftyp, mdat, moov, so it can be streamed straight into MediaStore in one pass.
 */
object M4bWriter {
    class Part(val title: String, val data: File, val sizes: IntArray)

    class Meta(val title: String, val author: String, val cover: ByteArray?, val coverIsPng: Boolean = false)

    private const val MOVIE_SCALE = 1000
    private const val FRAMES_PER_CHUNK = 64

    /** Start of each chapter in milliseconds, plus the total length as the last element. */
    fun chapterTimesMs(parts: List<Part>, sampleRate: Int): LongArray {
        val out = LongArray(parts.size + 1)
        var samples = 0L
        parts.forEachIndexed { i, p ->
            out[i] = samples * 1000 / sampleRate
            samples += p.sizes.size.toLong() * AacEncoder.FRAME_SAMPLES
        }
        out[parts.size] = samples * 1000 / sampleRate
        return out
    }

    fun write(out: OutputStream, parts: List<Part>, sampleRate: Int, kbps: Int, meta: Meta) {
        require(parts.isNotEmpty()) { "Nothing to write" }
        val sizes = IntArray(parts.sumOf { it.sizes.size }).also { all ->
            var k = 0
            parts.forEach { p -> p.sizes.copyInto(all, k); k += p.sizes.size }
        }
        val dataBytes = sizes.fold(0L) { a, s -> a + s }
        val totalSamples = sizes.size.toLong() * AacEncoder.FRAME_SAMPLES
        val times = chapterTimesMs(parts, sampleRate)
        val durationMs = times.last()

        val ftyp = atoms { box("ftyp") { str("M4B "); u32(0); str("M4B "); str("M4A "); str("mp42"); str("isom") } }
        val audioStart = ftyp.size + 16L // after the 64-bit mdat header

        // Chapter text samples go after the audio in mdat.
        val chapterSamples = parts.map { textSample(it.title) }
        val textStart = audioStart + dataBytes

        val moov = atoms {
            box("moov") {
                full("mvhd", 0, 0) {
                    u32(0); u32(0); u32(MOVIE_SCALE); u32(durationMs)
                    u32(0x00010000); u16(0x0100); u16(0); u32(0); u32(0)
                    matrix()
                    repeat(6) { u32(0) }
                    u32(3) // next track id
                }
                audioTrak(sizes, totalSamples, durationMs, sampleRate, kbps, audioStart)
                textTrak(chapterSamples, times, textStart)
                box("udta") {
                    chpl(parts.map { it.title }, times)
                    full("meta", 0, 0) {
                        full("hdlr", 0, 0) { u32(0); str("mdir"); str("appl"); u32(0); u32(0); u8(0) }
                        box("ilst") {
                            text("©nam", meta.title)
                            text("©alb", meta.title)
                            text("©ART", meta.author)
                            text("aART", meta.author)
                            text("©gen", "Audiobook")
                            text("©too", "Auto Book")
                            box("stik") { box("data") { u32(21); u32(0); u8(2) } } // media kind: Audiobook
                            meta.cover?.let { c -> box("covr") { box("data") { u32(if (meta.coverIsPng) 14 else 13); u32(0); bytes(c) } } }
                        }
                    }
                }
            }
        }

        out.write(ftyp)
        val mdatSize = 16 + dataBytes + chapterSamples.sumOf { it.size }
        DataOutputStream(out).apply { writeInt(1); write(fourcc("mdat")); writeLong(mdatSize); flush() }
        val buf = ByteArray(1 shl 16)
        for (p in parts) {
            p.data.inputStream().use { s ->
                while (true) {
                    val n = s.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
        }
        chapterSamples.forEach { out.write(it) }
        out.write(moov)
        out.flush()
    }

    private fun Atoms.audioTrak(sizes: IntArray, totalSamples: Long, durationMs: Long, sr: Int, kbps: Int, dataStart: Long) = box("trak") {
        full("tkhd", 0, 3) { // enabled, in movie
            u32(0); u32(0); u32(1); u32(0); u32(durationMs)
            u32(0); u32(0); u16(0); u16(0); u16(0x0100); u16(0)
            matrix(); u32(0); u32(0)
        }
        box("tref") { box("chap") { u32(2) } }
        box("mdia") {
            mdhd(sr, totalSamples)
            full("hdlr", 0, 0) { u32(0); str("soun"); u32(0); u32(0); u32(0); bytes("SoundHandler".toByteArray()); u8(0) }
            box("minf") {
                full("smhd", 0, 0) { u16(0); u16(0) }
                dinf()
                box("stbl") {
                    full("stsd", 0, 0) {
                        u32(1)
                        box("mp4a") {
                            repeat(6) { u8(0) }; u16(1)      // reserved, data reference index
                            u32(0); u32(0)                   // version, revision, vendor
                            u16(1); u16(16); u16(0); u16(0)  // channels, sample size, compression id, packet size
                            u32(sr.toLong() shl 16)
                            esds(AacEncoder.audioSpecificConfig(sr), kbps)
                        }
                    }
                    full("stts", 0, 0) { u32(1); u32(sizes.size); u32(AacEncoder.FRAME_SAMPLES) }
                    val chunks = (sizes.size + FRAMES_PER_CHUNK - 1) / FRAMES_PER_CHUNK
                    val last = sizes.size - (chunks - 1) * FRAMES_PER_CHUNK
                    full("stsc", 0, 0) {
                        if (last == FRAMES_PER_CHUNK || chunks == 1) {
                            u32(1); u32(1); u32(if (chunks == 1) last else FRAMES_PER_CHUNK); u32(1)
                        } else {
                            u32(2); u32(1); u32(FRAMES_PER_CHUNK); u32(1); u32(chunks); u32(last); u32(1)
                        }
                    }
                    full("stsz", 0, 0) { u32(0); u32(sizes.size); sizes.forEach { u32(it) } }
                    full("co64", 0, 0) {
                        u32(chunks)
                        var off = dataStart
                        for (i in sizes.indices) {
                            if (i % FRAMES_PER_CHUNK == 0) u64(off)
                            off += sizes[i]
                        }
                    }
                }
            }
        }
    }

    /** QuickTime chapter track: one text sample per chapter, disabled so players don't show it as subtitles. */
    private fun Atoms.textTrak(samples: List<ByteArray>, times: LongArray, dataStart: Long) = box("trak") {
        val durationMs = times.last()
        full("tkhd", 0, 2) { // in movie, not enabled
            u32(0); u32(0); u32(2); u32(0); u32(durationMs)
            u32(0); u32(0); u16(0); u16(0); u16(0); u16(0)
            matrix(); u32(0); u32(0)
        }
        box("mdia") {
            mdhd(MOVIE_SCALE, durationMs)
            full("hdlr", 0, 0) { u32(0); str("text"); u32(0); u32(0); u32(0); bytes("TextHandler".toByteArray()); u8(0) }
            box("minf") {
                box("gmhd") {
                    full("gmin", 0, 0) { u16(0x40); u16(0x8000); u16(0x8000); u16(0x8000); u16(0); u16(0) }
                    // Undocumented atom Apple needs for chapters; same bytes as ffmpeg.
                    box("text") { u16(1); repeat(3) { u32(0) }; u32(1); repeat(3) { u32(0) }; u32(0x4000); u16(0) }
                }
                dinf()
                box("stbl") {
                    full("stsd", 0, 0) {
                        u32(1)
                        box("text") {
                            u32(0); u16(0); u16(1)                    // reserved, data reference index
                            u32(1); u16(0); u32(0)                    // display flags, justification, background
                            u32(0); u32(0)                            // default text box
                            u32(0); u16(1); u16(0); u32(0)            // style record
                            box("ftab") { u16(1); u16(1); u8(0) }     // font table
                        }
                    }
                    full("stts", 0, 0) {
                        u32(samples.size)
                        for (i in samples.indices) { u32(1); u32((times[i + 1] - times[i]).coerceAtLeast(1)) }
                    }
                    full("stsc", 0, 0) { u32(1); u32(1); u32(1); u32(1) }
                    full("stsz", 0, 0) { u32(0); u32(samples.size); samples.forEach { u32(it.size) } }
                    full("co64", 0, 0) {
                        u32(samples.size)
                        var off = dataStart
                        samples.forEach { u64(off); off += it.size }
                    }
                }
            }
        }
    }

    private fun textSample(title: String): ByteArray {
        val utf8 = title.toByteArray(Charsets.UTF_8)
        return atoms {
            u16(utf8.size); bytes(utf8)
            u32(12); str("encd"); u32(0x00000100) // text encoding: UTF-8
        }
    }

    /** Nero chapter list (limited to 255 entries and 255-byte titles by its format). */
    private fun Atoms.chpl(titles: List<String>, times: LongArray) = full("chpl", 1, 0) {
        u32(0)
        val n = minOf(titles.size, 255)
        u8(n)
        for (i in 0 until n) {
            u64(times[i] * 10_000) // 100 ns units
            val t = utf8Prefix(titles[i], 255)
            u8(t.size); bytes(t)
        }
    }

    private fun utf8Prefix(s: String, max: Int): ByteArray {
        var str = s
        while (str.toByteArray(Charsets.UTF_8).size > max) str = str.dropLast(1)
        return str.toByteArray(Charsets.UTF_8)
    }

    private fun Atoms.mdhd(timescale: Int, duration: Long) {
        if (duration > 0xFFFFFFFFL) {
            full("mdhd", 1, 0) { u64(0); u64(0); u32(timescale); u64(duration); u16(0x55C4); u16(0) }
        } else {
            full("mdhd", 0, 0) { u32(0); u32(0); u32(timescale); u32(duration); u16(0x55C4); u16(0) } // language "und"
        }
    }

    private fun Atoms.dinf() = box("dinf") { full("dref", 0, 0) { u32(1); full("url ", 0, 1) {} } }

    private fun Atoms.esds(asc: ByteArray, kbps: Int) = full("esds", 0, 0) {
        val dsi = byteArrayOf(0x05, asc.size.toByte()) + asc
        val dcd = atoms {
            u8(0x40); u8(0x15)                       // MPEG-4 audio, audio stream
            u8(0); u16(0)                            // buffer size (24 bits)
            u32(kbps * 1000L); u32(kbps * 1000L)     // max / average bitrate
            bytes(dsi)
        }
        val es = atoms {
            u16(1); u8(0)                            // ES id, flags
            u8(0x04); u8(dcd.size); bytes(dcd)
            u8(0x06); u8(1); u8(0x02)                // SL config: MP4
        }
        u8(0x03); u8(es.size); bytes(es)
    }

    private fun Atoms.matrix() {
        u32(0x00010000); u32(0); u32(0)
        u32(0); u32(0x00010000); u32(0)
        u32(0); u32(0); u32(0x40000000)
    }

    private fun Atoms.text(name: String, value: String) {
        if (value.isBlank()) return
        box(name) { box("data") { u32(1); u32(0); bytes(value.toByteArray(Charsets.UTF_8)) } }
    }

    // ------------------------------------------------------------------ box builder

    private fun fourcc(s: String) = s.toByteArray(Charsets.ISO_8859_1).also { require(it.size == 4) { s } }

    private fun atoms(body: Atoms.() -> Unit): ByteArray = Atoms().apply(body).bytes()

    private class Atoms {
        private val buf = ByteArrayOutputStream()
        private val d = DataOutputStream(buf)
        fun bytes() = buf.toByteArray()
        fun u8(v: Int) = d.writeByte(v)
        fun u16(v: Int) = d.writeShort(v)
        fun u32(v: Int) = d.writeInt(v)
        fun u32(v: Long) = d.writeInt(v.toInt())
        fun u64(v: Long) = d.writeLong(v)
        fun bytes(b: ByteArray) = d.write(b)
        fun str(s: String) = d.write(fourcc(s))

        fun box(type: String, body: Atoms.() -> Unit) {
            val inner = Atoms().apply(body).bytes()
            d.writeInt(8 + inner.size); d.write(fourcc(type)); d.write(inner)
        }

        fun full(type: String, version: Int, flags: Int, body: Atoms.() -> Unit) = box(type) {
            u32((version shl 24) or flags)
            body()
        }
    }
}
