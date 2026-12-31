package io.github.reveny.injector.core.spoof.signing

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.DigestException
import java.security.InvalidAlgorithmParameterException
import java.security.InvalidKeyException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.NoSuchAlgorithmException
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.SignatureException
import java.security.cert.CertificateEncodingException
import java.security.cert.X509Certificate
import java.security.spec.AlgorithmParameterSpec
import java.security.spec.InvalidKeySpecException
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PSSParameterSpec
import java.security.spec.X509EncodedKeySpec
import kotlin.math.min

object ApkSignerV2 {
    const val SIGNATURE_RSA_PSS_WITH_SHA256 = 0x0101
    const val SIGNATURE_RSA_PSS_WITH_SHA512 = 0x0102
    const val SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256 = 0x0103
    const val SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA512 = 0x0104
    const val SIGNATURE_ECDSA_WITH_SHA256 = 0x0201
    const val SIGNATURE_ECDSA_WITH_SHA512 = 0x0202
    const val SIGNATURE_DSA_WITH_SHA256 = 0x0301
    const val SIGNATURE_DSA_WITH_SHA512 = 0x0302

    const val SF_ATTRIBUTE_ANDROID_APK_SIGNED_NAME = "X-Android-APK-Signed"
    const val SF_ATTRIBUTE_ANDROID_APK_SIGNED_VALUE = "2"

    private const val CONTENT_DIGEST_CHUNKED_SHA256 = 0
    private const val CONTENT_DIGEST_CHUNKED_SHA512 = 1

    private const val CONTENT_DIGESTED_CHUNK_MAX_SIZE_BYTES = 1024 * 1024

    private val APK_SIGNING_BLOCK_MAGIC = byteArrayOf(
        0x41, 0x50, 0x4b, 0x20, 0x53, 0x69, 0x67, 0x20,
        0x42, 0x6c, 0x6f, 0x63, 0x6b, 0x20, 0x34, 0x32
    )
    private const val APK_SIGNATURE_SCHEME_V2_BLOCK_ID = 0x7109871a

    class SignerConfig(
        val privateKey: PrivateKey,
        val certificates: List<X509Certificate>,
        val signatureAlgorithms: List<Int>
    )

    @Throws(ApkParseException::class, InvalidKeyException::class, SignatureException::class)
    fun sign(
        originalInputApk: ByteBuffer,
        signerConfigs: List<SignerConfig>
    ): Array<ByteBuffer> {
        val inputApk = originalInputApk.slice().order(ByteOrder.LITTLE_ENDIAN)

        val eocdOffset = ZipUtils.findZipEndOfCentralDirectoryRecord(inputApk)
        if (eocdOffset == -1) {
            throw ApkParseException("Failed to locate ZIP End of Central Directory")
        }
        if (ZipUtils.isZip64EndOfCentralDirectoryLocatorPresent(inputApk, eocdOffset)) {
            throw ApkParseException("ZIP64 format not supported")
        }
        inputApk.position(eocdOffset)
        val centralDirSizeLong = ZipUtils.getZipEocdCentralDirectorySizeBytes(inputApk)
        if (centralDirSizeLong > Int.MAX_VALUE) {
            throw ApkParseException("ZIP Central Directory size out of range: $centralDirSizeLong")
        }
        val centralDirSize = centralDirSizeLong.toInt()
        val centralDirOffsetLong = ZipUtils.getZipEocdCentralDirectoryOffset(inputApk)
        if (centralDirOffsetLong > Int.MAX_VALUE) {
            throw ApkParseException("ZIP Central Directory offset in file out of range: $centralDirOffsetLong")
        }
        var centralDirOffset = centralDirOffsetLong.toInt()
        val expectedEocdOffset = centralDirOffset + centralDirSize
        if (expectedEocdOffset < centralDirOffset) {
            throw ApkParseException(
                "ZIP Central Directory extent too large. Offset: $centralDirOffset, size: $centralDirSize"
            )
        }
        if (eocdOffset != expectedEocdOffset) {
            throw ApkParseException(
                "ZIP Central Directory not immediately followed by ZIP End of Central Directory. CD end: $expectedEocdOffset, EoCD start: $eocdOffset"
            )
        }

        inputApk.clear()
        val beforeCentralDir = getByteBuffer(inputApk, centralDirOffset)
        val centralDir = getByteBuffer(inputApk, eocdOffset - centralDirOffset)

        val eocdBytes = ByteArray(inputApk.remaining())
        inputApk.get(eocdBytes)
        val eocd = ByteBuffer.wrap(eocdBytes).order(inputApk.order())

        val contentDigestAlgorithms = HashSet<Int>()
        for (signerConfig in signerConfigs) {
            for (signatureAlgorithm in signerConfig.signatureAlgorithms) {
                contentDigestAlgorithms.add(
                    getSignatureAlgorithmContentDigestAlgorithm(signatureAlgorithm)
                )
            }
        }

        val contentDigests = try {
            computeContentDigests(
                contentDigestAlgorithms,
                arrayOf(beforeCentralDir, centralDir, eocd)
            )
        } catch (e: DigestException) {
            throw SignatureException("Failed to compute digests of APK", e)
        }

        val apkSigningBlock = ByteBuffer.wrap(generateApkSigningBlock(signerConfigs, contentDigests))

        centralDirOffset += apkSigningBlock.remaining()
        eocd.clear()
        ZipUtils.setZipEocdCentralDirectoryOffset(eocd, centralDirOffset.toLong())

        originalInputApk.position(originalInputApk.limit())

        beforeCentralDir.clear()
        centralDir.clear()
        eocd.clear()

        return arrayOf(beforeCentralDir, apkSigningBlock, centralDir, eocd)
    }

