package io.github.l0gic0l.artifacts.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

class ApkIdTest {
    /** The manifest of the released Chances 1.0.0, as built. */
    private val manifest = javaClass.getResourceAsStream("/chances-manifest.bin")!!.readBytes()
    private val chances = ApkId("com.l0gic0l.chances", 1)

    private fun zip(files: Int, withManifest: Boolean = true) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("classes.dex"))
            zip.write(Random(1).nextBytes(500_000))
            if (withManifest) {
                zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zip.write(manifest)
            }
            repeat(files) { zip.putNextEntry(ZipEntry("res/a-rather-long-name-for-a-file-$it.xml")) }
        }
    }.toByteArray()

    private var fetched = 0L

    private fun read(apk: ByteArray) = runBlocking {
        readApkId(apk.size.toLong()) { from, until -> fetched += until - from; apk.copyOfRange(from.toInt(), until.toInt()) }
    }

    private fun sized(bytes: ByteArray) = int(bytes.size) + bytes
    private fun int(n: Int) = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(n).array()
    private fun long(n: Int) = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(n.toLong()).array()

    /** [zip] with a signing block that holds [certificate], laid out as Android describes it. */
    private fun signed(zip: ByteArray, certificate: ByteArray): ByteArray {
        val end = zip.size - 22
        val start = ByteBuffer.wrap(zip).order(ByteOrder.LITTLE_ENDIAN).getInt(end + 16)
        val data = sized(sized(ByteArray(40))) + sized(sized(certificate)) + sized(ByteArray(0))
        val value = int(0x7109871a) + sized(sized(sized(data) + sized(ByteArray(256))))
        val padding = int(0x42726577) + ByteArray(100)
        val pairs = long(value.size) + value + long(padding.size) + padding
        val size = long(pairs.size + 24)
        val block = size + pairs + size + "APK Sig Block 42".toByteArray()
        return zip.copyOfRange(0, start) + block + zip.copyOfRange(start, end + 16) + int(start + block.size) + zip.copyOfRange(end + 20, zip.size)
    }

    @Test
    fun readsTheCertificate() {
        val certificate = "certificate".toByteArray()
        val sha256 = MessageDigest.getInstance("SHA-256").digest(certificate).joinToString("") { "%02x".format(it) }
        assertEquals(chances.copy(certificate = sha256), read(signed(zip(3), certificate)))
    }

    @Test fun readsTheManifest() = assertEquals(chances, parseManifest(manifest))

    @Test
    fun fetchesOnlyTheEndAndTheManifest() {
        assertEquals(chances, read(zip(3)))
        assertTrue("$fetched", fetched < 80_000)
    }

    /** The directory of 2000 files does not fit in the first piece that is fetched. */
    @Test fun findsTheManifestInALongDirectory() = assertEquals(chances, read(zip(2000)))

    @Test
    fun refusesOtherFiles() {
        assertThrows(IOException::class.java) { read(ByteArray(1000)) }
        assertThrows(IOException::class.java) { read(zip(1, withManifest = false)) }
    }
}
