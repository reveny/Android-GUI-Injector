package io.github.reveny.injector.core.spoof.signing

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.math.min

class ByteArrayStream : ByteArrayOutputStream() {

    @Synchronized
    fun readFrom(input: InputStream, maxLen: Int = Int.MAX_VALUE) {
        var remaining = maxLen
        val buffer = ByteArray(4096)
        try {
            while (true) {
                val read = input.read(buffer, 0, min(remaining, buffer.size))
                if (read <= 0) break
                write(buffer, 0, read)
                remaining -= read
            }
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    fun getInputStream(): ByteArrayInputStream = ByteArrayInputStream(buf, 0, count)

    fun toByteBuffer(): ByteBuffer = ByteBuffer.wrap(buf, 0, count)
}