    @Throws(DigestException::class)
    private fun computeContentDigests(
        digestAlgorithms: Set<Int>,
        contents: Array<ByteBuffer>
    ): Map<Int, ByteArray> {
        var chunkCount = 0
        for (input in contents) {
            chunkCount += getChunkCount(input.remaining(), CONTENT_DIGESTED_CHUNK_MAX_SIZE_BYTES)
        }

        val digestsOfChunks = HashMap<Int, ByteArray>(digestAlgorithms.size)
        for (digestAlgorithm in digestAlgorithms) {
            val digestOutputSizeBytes = getContentDigestAlgorithmOutputSizeBytes(digestAlgorithm)
            val concatenation = ByteArray(5 + chunkCount * digestOutputSizeBytes)
            concatenation[0] = 0x5a
            setUnsignedInt32LittleEndian(chunkCount, concatenation, 1)
            digestsOfChunks[digestAlgorithm] = concatenation
        }

        var chunkIndex = 0
        val chunkContentPrefix = ByteArray(5)
        chunkContentPrefix[0] = 0xa5.toByte()

        for (input in contents) {
            while (input.hasRemaining()) {
                val chunkSize = min(input.remaining(), CONTENT_DIGESTED_CHUNK_MAX_SIZE_BYTES)
                val chunk = getByteBuffer(input, chunkSize)
                for (digestAlgorithm in digestAlgorithms) {
                    val jcaAlgorithmName = getContentDigestAlgorithmJcaDigestAlgorithm(digestAlgorithm)
                    val md = try {
                        MessageDigest.getInstance(jcaAlgorithmName)
                    } catch (e: NoSuchAlgorithmException) {
                        throw DigestException("$jcaAlgorithmName MessageDigest not supported", e)
                    }

                    chunk.clear()
                    setUnsignedInt32LittleEndian(chunk.remaining(), chunkContentPrefix, 1)
                    md.update(chunkContentPrefix)
                    md.update(chunk)
                    val concatenation = digestsOfChunks[digestAlgorithm]!!
                    val expectedDigestSizeBytes = getContentDigestAlgorithmOutputSizeBytes(digestAlgorithm)
                    val actualDigestSizeBytes = md.digest(
                        concatenation,
                        5 + chunkIndex * expectedDigestSizeBytes,
                        expectedDigestSizeBytes
                    )
                    if (actualDigestSizeBytes != expectedDigestSizeBytes) {
                        throw DigestException(
                            "Unexpected output size of ${md.algorithm} digest: $actualDigestSizeBytes"
                        )
                    }
                }
                chunkIndex++
            }
        }

        val result = HashMap<Int, ByteArray>(digestAlgorithms.size)
        for ((digestAlgorithm, concatenation) in digestsOfChunks) {
            val jcaAlgorithmName = getContentDigestAlgorithmJcaDigestAlgorithm(digestAlgorithm)
            val md = try {
                MessageDigest.getInstance(jcaAlgorithmName)
            } catch (e: NoSuchAlgorithmException) {
                throw DigestException("$jcaAlgorithmName MessageDigest not supported", e)
            }
            result[digestAlgorithm] = md.digest(concatenation)
        }
        return result
    }

