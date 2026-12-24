package io.github.l0gic0l.artifacts.data

import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/** Which app an APK holds, its versionCode, and the SHA-256 of the certificate it is signed with, if that can be read. */
data class ApkId(val packageName: String, val versionCode: Long, val certificate: String? = null)

/**
 * Reads the [ApkId] of an APK of [size] bytes from its manifest and signature alone. [read] fetches the bytes from one position up to
 * another, so an APK of 100 MB on a server costs a few hundred KB.
 */
suspend fun readApkId(size: Long, read: suspend (from: Long, until: Long) -> ByteArray): ApkId {
    // A zip ends with a directory of its files, and a record that says where the directory starts.
    val tailStart = (size - TAIL).coerceAtLeast(0)
    val tail = read(tailStart, size).littleEndian()
    val end = (tail.limit() - 22 downTo 0).firstOrNull { tail.getInt(it) == 0x06054b50 } ?: throw IOException("Not an APK")
    val directorySize = tail.uint(end + 12)
    val directoryStart = tail.uint(end + 16)
    if (directoryStart + directorySize > size) throw IOException("Not an APK")
    val directory = if (directoryStart >= tailStart) {
        tail.position((directoryStart - tailStart).toInt())
        tail.slice().littleEndian()
    } else {
        read(directoryStart, directoryStart + directorySize).littleEndian()
    }

    var at = 0
    while (at + 46 <= directorySize && directory.getInt(at) == 0x02014b50) {
        val nameLength = directory.ushort(at + 28)
        val name = String(ByteArray(nameLength) { directory.get(at + 46 + it) })
        if (name == "AndroidManifest.xml") {
            val packed = directory.uint(at + 20)
            val start = directory.uint(at + 42)
            val header = read(start, start + 30).littleEndian()
            val data = start + 30 + header.ushort(26) + header.ushort(28)
            val bytes = read(data, data + packed)
            val stored = directory.ushort(at + 10) == 0
            return parseManifest(if (stored) bytes else InflaterInputStream(ByteArrayInputStream(bytes), Inflater(true)).readBytes())
                .copy(certificate = readCertificate(directoryStart, read))
        }
        at += 46 + nameLength + directory.ushort(at + 30) + directory.ushort(at + 32)
    }
    throw IOException("No manifest in the APK")
}

/** The signature lies just before the zip's directory, in a block that ends with its size and a mark. */
private suspend fun readCertificate(directoryStart: Long, read: suspend (from: Long, until: Long) -> ByteArray): String? {
    if (directoryStart < 32) return null
    val foot = read(directoryStart - 24, directoryStart)
    if (String(foot, 8, 16) != "APK Sig Block 42") return null
    val size = foot.littleEndian().getLong(0)
    if (size !in 24..MAX_SIGNATURE || size > directoryStart) return null
    // Any part that is cut short counts as no certificate.
    return runCatching { parseCertificate(read(directoryStart - size, directoryStart - 24)) }.getOrNull()
}

/** The first signer's certificate from the pairs of a signing block: each has a length, an id and a value. */
private fun parseCertificate(pairs: ByteArray): String? {
    val b = pairs.littleEndian()
    val found = mutableMapOf<Int, ByteBuffer>()
    while (b.remaining() >= 12) {
        val length = b.getLong().toInt()
        val pair = b.part(length)
        found[pair.getInt()] = pair
    }
    // Android prefers the newer scheme. Both begin alike: signers, signer, signed data, then digests and certificates.
    val signers = (found[SCHEME_3] ?: found[SCHEME_2] ?: return null).part()
    val signed = signers.part().part()
    signed.part()
    val certificate = signed.part().part()
    val bytes = ByteArray(certificate.remaining()).also { certificate.get(it) }
    return sha256(bytes)
}

internal fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

/** The next [length] bytes, by default as many as the number before them says. */
private fun ByteBuffer.part(length: Int = getInt()): ByteBuffer {
    val part = slice().littleEndian()
    part.limit(length)
    position(position() + length)
    return part
}

private const val SCHEME_2 = 0x7109871a
private const val SCHEME_3 = 0xf05368c0.toInt()
private const val MAX_SIGNATURE = 1024 * 1024L

private const val TAIL = 64 * 1024L

/** Android's id of the attribute android:versionCode. */
private const val VERSION_CODE = 0x0101021b

/** Reads package and versionCode from Android's binary form of XML: a pool of strings, ids of attributes, then the elements. */
internal fun parseManifest(xml: ByteArray): ApkId {
    val b = xml.littleEndian()
    var strings = 0
    var ids = 0
    var idCount = 0
    var at = b.ushort(2)
    while (at + 8 <= b.limit()) {
        when (b.ushort(at)) {
            0x0001 -> strings = at
            0x0180 -> { ids = at + b.ushort(at + 2); idCount = (b.getInt(at + 4) - b.ushort(at + 2)) / 4 }
            0x0102 -> { // The first element is <manifest>.
                val element = at + b.ushort(at + 2)
                val first = element + b.ushort(element + 8)
                val step = b.ushort(element + 10)
                var name: String? = null
                var code = 0L
                repeat(b.ushort(element + 12)) { i ->
                    val attribute = first + i * step
                    val key = b.getInt(attribute + 4)
                    if (key in 0 until idCount) {
                        if (b.getInt(ids + key * 4) == VERSION_CODE) code = b.uint(attribute + 16)
                    } else if (b.string(strings, key) == "package") {
                        name = b.string(strings, b.getInt(attribute + 8))
                    }
                }
                return ApkId(name ?: throw IOException("No package in the manifest"), code)
            }
        }
        val length = b.getInt(at + 4)
        if (length < 8) break
        at += length
    }
    throw IOException("The manifest cannot be read")
}

private fun ByteBuffer.string(pool: Int, index: Int): String {
    val utf8 = getInt(pool + 16) and 0x100 != 0
    var at = pool + getInt(pool + 20) + getInt(pool + ushort(pool + 2) + index * 4)
    if (utf8) {
        // Two lengths, in characters and in bytes, each of one byte, or two if the first has its top bit set.
        at += if (get(at) < 0) 2 else 1
        var length = get(at++).toInt() and 0xff
        if (length and 0x80 != 0) length = (length and 0x7f shl 8) or (get(at++).toInt() and 0xff)
        return String(ByteArray(length) { get(at + it) })
    }
    val length = ushort(at)
    return String(CharArray(length) { getChar(at + 2 + it * 2) })
}

private fun ByteArray.littleEndian(): ByteBuffer = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
private fun ByteBuffer.littleEndian(): ByteBuffer = order(ByteOrder.LITTLE_ENDIAN)
private fun ByteBuffer.ushort(at: Int) = getShort(at).toInt() and 0xffff
private fun ByteBuffer.uint(at: Int) = getInt(at).toLong() and 0xffffffffL
