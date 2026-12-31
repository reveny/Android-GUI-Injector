package io.github.reveny.injector.core.spoof.signing

import org.bouncycastle.asn1.ASN1Encoding
import org.bouncycastle.asn1.ASN1InputStream
import org.bouncycastle.asn1.ASN1OutputStream
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cms.CMSException
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.CMSTypedData
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder
import org.bouncycastle.operator.OperatorCreationException
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import org.bouncycastle.util.encoders.Base64
import java.io.ByteArrayOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.PrintStream
import java.nio.charset.StandardCharsets
import java.security.DigestOutputStream
import java.security.GeneralSecurityException
import java.security.InvalidKeyException
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.CertificateEncodingException
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.TimeZone
import java.util.TreeMap
import java.util.jar.Attributes
import java.util.jar.JarEntry
import java.util.jar.JarFile
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import java.util.regex.Pattern

object SignApk {
    private const val CERT_SF_NAME = "META-INF/CERT.SF"
    private const val CERT_SIG_NAME = "META-INF/CERT.%s"
    private const val CERT_SF_MULTI_NAME = "META-INF/CERT%d.SF"
    private const val CERT_SIG_MULTI_NAME = "META-INF/CERT%d.%s"

    private const val USE_SHA1 = 1
    private const val USE_SHA256 = 2

    private const val APK_SIG_SCHEME_V2_DIGEST_ALGORITHM = "SHA-256"

    private val stripPattern = Pattern.compile(
        "^(META-INF/((.*)[.](SF|RSA|DSA|EC)|com/android/otacert))|(${Pattern.quote(JarFile.MANIFEST_NAME)})$"
    )

    private fun getDigestAlgorithm(cert: X509Certificate): Int {
        val sigAlg = cert.sigAlgName.uppercase(Locale.US)
        return when {
            sigAlg == "SHA1WITHRSA" || sigAlg == "MD5WITHRSA" -> USE_SHA1
            sigAlg.startsWith("SHA256WITH") -> USE_SHA256
            else -> throw IllegalArgumentException(
                "unsupported signature algorithm \"$sigAlg\" in cert [${cert.subjectX500Principal}]"
            )
        }
    }

    private fun getSignatureAlgorithm(cert: X509Certificate): String {
        val keyType = cert.publicKey.algorithm.uppercase(Locale.US)
        return when {
            keyType.equals("RSA", ignoreCase = true) -> {
                if (getDigestAlgorithm(cert) == USE_SHA256) "SHA256withRSA" else "SHA1withRSA"
            }
            keyType.equals("EC", ignoreCase = true) -> "SHA256withECDSA"
            else -> throw IllegalArgumentException("unsupported key type: $keyType")
        }
    }

    @Throws(IOException::class, GeneralSecurityException::class)
    private fun addDigestsToManifest(jar: JarMap, hashes: Int): Manifest {
        val input = jar.getManifest()
        val output = Manifest()
        val main = output.mainAttributes
        if (input != null) {
            main.putAll(input.mainAttributes)
        } else {
            main.putValue("Manifest-Version", "1.0")
            main.putValue("Created-By", "1.0 (Android SignApk)")
        }

        val mdSha1 = if ((hashes and USE_SHA1) != 0) MessageDigest.getInstance("SHA1") else null
        val mdSha256 = if ((hashes and USE_SHA256) != 0) MessageDigest.getInstance("SHA256") else null

        val buffer = ByteArray(4096)
        val byName = TreeMap<String, JarEntry>()
        val entries = jar.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            byName[entry.name] = entry
        }