    private fun getChunkCount(inputSize: Int, chunkSize: Int): Int =
        (inputSize + chunkSize - 1) / chunkSize

    private fun setUnsignedInt32LittleEndian(value: Int, result: ByteArray, offset: Int) {
        result[offset] = (value and 0xff).toByte()
        result[offset + 1] = ((value shr 8) and 0xff).toByte()
        result[offset + 2] = ((value shr 16) and 0xff).toByte()
        result[offset + 3] = ((value shr 24) and 0xff).toByte()
    }

    @Throws(InvalidKeyException::class, SignatureException::class)
    private fun generateApkSigningBlock(
        signerConfigs: List<SignerConfig>,
        contentDigests: Map<Int, ByteArray>
    ): ByteArray {
        val apkSignatureSchemeV2Block = generateApkSignatureSchemeV2Block(signerConfigs, contentDigests)
        return generateApkSigningBlock(apkSignatureSchemeV2Block)
    }

    private fun generateApkSigningBlock(apkSignatureSchemeV2Block: ByteArray): ByteArray {
        val resultSize = 8 + 8 + 4 + apkSignatureSchemeV2Block.size + 8 + 16
        val result = ByteBuffer.allocate(resultSize).order(ByteOrder.LITTLE_ENDIAN)
        val blockSizeFieldValue = (resultSize - 8).toLong()
        result.putLong(blockSizeFieldValue)

        val pairSizeFieldValue = (4 + apkSignatureSchemeV2Block.size).toLong()
        result.putLong(pairSizeFieldValue)
        result.putInt(APK_SIGNATURE_SCHEME_V2_BLOCK_ID)
        result.put(apkSignatureSchemeV2Block)

        result.putLong(blockSizeFieldValue)
        result.put(APK_SIGNING_BLOCK_MAGIC)

        return result.array()
    }

    @Throws(InvalidKeyException::class, SignatureException::class)
    private fun generateApkSignatureSchemeV2Block(
        signerConfigs: List<SignerConfig>,
        contentDigests: Map<Int, ByteArray>
    ): ByteArray {
        val signerBlocks = ArrayList<ByteArray>(signerConfigs.size)
        for ((index, signerConfig) in signerConfigs.withIndex()) {
            val signerNumber = index + 1
            val signerBlock = try {
                generateSignerBlock(signerConfig, contentDigests)
            } catch (e: InvalidKeyException) {
                throw InvalidKeyException("Signer #$signerNumber failed", e)
            } catch (e: SignatureException) {
                throw SignatureException("Signer #$signerNumber failed", e)
            }
            signerBlocks.add(signerBlock)
        }

        return encodeAsSequenceOfLengthPrefixedElements(
            arrayOf(encodeAsSequenceOfLengthPrefixedElements(signerBlocks))
        )
    }

