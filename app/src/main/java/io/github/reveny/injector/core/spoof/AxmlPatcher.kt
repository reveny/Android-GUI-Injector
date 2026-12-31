package io.github.reveny.injector.core.spoof

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Patches strings in Android's compiled binary XML (AXML) string pool.
 * Supports both UTF-8 (FLAG_UTF8 = 0x100) and UTF-16LE string pools emitted by aapt2.
 */
class AxmlPatcher(rawBytes: ByteArray) {

    var bytes: ByteArray = rawBytes
        private set

    companion object {
        private const val RES_STRING_POOL_TYPE = 0x001C0001
        private const val RES_XML_RESOURCE_MAP_TYPE = 0x00080180
        private const val RES_XML_START_ELEMENT_TYPE = 0x00100102
        private const val ATTR_TEST_ONLY = 0x01010272
        private const val TYPE_INT_BOOLEAN = 0x12
        private const val FLAG_UTF8 = 0x00000100
        private const val CHUNK_SIZE_OFFSET = 4
        private const val STRING_INDICES_OFFSET = 7 * 4
    }

    /**
     * Clears android:testOnly="true" (injected by Android Studio Run) so PackageInstaller
     * accepts the repackaged APK without requiring `adb install -t`.
     */
    fun clearTestOnlyFlag() {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var testOnlyStrIndex = -1

        var offset = 8
        while (offset + 8 <= bytes.size) {
            val type = buffer.getInt(offset)
            val chunkSize = buffer.getInt(offset + CHUNK_SIZE_OFFSET)
            if (chunkSize <= 0 || offset + chunkSize > bytes.size) break

            if (type == RES_XML_RESOURCE_MAP_TYPE) {
                val count = (chunkSize - 8) / 4
                for (i in 0 until count) {
                    if (buffer.getInt(offset + 8 + i * 4) == ATTR_TEST_ONLY) {
                        testOnlyStrIndex = i
                        break
                    }
                }
            } else if (type == RES_XML_START_ELEMENT_TYPE && testOnlyStrIndex >= 0) {
                // Header (16) + ns(4) + name(4) + attrStart(2) + attrSize(2) + attrCount(2)
                val attrStart = buffer.getShort(offset + 24).toInt() and 0xFFFF
                val attrSize = buffer.getShort(offset + 26).toInt() and 0xFFFF
                val attrCount = buffer.getShort(offset + 28).toInt() and 0xFFFF
                val attrsBase = offset + 16 + attrStart
                for (i in 0 until attrCount) {
                    val attrOff = attrsBase + i * attrSize
                    val nameIdx = buffer.getInt(attrOff + 4)
                    val dataType = bytes[attrOff + 15].toInt() and 0xFF
                    if (nameIdx == testOnlyStrIndex && dataType == TYPE_INT_BOOLEAN) {
                        buffer.putInt(attrOff + 16, 0)
                    }
                }
            }
            offset += chunkSize
        }
    }

