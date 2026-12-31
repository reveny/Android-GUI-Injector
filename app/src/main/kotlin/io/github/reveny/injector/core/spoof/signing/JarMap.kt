package io.github.reveny.injector.core.spoof.signing

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Collections
import java.util.Enumeration
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarInputStream
import java.util.jar.Manifest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

abstract class JarMap : Closeable {

    internal var entryMap: LinkedHashMap<String, JarEntry>? = null

    open fun getFile(): File? = null

    @Throws(IOException::class)
    abstract fun getManifest(): Manifest?

    @Throws(IOException::class)
    open fun getInputStream(ze: ZipEntry): InputStream? {
        val e = getMapEntry(ze.name)
        return e?.data?.getInputStream()
    }

    fun getOutputStream(ze: ZipEntry): OutputStream {
        val map = entryMap ?: LinkedHashMap<String, JarEntry>().also { entryMap = it }
        val e = JarMapEntry(ze.name)
        map[ze.name] = e
        return e.data
    }

    @Throws(IOException::class)
    open fun getRawData(ze: ZipEntry): ByteArray? {
        val e = getMapEntry(ze.name)
        return e?.data?.toByteArray()
    }

    abstract fun entries(): Enumeration<JarEntry>

    fun getEntry(name: String): ZipEntry? = getJarEntry(name)

    open fun getJarEntry(name: String): JarEntry? = getMapEntry(name)

    internal fun getMapEntry(name: String): JarMapEntry? = entryMap?.get(name) as? JarMapEntry

    private class FileMap(file: File, verify: Boolean, mode: Int) : JarMap() {
        private val jarFile = JarFile(file, verify, mode)

        override fun getFile(): File = File(jarFile.name)

        override fun getManifest(): Manifest? = jarFile.manifest

        override fun getInputStream(ze: ZipEntry): InputStream? =
            super.getInputStream(ze) ?: jarFile.getInputStream(ze)

        override fun getRawData(ze: ZipEntry): ByteArray {
            super.getRawData(ze)?.let { return it }
            val bytes = ByteArrayStream()
            bytes.readFrom(jarFile.getInputStream(ze))
            return bytes.toByteArray()
        }

        override fun entries(): Enumeration<JarEntry> = jarFile.entries()

        override fun getJarEntry(name: String): JarEntry? =
            getMapEntry(name) ?: jarFile.getJarEntry(name)

        override fun close() = jarFile.close()
    }

    private class StreamMap(input: InputStream, verify: Boolean) : JarMap() {
        private val jis = JarInputStream(input, verify)

        init {
            val map = LinkedHashMap<String, JarEntry>()
            entryMap = map
            while (true) {
                val entry = jis.nextJarEntry ?: break
                map[entry.name] = JarMapEntry(entry, jis)
            }
        }

        override fun getManifest(): Manifest? = jis.manifest

        override fun entries(): Enumeration<JarEntry> = Collections.enumeration(entryMap!!.values)

        override fun close() = jis.close()
    }

    internal class JarMapEntry : JarEntry {
        val data: ByteArrayStream

        constructor(je: JarEntry, input: InputStream) : super(je) {
            data = ByteArrayStream()
            data.readFrom(input)
        }

        constructor(name: String) : super(name) {
            data = ByteArrayStream()
        }
    }

    companion object {
        @Throws(IOException::class)
        fun open(file: File, verify: Boolean): JarMap = FileMap(file, verify, ZipFile.OPEN_READ)

        @Throws(IOException::class)
        fun open(input: InputStream, verify: Boolean): JarMap = StreamMap(input, verify)
    }
}
