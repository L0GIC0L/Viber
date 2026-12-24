package io.github.l0gic0l.artifacts.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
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