    fun patchStrings(transform: (String) -> String): Boolean {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        var start = 8
        while (start < bytes.size) {
            if (buffer.getInt(start) == RES_STRING_POOL_TYPE) break
            val chunkSize = buffer.getInt(start + CHUNK_SIZE_OFFSET)
            if (chunkSize <= 0) return false
            start += chunkSize
        }
        if (start >= bytes.size) return false

        val chunkSize = buffer.getInt(start + 4)
        val stringCount = buffer.getInt(start + 8)
        val styleCount = buffer.getInt(start + 12)
        val flags = buffer.getInt(start + 16)
        val stringsStart = start + buffer.getInt(start + 20)
        val stylesStartRel = buffer.getInt(start + 24)
        val isUtf8 = (flags and FLAG_UTF8) != 0

        val strings = Array(stringCount) { i ->
            val entryOff = stringsStart + buffer.getInt(start + STRING_INDICES_OFFSET + i * 4)
            if (isUtf8) readUtf8String(bytes, entryOff) else readUtf16String(bytes, entryOff)
        }

        var changed = false
        for (i in strings.indices) {
            val mapped = transform(strings[i])
            if (mapped != strings[i]) {
                strings[i] = mapped
                changed = true
            }
        }
        if (!changed) return false

        // Preserve any style data at the end of the string pool chunk
        val stylesData = if (styleCount > 0 && stylesStartRel > 0) {
            val absStylesStart = start + stylesStartRel
            val chunkEnd = start + chunkSize
            bytes.copyOfRange(absStylesStart, chunkEnd)
        } else {
            ByteArray(0)
        }

        val baos = AlignedByteArrayOutputStream()
        // Write everything before string data
        baos.write(bytes, 0, stringsStart)

        val newOffsets = IntArray(stringCount)
        for (i in 0 until stringCount) {
            newOffsets[i] = baos.size() - stringsStart
            if (isUtf8) {
                writeUtf8String(baos, strings[i])
            } else {
                writeUtf16String(baos, strings[i])
            }
        }
        baos.align(4)

        val newStylesStartRel = if (stylesData.isNotEmpty()) {
            val rel = baos.size() - start
            baos.write(stylesData)
            baos.align(4)
            rel
        } else {
            stylesStartRel
        }

        val newChunkSize = baos.size() - start
        val sizeDiff = newChunkSize - chunkSize

        // Patch headers in-place
        val outBuf = ByteBuffer.wrap(baos.rawBuffer).order(ByteOrder.LITTLE_ENDIAN)
        outBuf.putInt(CHUNK_SIZE_OFFSET, buffer.getInt(CHUNK_SIZE_OFFSET) + sizeDiff)
        outBuf.putInt(start + CHUNK_SIZE_OFFSET, newChunkSize)
        if (stylesData.isNotEmpty()) {
            outBuf.putInt(start + 24, newStylesStartRel)
        }
        for (i in 0 until stringCount) {
            outBuf.putInt(start + STRING_INDICES_OFFSET + i * 4, newOffsets[i])
        }

        // Write remaining AXML chunks after string pool
        val nextChunk = start + chunkSize
        baos.write(bytes, nextChunk, bytes.size - nextChunk)

        bytes = baos.toByteArray()
        return true
    }

    private fun readUtf8String(data: ByteArray, offset: Int): String {
        var pos = offset
        // Skip UTF-16 character length (1 or 2 bytes)
        val first = data[pos].toInt() and 0xFF
        pos += if ((first and 0x80) != 0) 2 else 1

        // Read UTF-8 byte length (1 or 2 bytes)
        val b0 = data[pos].toInt() and 0xFF
        val byteLen = if ((b0 and 0x80) != 0) {
            val b1 = data[pos + 1].toInt() and 0xFF
            pos += 2
            ((b0 and 0x7F) shl 8) or b1
        } else {
            pos += 1
            b0
        }
        return String(data, pos, byteLen, StandardCharsets.UTF_8)
    }

    private fun writeUtf8String(out: ByteArrayOutputStream, str: String) {
        writeUtf8Length(out, str.length)
        val utf8 = str.toByteArray(StandardCharsets.UTF_8)
        writeUtf8Length(out, utf8.size)
        out.write(utf8)
        out.write(0)
    }

    private fun writeUtf8Length(out: ByteArrayOutputStream, len: Int) {
        if (len >= 0x80) {
            out.write(((len shr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        } else {
            out.write(len)
        }
    }

    private fun readUtf16String(data: ByteArray, offset: Int): String {
        val b0 = (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
        val charLen: Int
        val strPos: Int
        if ((b0 and 0x8000) != 0) {
            val b1 = (data[offset + 2].toInt() and 0xFF) or ((data[offset + 3].toInt() and 0xFF) shl 8)
            charLen = ((b0 and 0x7FFF) shl 16) or b1
            strPos = offset + 4
        } else {
            charLen = b0
            strPos = offset + 2
        }
        return String(data, strPos, charLen * 2, StandardCharsets.UTF_16LE)
    }

    private fun writeUtf16String(out: ByteArrayOutputStream, str: String) {
        val len = str.length
        if (len >= 0x8000) {
            val high = ((len shr 16) and 0x7FFF) or 0x8000
            val low = len and 0xFFFF
            out.write(high and 0xFF)
            out.write((high shr 8) and 0xFF)
            out.write(low and 0xFF)
            out.write((low shr 8) and 0xFF)
        } else {
            out.write(len and 0xFF)
            out.write((len shr 8) and 0xFF)
        }
        out.write(str.toByteArray(StandardCharsets.UTF_16LE))
        out.write(0)
        out.write(0)
    }

    private class AlignedByteArrayOutputStream : ByteArrayOutputStream() {
        val rawBuffer: ByteArray get() = buf

        fun align(alignment: Int) {
            val rem = count % alignment
            if (rem != 0) {
                repeat(alignment - rem) { write(0) }
            }
        }
    }
}