    @Throws(InvalidKeyException::class, SignatureException::class)
    private fun generateSignerBlock(
        signerConfig: SignerConfig,
        contentDigests: Map<Int, ByteArray>
    ): ByteArray {
        if (signerConfig.certificates.isEmpty()) {
            throw SignatureException("No certificates configured for signer")
        }
        val publicKey = signerConfig.certificates[0].publicKey
        val encodedPublicKey = encodePublicKey(publicKey)

        val certificates = try {
            encodeCertificates(signerConfig.certificates)
        } catch (e: CertificateEncodingException) {
            throw SignatureException("Failed to encode certificates", e)
        }

        val digests = ArrayList<Pair<Int, ByteArray>>(signerConfig.signatureAlgorithms.size)
        for (signatureAlgorithm in signerConfig.signatureAlgorithms) {
            val contentDigestAlgorithm = getSignatureAlgorithmContentDigestAlgorithm(signatureAlgorithm)
            val contentDigest = contentDigests[contentDigestAlgorithm]
                ?: throw RuntimeException(
                    "${getContentDigestAlgorithmJcaDigestAlgorithm(contentDigestAlgorithm)} content digest for ${getSignatureAlgorithmJcaSignatureAlgorithm(signatureAlgorithm)} not computed"
                )
            digests.add(signatureAlgorithm to contentDigest)
        }

        val signedData = encodeAsSequenceOfLengthPrefixedElements(
            arrayOf(
                encodeAsSequenceOfLengthPrefixedPairsOfIntAndLengthPrefixedBytes(digests),
                encodeAsSequenceOfLengthPrefixedElements(certificates),
                ByteArray(0)
            )
        )

        val signatures = ArrayList<Pair<Int, ByteArray>>()
        for (signatureAlgorithm in signerConfig.signatureAlgorithms) {
            val (jcaSignatureAlgorithm, jcaSignatureAlgorithmParams) =
                getSignatureAlgorithmJcaSignatureAlgorithm(signatureAlgorithm)

            val signatureBytes = try {
                val signature = Signature.getInstance(jcaSignatureAlgorithm)
                signature.initSign(signerConfig.privateKey)
                if (jcaSignatureAlgorithmParams != null) {
                    signature.setParameter(jcaSignatureAlgorithmParams)
                }
                signature.update(signedData)
                signature.sign()
            } catch (e: InvalidKeyException) {
                throw InvalidKeyException("Failed sign using $jcaSignatureAlgorithm", e)
            } catch (e: NoSuchAlgorithmException) {
                throw SignatureException("Failed sign using $jcaSignatureAlgorithm", e)
            } catch (e: InvalidAlgorithmParameterException) {
                throw SignatureException("Failed sign using $jcaSignatureAlgorithm", e)
            } catch (e: SignatureException) {
                throw SignatureException("Failed sign using $jcaSignatureAlgorithm", e)
            }

            try {
                val signature = Signature.getInstance(jcaSignatureAlgorithm)
                signature.initVerify(publicKey)
                if (jcaSignatureAlgorithmParams != null) {
                    signature.setParameter(jcaSignatureAlgorithmParams)
                }
                signature.update(signedData)
                if (!signature.verify(signatureBytes)) {
                    throw SignatureException("Signature did not verify")
                }
            } catch (e: InvalidKeyException) {
                throw InvalidKeyException(
                    "Failed to verify generated $jcaSignatureAlgorithm signature using public key from certificate",
                    e
                )
            } catch (e: NoSuchAlgorithmException) {
                throw SignatureException(
                    "Failed to verify generated $jcaSignatureAlgorithm signature using public key from certificate",
                    e
                )
            } catch (e: InvalidAlgorithmParameterException) {
                throw SignatureException(
                    "Failed to verify generated $jcaSignatureAlgorithm signature using public key from certificate",
                    e
                )
            } catch (e: SignatureException) {
                throw SignatureException(
                    "Failed to verify generated $jcaSignatureAlgorithm signature using public key from certificate",
                    e
                )
            }

            signatures.add(signatureAlgorithm to signatureBytes)
        }

        return encodeAsSequenceOfLengthPrefixedElements(
            arrayOf(
                signedData,
                encodeAsSequenceOfLengthPrefixedPairsOfIntAndLengthPrefixedBytes(signatures),
                encodedPublicKey
            )
        )
    }

    @Throws(InvalidKeyException::class)
    private fun encodePublicKey(publicKey: PublicKey): ByteArray {
        var encodedPublicKey: ByteArray? = null
        if ("X.509" == publicKey.format) {
            encodedPublicKey = publicKey.encoded
        }
        if (encodedPublicKey == null) {
            encodedPublicKey = try {
                KeyFactory.getInstance(publicKey.algorithm)
                    .getKeySpec(publicKey, X509EncodedKeySpec::class.java)
                    .encoded
            } catch (e: NoSuchAlgorithmException) {
                throw InvalidKeyException(
                    "Failed to obtain X.509 encoded form of public key $publicKey of class ${publicKey.javaClass.name}",
                    e
                )
            } catch (e: InvalidKeySpecException) {
                throw InvalidKeyException(
                    "Failed to obtain X.509 encoded form of public key $publicKey of class ${publicKey.javaClass.name}",
                    e
                )
            }
        }
        if (encodedPublicKey == null || encodedPublicKey.isEmpty()) {
            throw InvalidKeyException(
                "Failed to obtain X.509 encoded form of public key $publicKey of class ${publicKey.javaClass.name}"
            )
        }
        return encodedPublicKey
    }

    @Throws(CertificateEncodingException::class)
    fun encodeCertificates(certificates: List<X509Certificate>): List<ByteArray> =
        certificates.map { it.encoded }

    private fun encodeAsSequenceOfLengthPrefixedElements(sequence: List<ByteArray>): ByteArray =
        encodeAsSequenceOfLengthPrefixedElements(sequence.toTypedArray())

    private fun encodeAsSequenceOfLengthPrefixedElements(sequence: Array<ByteArray>): ByteArray {
        var payloadSize = 0
        for (element in sequence) {
            payloadSize += 4 + element.size
        }
        val result = ByteBuffer.allocate(payloadSize).order(ByteOrder.LITTLE_ENDIAN)
        for (element in sequence) {
            result.putInt(element.size)
            result.put(element)
        }
        return result.array()
    }

