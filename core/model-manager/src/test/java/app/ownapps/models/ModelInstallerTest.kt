package app.ownapps.models

import app.ownapps.models.ModelInstaller.Companion.toHex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlin.random.Random

class ModelInstallerTest {
    private lateinit var server: ServerSocket
    private lateinit var base: File
    private val big = Random(1).nextBytes(3_000_000)
    private val small = "hello tokens\n".toByteArray()
    /** A sherpa-style archive: a top folder with the model, tokens and data we do not want. */
    private val pack: ByteArray by lazy {
        val bos = java.io.ByteArrayOutputStream()
        org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream(bos).use { bz ->
            org.apache.commons.compress.archivers.tar.TarArchiveOutputStream(bz).use { tar ->
                for ((n, b) in listOf("voice/model.onnx" to big, "voice/tokens.txt" to small, "voice/espeak-ng-data/en_dict" to small)) {
                    val e = org.apache.commons.compress.archivers.tar.TarArchiveEntry(n).apply { size = b.size.toLong() }
                    tar.putArchiveEntry(e); tar.write(b); tar.closeArchiveEntry()
                }
            }
        }
        bos.toByteArray()
    }
    private var honourRange = true
    private var rangeRequests = 0

    private val port get() = server.localPort
    private fun url(path: String) = "http://127.0.0.1:$port/$path"
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).toHex()

    @Before
    fun setUp() {
        base = Files.createTempDirectory("models").toFile()
        server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val s = try { server.accept() } catch (_: Exception) { break }
                thread(isDaemon = true) { s.use { serve(it) } }
            }
        }
    }

    /** Minimal HTTP/1.1: one request per connection, Range, a relative redirect like Hugging Face -> CDN. */
    private fun serve(s: Socket) {
        val input = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val path = input.readLine()?.split(" ")?.getOrNull(1) ?: return
        var range: String? = null
        while (true) {
            val h = input.readLine() ?: break
            if (h.isEmpty()) break
            if (h.startsWith("Range:", ignoreCase = true)) range = h.substringAfter(':').trim()
        }
        val out = s.getOutputStream()
        fun head(status: String, len: Int, extra: String = "") =
            out.write("HTTP/1.1 $status\r\nContent-Length: $len\r\nConnection: close\r\n$extra\r\n".toByteArray())
        val name = path.substringAfterLast('/')
        if (path.startsWith("/redirect/")) { head("302 Found", 0, "Location: /files/$name\r\n"); return }
        val body = when (name) { "big.bin" -> big; "tokens.txt" -> small; "pack.tar.bz2" -> pack; else -> { head("404 Not Found", 0); return } }
        try {
            if (range != null && honourRange) {
                rangeRequests++
                val from = range.removePrefix("bytes=").removeSuffix("-").toInt()
                if (from >= body.size) { head("416 Range Not Satisfiable", 0); return }
                head("206 Partial Content", body.size - from, "Content-Range: bytes $from-${body.size - 1}/${body.size}\r\n")
                out.write(body, from, body.size - from)
            } else {
                head("200 OK", body.size)
                out.write(body)
            }
            out.flush()
        } catch (_: Exception) {
            // client stopped reading (cancel test)
        }
    }

    @After
    fun tearDown() {
        server.close()
        base.deleteRecursively()
    }

    private fun entry(bigSha: String? = sha(big), size: Long = big.size.toLong()) = ModelEntry(
        id = "m1", version = "2", kind = "tts", label = "M",
        files = listOf(
            ModelFile("big.bin", url("redirect/big.bin"), size, bigSha),
            ModelFile("tokens.txt", url("files/tokens.txt"), small.size.toLong(), sha(small)),
            ModelFile("extra.txt", url("files/tokens.txt"), 0, null, optional = true),
        ),
    )

    @Test
    fun installsVerifiesAndWritesManifest() = runBlocking {
        val inst = ModelInstaller(base)
        val e = entry()
        assertFalse(inst.isInstalled(e))
        var last: ModelInstaller.Progress? = null
        inst.install(e) { last = it }
        assertTrue(inst.isInstalled(e))
        assertTrue(inst.isComplete(e))
        assertArrayEquals(big, File(inst.dir(e), "big.bin").readBytes())
        assertEquals("2", inst.installedVersion(e))
        assertEquals(1f, last!!.fraction, 0.0001f)
        assertEquals(0L, inst.partialBytes(e))
        assertFalse(inst.updateAvailable(e))
        assertTrue(inst.updateAvailable(e.copy(version = "3")))
    }

    @Test
    fun resumesPartialDownloadWithRange() = runBlocking {
        val inst = ModelInstaller(base)
        val e = entry()
        inst.dir(e).mkdirs()
        File(inst.dir(e), "big.bin.part").writeBytes(big.copyOf(1_234_567))
        assertEquals(1_234_567L, inst.partialBytes(e))
        inst.install(e)
        assertEquals(1, rangeRequests)
        assertArrayEquals(big, File(inst.dir(e), "big.bin").readBytes())
    }

    @Test
    fun restartsWhenServerIgnoresRange() = runBlocking {
        honourRange = false
        val inst = ModelInstaller(base)
        val e = entry()
        inst.dir(e).mkdirs()
        // garbage in the part: the hash must restart along with the file
        File(inst.dir(e), "big.bin.part").writeBytes(ByteArray(1000) { 7 })
        inst.install(e)
        assertArrayEquals(big, File(inst.dir(e), "big.bin").readBytes())
    }

    @Test
    fun badChecksumDeletesPartAndFails() = runBlocking {
        val inst = ModelInstaller(base)
        val e = entry(bigSha = "0".repeat(64))
        try {
            inst.install(e); fail("expected ChecksumException")
        } catch (x: ChecksumException) {
            assertEquals("big.bin", x.file)
        }
        assertFalse(File(inst.dir(e), "big.bin").exists())
        assertFalse(File(inst.dir(e), "big.bin.part").exists())
        assertFalse(inst.isInstalled(e))
    }

    @Test
    fun legacyInstallWithoutManifestCountsAndOptionalFilesAreAdded() = runBlocking {
        val inst = ModelInstaller(base)
        val e = entry()
        inst.dir(e).mkdirs()
        File(inst.dir(e), "big.bin").writeBytes(big)
        File(inst.dir(e), "tokens.txt").writeBytes(small)
        assertTrue(inst.isInstalled(e))
        assertFalse(inst.isComplete(e))
        assertNull(inst.installedVersion(e))
        assertFalse(inst.updateAvailable(e))
        inst.install(e, e.files.filter { it.optional })
        assertTrue(inst.isComplete(e))
        assertEquals("2", inst.installedVersion(e))
    }

    @Test
    fun wrongSizeFileIsDownloadedAgain() = runBlocking {
        val inst = ModelInstaller(base)
        val e = entry()
        inst.dir(e).mkdirs()
        File(inst.dir(e), "big.bin").writeBytes(ByteArray(10))
        File(inst.dir(e), "tokens.txt").writeBytes(small)
        assertFalse(inst.isInstalled(e))
        inst.install(e)
        assertArrayEquals(big, File(inst.dir(e), "big.bin").readBytes())
    }

    @Test
    fun notEnoughSpaceFailsBeforeDownloading() = runBlocking {
        val inst = ModelInstaller(base)
        val e = entry(size = Long.MAX_VALUE / 4)
        try {
            inst.install(e); fail("expected NotEnoughSpaceException")
        } catch (_: NotEnoughSpaceException) {
        }
        assertEquals(0L, inst.partialBytes(e))
    }

    @Test
    fun cancelKeepsPart() {
        val inst = ModelInstaller(base)
        val e = entry()
        runBlocking {
            try {
                inst.install(e) { p ->
                    if (p.doneBytes > 1_000_000) throw CancellationException("stop")
                }
                fail("expected cancellation")
            } catch (_: CancellationException) {
            }
        }
        assertTrue(inst.partialBytes(e) > 1_000_000)
        assertFalse(inst.isInstalled(e))
        runBlocking { inst.install(e) }
        assertArrayEquals(big, File(inst.dir(e), "big.bin").readBytes())
    }

    @Test
    fun deleteRemovesEverything() = runBlocking {
        val inst = ModelInstaller(base)
        val e = entry()
        inst.install(e)
        inst.delete(e)
        assertFalse(inst.dir(e).exists())
    }

    @Test
    fun archiveIsCheckedExtractedAndDeleted() = runBlocking {
        val inst = ModelInstaller(base)
        val e = ModelEntry(
            id = "kit", version = "1", kind = "tts", label = "K",
            files = listOf(ModelFile("pack.tar.bz2", url("files/pack.tar.bz2"), pack.size.toLong(), sha(pack),
                extract = mapOf("voice/model.onnx" to "model.onnx", "./voice/tokens.txt" to "tokens.txt"))),
        )
        assertFalse(inst.isInstalled(e))
        val phases = ArrayList<ModelInstaller.Phase>()
        inst.install(e) { phases += it.phase }
        assertTrue(inst.isInstalled(e))
        // the unpacking is reported (not a silent wait at the end of the download)
        assertTrue(ModelInstaller.Phase.UNPACKING in phases)
        assertEquals(ModelInstaller.Phase.DOWNLOADING, phases.last())
        val d = inst.dir(e)
        assertArrayEquals(big, File(d, "model.onnx").readBytes())
        assertArrayEquals(small, File(d, "tokens.txt").readBytes())
        assertFalse(File(d, "pack.tar.bz2").exists())
        assertFalse(File(d, "en_dict").exists())
        assertEquals("1", inst.installedVersion(e))
    }

    @Test
    fun downloadedArchiveIsUnpackedWithoutDownloadingAgain() = runBlocking {
        val inst = ModelInstaller(base)
        val e = ModelEntry(
            id = "kit", version = "1", kind = "tts", label = "K",
            // a URL that does not exist: the test fails if the installer tries to download
            files = listOf(ModelFile("pack.tar.bz2", url("files/missing.tar.bz2"), pack.size.toLong(), sha(pack),
                extract = mapOf("voice/model.onnx" to "model.onnx"))),
        )
        // the app was closed while unpacking: the checked archive is there, the outputs are not
        inst.dir(e).mkdirs()
        File(inst.dir(e), "pack.tar.bz2").writeBytes(pack)
        inst.install(e)
        assertTrue(inst.isInstalled(e))
        assertArrayEquals(big, File(inst.dir(e), "model.onnx").readBytes())
        assertFalse(File(inst.dir(e), "pack.tar.bz2").exists())
    }

    @Test
    fun archiveWithoutTheMemberFails() = runBlocking {
        val inst = ModelInstaller(base)
        val e = ModelEntry(
            id = "kit", version = "1", kind = "tts", label = "K",
            files = listOf(ModelFile("pack.tar.bz2", url("files/pack.tar.bz2"), pack.size.toLong(), sha(pack),
                extract = mapOf("voice/voices.bin" to "voices.bin"))),
        )
        val err = runCatching { inst.install(e) }.exceptionOrNull()
        assertTrue(err is java.io.IOException && "voices.bin" in err.message!!)
        assertFalse(inst.isInstalled(e))
    }
}