        for (entry in byName.values) {
            val name = entry.name
            if (!entry.isDirectory && !stripPattern.matcher(name).matches()) {
                val data = jar.getInputStream(entry) ?: continue
                while (true) {
                    val num = data.read(buffer)
                    if (num <= 0) break
                    mdSha1?.update(buffer, 0, num)
                    mdSha256?.update(buffer, 0, num)
                }

                val existingAttr = input?.getAttributes(name)
                val attr = if (existingAttr != null) Attributes(existingAttr) else Attributes()

                val it = attr.keys.iterator()
                while (it.hasNext()) {
                    val key = it.next()
                    if (key !is Attributes.Name) continue
                    if (key.toString().lowercase(Locale.US).endsWith("-digest")) {
                        it.remove()
                    }
                }

                if (mdSha1 != null) {
                    attr.putValue(
                        "SHA1-Digest",
                        String(Base64.encode(mdSha1.digest()), StandardCharsets.US_ASCII)
                    )
                }
                if (mdSha256 != null) {
                    attr.putValue(
                        "SHA-256-Digest",
                        String(Base64.encode(mdSha256.digest()), StandardCharsets.US_ASCII)
                    )
                }
                output.entries[name] = attr
            }
        }

        return output
    }

    @Throws(IOException::class, GeneralSecurityException::class)
    private fun writeSignatureFile(manifest: Manifest, out: OutputStream, hash: Int) {
        val sf = Manifest()
        val main = sf.mainAttributes
        main.putValue("Signature-Version", "1.0")
        main.putValue("Created-By", "1.0 (Android SignApk)")
        main.putValue(
            ApkSignerV2.SF_ATTRIBUTE_ANDROID_APK_SIGNED_NAME,
            ApkSignerV2.SF_ATTRIBUTE_ANDROID_APK_SIGNED_VALUE
        )

        val md = MessageDigest.getInstance(if (hash == USE_SHA256) "SHA256" else "SHA1")
        val print = PrintStream(DigestOutputStream(ByteArrayOutputStream(), md), true, "UTF-8")

        manifest.write(print)
        print.flush()
        main.putValue(
            if (hash == USE_SHA256) "SHA-256-Digest-Manifest" else "SHA1-Digest-Manifest",
            String(Base64.encode(md.digest()), StandardCharsets.US_ASCII)
        )

        for ((key, value) in manifest.entries) {
            print.print("Name: $key\r\n")
            for ((attKey, attVal) in value) {
                print.print("$attKey: $attVal\r\n")
            }
            print.print("\r\n")
            print.flush()

            val sfAttr = Attributes()
            sfAttr.putValue(
                if (hash == USE_SHA256) "SHA-256-Digest" else "SHA1-Digest",
                String(Base64.encode(md.digest()), StandardCharsets.US_ASCII)
            )
            sf.entries[key] = sfAttr
        }

        val cout = CountOutputStream(out)
        sf.write(cout)

        if (cout.size() % 1024 == 0) {
            cout.write('\r'.code)
            cout.write('\n'.code)
        }
    }

    @Throws(
        IOException::class,
        CertificateEncodingException::class,
        OperatorCreationException::class,
        CMSException::class
    )
    private fun writeSignatureBlock(
        data: CMSTypedData,
        publicKey: X509Certificate,
        privateKey: PrivateKey,
        out: OutputStream
    ) {
        val certs = JcaCertStore(listOf(publicKey))
        val gen = CMSSignedDataGenerator()
        val signer = JcaContentSignerBuilder(getSignatureAlgorithm(publicKey)).build(privateKey)
        gen.addSignerInfoGenerator(
            JcaSignerInfoGeneratorBuilder(JcaDigestCalculatorProviderBuilder().build())
                .setDirectSignature(true)
                .build(signer, publicKey)
        )
        gen.addCertificates(certs)
        val sigData = gen.generate(data, false)

        ASN1InputStream(sigData.encoded).use { asn1 ->
            val dos = ASN1OutputStream.create(out, ASN1Encoding.DER)
            dos.writeObject(asn1.readObject())
        }
    }

    @Throws(IOException::class)
    private fun copyFiles(
        manifest: Manifest,
        input: JarMap,
        out: JarOutputStream,
        timestamp: Long,
        defaultAlignment: Int
    ) {
        val buffer = ByteArray(4096)
        val names = manifest.entries.keys.sorted()

        var firstEntry = true
        var offset = 0L

        for (name in names) {
            val inEntry = input.getJarEntry(name) ?: continue
            if (inEntry.method != JarEntry.STORED) continue

            val outEntry = JarEntry(inEntry).apply {
                time = timestamp
                comment = null
                extra = null
            }

            offset += JarFile.LOCHDR + outEntry.name.length
            if (firstEntry) {
                offset += 4
                firstEntry = false
            }
            val alignment = getStoredEntryDataAlignment(name, defaultAlignment)
            if (alignment > 0 && offset % alignment != 0L) {
                val needed = alignment - (offset % alignment).toInt()
                outEntry.extra = ByteArray(needed)
                offset += needed
            }

            out.putNextEntry(outEntry)
            val data = input.getInputStream(inEntry) ?: continue
            while (true) {
                val num = data.read(buffer)
                if (num <= 0) break
                out.write(buffer, 0, num)
                offset += num
            }
            out.flush()
        }

        for (name in names) {
            val inEntry = input.getJarEntry(name) ?: continue
            if (inEntry.method == JarEntry.STORED) continue

            val outEntry = JarEntry(name).apply {
                time = timestamp
            }
            out.putNextEntry(outEntry)
            val data = input.getInputStream(inEntry) ?: continue
            while (true) {
                val num = data.read(buffer)
                if (num <= 0) break
                out.write(buffer, 0, num)
            }
            out.flush()
        }
    }

    private fun getStoredEntryDataAlignment(entryName: String, defaultAlignment: Int): Int {
        if (defaultAlignment <= 0) return 0
        return if (entryName.endsWith(".so")) 16384 else defaultAlignment
    }

    @Throws(Exception::class)
    private fun signFile(
        manifest: Manifest,
        publicKey: Array<X509Certificate>,
        privateKey: Array<PrivateKey>,
        timestamp: Long,
        outputJar: JarOutputStream
    ) {
        var je = JarEntry(JarFile.MANIFEST_NAME).apply { time = timestamp }
        outputJar.putNextEntry(je)
        manifest.write(outputJar)

        val numKeys = publicKey.size
        for (k in 0 until numKeys) {
            je = JarEntry(
                if (numKeys == 1) CERT_SF_NAME else String.format(Locale.US, CERT_SF_MULTI_NAME, k)
            ).apply { time = timestamp }
            outputJar.putNextEntry(je)
            val baos = ByteArrayOutputStream()
            writeSignatureFile(manifest, baos, getDigestAlgorithm(publicKey[k]))
            val signedData = baos.toByteArray()
            outputJar.write(signedData)

            val keyType = publicKey[k].publicKey.algorithm
            je = JarEntry(
                if (numKeys == 1) String.format(CERT_SIG_NAME, keyType)
                else String.format(Locale.US, CERT_SIG_MULTI_NAME, k, keyType)
            ).apply { time = timestamp }
            outputJar.putNextEntry(je)
            writeSignatureBlock(
                CMSProcessableByteArray(signedData),
                publicKey[k],
                privateKey[k],
                outputJar
            )
        }
    }

    @Throws(InvalidKeyException::class)
    private fun createV2SignerConfigs(
        privateKeys: Array<PrivateKey>,
        certificates: Array<X509Certificate>,
        digestAlgorithms: Array<String>
    ): List<ApkSignerV2.SignerConfig> {
        require(privateKeys.size == certificates.size) {
            "The number of private keys must match the number of certificates: ${privateKeys.size} vs ${certificates.size}"
        }
        val result = ArrayList<ApkSignerV2.SignerConfig>(privateKeys.size)
        for (i in privateKeys.indices) {
            val privateKey = privateKeys[i]
            val certificate = certificates[i]
            val publicKey = certificate.publicKey
            val keyAlgorithm = privateKey.algorithm
            if (!keyAlgorithm.equals(publicKey.algorithm, ignoreCase = true)) {
                throw InvalidKeyException(
                    "Key algorithm of private key #${i + 1} does not match key algorithm of public key #${i + 1}: $keyAlgorithm vs ${publicKey.algorithm}"
                )
            }
            val signatureAlgorithms = digestAlgorithms.map { digestAlgorithm ->
                try {
                    getV2SignatureAlgorithm(keyAlgorithm, digestAlgorithm)
                } catch (e: IllegalArgumentException) {
                    throw InvalidKeyException(
                        "Unsupported key and digest algorithm combination for signer #${i + 1}",
                        e
                    )
                }
            }
            result.add(
                ApkSignerV2.SignerConfig(
                    privateKey = privateKey,
                    certificates = listOf(certificate),
                    signatureAlgorithms = signatureAlgorithms
                )
            )
        }
        return result
    }

    private fun getV2SignatureAlgorithm(keyAlgorithm: String, digestAlgorithm: String): Int {
        return when {
            digestAlgorithm.equals("SHA-256", ignoreCase = true) -> when {
                keyAlgorithm.equals("RSA", ignoreCase = true) -> ApkSignerV2.SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256
                keyAlgorithm.equals("EC", ignoreCase = true) -> ApkSignerV2.SIGNATURE_ECDSA_WITH_SHA256
                keyAlgorithm.equals("DSA", ignoreCase = true) -> ApkSignerV2.SIGNATURE_DSA_WITH_SHA256
                else -> throw IllegalArgumentException("Unsupported key algorithm: $keyAlgorithm")
            }

            digestAlgorithm.equals("SHA-512", ignoreCase = true) -> when {
                keyAlgorithm.equals("RSA", ignoreCase = true) -> ApkSignerV2.SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA512
                keyAlgorithm.equals("EC", ignoreCase = true) -> ApkSignerV2.SIGNATURE_ECDSA_WITH_SHA512
                keyAlgorithm.equals("DSA", ignoreCase = true) -> ApkSignerV2.SIGNATURE_DSA_WITH_SHA512
                else -> throw IllegalArgumentException("Unsupported key algorithm: $keyAlgorithm")
            }

            else -> throw IllegalArgumentException("Unsupported digest algorithm: $digestAlgorithm")
        }
    }

    @Throws(Exception::class)
    fun sign(
        cert: X509Certificate,
        key: PrivateKey,
        inputJar: JarMap,
        outputStream: OutputStream
    ) {
        val alignment = 4
        val publicKey = arrayOf(cert)
        val hashes = getDigestAlgorithm(publicKey[0])

        var timestamp = 1230768000000L
        timestamp -= TimeZone.getDefault().getOffset(timestamp)

        val privateKey = arrayOf(key)

        val v1SignedApkBuf = ByteArrayStream()
        JarOutputStream(v1SignedApkBuf).use { outputJar ->
            outputJar.setLevel(9)
            val manifest = addDigestsToManifest(inputJar, hashes)
            copyFiles(manifest, inputJar, outputJar, timestamp, alignment)
            signFile(manifest, publicKey, privateKey, timestamp, outputJar)
        }
        val v1SignedApk = v1SignedApkBuf.toByteBuffer()

        val signerConfigs = createV2SignerConfigs(
            privateKey,
            publicKey,
            arrayOf(APK_SIG_SCHEME_V2_DIGEST_ALGORITHM)
        )
        val outputChunks = ApkSignerV2.sign(v1SignedApk, signerConfigs)

        for (outputChunk in outputChunks) {
            outputStream.write(
                outputChunk.array(),
                outputChunk.arrayOffset() + outputChunk.position(),
                outputChunk.remaining()
            )
            outputChunk.position(outputChunk.limit())
        }
    }

    private class CountOutputStream(out: OutputStream) : FilterOutputStream(out) {
        private var count = 0

        @Throws(IOException::class)
        override fun write(b: Int) {
            super.write(b)
            count++
        }

        @Throws(IOException::class)
        override fun write(b: ByteArray, off: Int, len: Int) {
            super.write(b, off, len)
            count += len
        }

        fun size(): Int = count
    }
}
