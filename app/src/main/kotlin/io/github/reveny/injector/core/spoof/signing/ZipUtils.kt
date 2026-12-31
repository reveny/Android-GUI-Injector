package io.github.reveny.injector.core.spoof.signing

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

object ZipUtils {

    private const val ZIP_EOCD_REC_MIN_SIZE = 22
    private const val ZIP_EOCD_REC_SIG = 0x06054b50
    private const val ZIP_EOCD_CENTRAL_DIR_SIZE_FIELD_OFFSET = 12
    private const val ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET = 16
    private const val ZIP_EOCD_COMMENT_LENGTH_FIELD_OFFSET = 20

    private const val ZIP64_EOCD_LOCATOR_SIZE = 20
    private const val ZIP64_EOCD_LOCATOR_SIG = 0x07064b50

    private const val UINT16_MAX_VALUE = 0xffff

    fun findZipEndOfCentralDirectoryRecord(zipContents: ByteBuffer): Int {
        assertByteOrderLittleEndian(zipContents)

        val archiveSize = zipContents.capacity()
        if (archiveSize < ZIP_EOCD_REC_MIN_SIZE) {
            return -1
        }
        val maxCommentLength = min(archiveSize - ZIP_EOCD_REC_MIN_SIZE, UINT16_MAX_VALUE)
        val eocdWithEmptyCommentStartPosition = archiveSize - ZIP_EOCD_REC_MIN_SIZE
        for (expectedCommentLength in 0 until maxCommentLength) {
            val eocdStartPos = eocdWithEmptyCommentStartPosition - expectedCommentLength
            if (zipContents.getInt(eocdStartPos) == ZIP_EOCD_REC_SIG) {
                val actualCommentLength = getUnsignedInt16(
                    zipContents,
                    eocdStartPos + ZIP_EOCD_COMMENT_LENGTH_FIELD_OFFSET
                )
                if (actualCommentLength == expectedCommentLength) {
                    return eocdStartPos
                }
            }
        }
        return -1
    }

    fun isZip64EndOfCentralDirectoryLocatorPresent(
        zipContents: ByteBuffer,
        zipEndOfCentralDirectoryPosition: Int
    ): Boolean {
        assertByteOrderLittleEndian(zipContents)
        val locatorPosition = zipEndOfCentralDirectoryPosition - ZIP64_EOCD_LOCATOR_SIZE
        if (locatorPosition < 0) {
            return false
        }
        return zipContents.getInt(locatorPosition) == ZIP64_EOCD_LOCATOR_SIG
    }

    fun getZipEocdCentralDirectoryOffset(zipEndOfCentralDirectory: ByteBuffer): Long {
        assertByteOrderLittleEndian(zipEndOfCentralDirectory)
        return getUnsignedInt32(
            zipEndOfCentralDirectory,
            zipEndOfCentralDirectory.position() + ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET
        )
    }

    fun setZipEocdCentralDirectoryOffset(zipEndOfCentralDirectory: ByteBuffer, offset: Long) {
        assertByteOrderLittleEndian(zipEndOfCentralDirectory)
        setUnsignedInt32(
            zipEndOfCentralDirectory,
            zipEndOfCentralDirectory.position() + ZIP_EOCD_CENTRAL_DIR_OFFSET_FIELD_OFFSET,
            offset
        )
    }

    fun getZipEocdCentralDirectorySizeBytes(zipEndOfCentralDirectory: ByteBuffer): Long {
        assertByteOrderLittleEndian(zipEndOfCentralDirectory)
        return getUnsignedInt32(
            zipEndOfCentralDirectory,
            zipEndOfCentralDirectory.position() + ZIP_EOCD_CENTRAL_DIR_SIZE_FIELD_OFFSET
        )
    }

    private fun assertByteOrderLittleEndian(buffer: ByteBuffer) {
        require(buffer.order() == ByteOrder.LITTLE_ENDIAN) {
            "ByteBuffer byte order must be little endian"
        }
    }

    private fun getUnsignedInt16(buffer: ByteBuffer, offset: Int): Int =
        buffer.getShort(offset).toInt() and 0xffff

    private fun getUnsignedInt32(buffer: ByteBuffer, offset: Int): Long =
        buffer.getInt(offset).toLong() and 0xffffffffL

    private fun setUnsignedInt32(buffer: ByteBuffer, offset: Int, value: Long) {
        require(value in 0L..0xffffffffL) { "uint32 value of out range: $value" }
        buffer.putInt(buffer.position() + offset, value.toInt())
    }
}