    private fun encodeAsSequenceOfLengthPrefixedPairsOfIntAndLengthPrefixedBytes(
        sequence: List<Pair<Int, ByteArray>>
    ): ByteArray {
        var resultSize = 0
        for ((_, second) in sequence) {
            resultSize += 12 + second.size
        }
        val result = ByteBuffer.allocate(resultSize).order(ByteOrder.LITTLE_ENDIAN)
        for ((first, second) in sequence) {
            result.putInt(8 + second.size)
            result.putInt(first)
            result.putInt(second.size)
            result.put(second)
        }
        return result.array()
    }

    private fun getByteBuffer(source: ByteBuffer, size: Int): ByteBuffer {
        require(size >= 0) { "size: $size" }
        val originalLimit = source.limit()
        val position = source.position()
        val limit = position + size
        if (limit < position || limit > originalLimit) {
            throw BufferUnderflowException()
        }
        source.limit(limit)
        return try {
            val result = source.slice().order(source.order())
            source.position(limit)
            result
        } finally {
            source.limit(originalLimit)
        }
    }

    private fun getSignatureAlgorithmJcaSignatureAlgorithm(
        sigAlgorithm: Int
    ): Pair<String, AlgorithmParameterSpec?> = when (sigAlgorithm) {
        SIGNATURE_RSA_PSS_WITH_SHA256 -> "SHA256withRSA/PSS" to PSSParameterSpec(
            "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, 256 / 8, 1
        )
        SIGNATURE_RSA_PSS_WITH_SHA512 -> "SHA512withRSA/PSS" to PSSParameterSpec(
            "SHA-512", "MGF1", MGF1ParameterSpec.SHA512, 512 / 8, 1
        )
        SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256 -> "SHA256withRSA" to null
        SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA512 -> "SHA512withRSA" to null
        SIGNATURE_ECDSA_WITH_SHA256 -> "SHA256withECDSA" to null
        SIGNATURE_ECDSA_WITH_SHA512 -> "SHA512withECDSA" to null
        SIGNATURE_DSA_WITH_SHA256 -> "SHA256withDSA" to null
        SIGNATURE_DSA_WITH_SHA512 -> "SHA512withDSA" to null
        else -> throw IllegalArgumentException(
            "Unknown signature algorithm: 0x${java.lang.Long.toHexString(sigAlgorithm.toLong() and 0xffffffffL)}"
        )
    }

    private fun getSignatureAlgorithmContentDigestAlgorithm(sigAlgorithm: Int): Int =
        when (sigAlgorithm) {
            SIGNATURE_RSA_PSS_WITH_SHA256,
            SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA256,
            SIGNATURE_ECDSA_WITH_SHA256,
            SIGNATURE_DSA_WITH_SHA256 -> CONTENT_DIGEST_CHUNKED_SHA256

            SIGNATURE_RSA_PSS_WITH_SHA512,
            SIGNATURE_RSA_PKCS1_V1_5_WITH_SHA512,
            SIGNATURE_ECDSA_WITH_SHA512,
            SIGNATURE_DSA_WITH_SHA512 -> CONTENT_DIGEST_CHUNKED_SHA512

            else -> throw IllegalArgumentException(
                "Unknown signature algorithm: 0x${java.lang.Long.toHexString(sigAlgorithm.toLong() and 0xffffffffL)}"
            )
        }

    private fun getContentDigestAlgorithmJcaDigestAlgorithm(digestAlgorithm: Int): String =
        when (digestAlgorithm) {
            CONTENT_DIGEST_CHUNKED_SHA256 -> "SHA-256"
            CONTENT_DIGEST_CHUNKED_SHA512 -> "SHA-512"
            else -> throw IllegalArgumentException("Unknown content digest algorithm: $digestAlgorithm")
        }

    private fun getContentDigestAlgorithmOutputSizeBytes(digestAlgorithm: Int): Int =
        when (digestAlgorithm) {
            CONTENT_DIGEST_CHUNKED_SHA256 -> 256 / 8
            CONTENT_DIGEST_CHUNKED_SHA512 -> 512 / 8
            else -> throw IllegalArgumentException("Unknown content digest algorithm: $digestAlgorithm")
        }

    class ApkParseException : Exception {
        constructor(message: String) : super(message)
        constructor(message: String, cause: Throwable) : super(message, cause)
    }
}
