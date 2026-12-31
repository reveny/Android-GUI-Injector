package io.github.reveny.injector.core.spoof

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Calendar
import java.util.Locale

data class SigningCredentials(
    val certificate: X509Certificate,
    val privateKey: PrivateKey
)

object ApkKeygen {
    private const val DNAME = "CN=Android, OU=Injector, O=Local, C=US"

    fun generate(): SigningCredentials {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply {
            initialize(2048, SecureRandom())
        }.genKeyPair()

        val notBefore = Calendar.getInstance().apply { add(Calendar.MONTH, -3) }.time
        val notAfter = Calendar.getInstance().apply { add(Calendar.YEAR, 30) }.time

        val subject = X500Name(DNAME)
        val serial = BigInteger(160, SecureRandom()).abs().max(BigInteger.ONE)

        val builder = X509v3CertificateBuilder(
            subject,
            serial,
            notBefore,
            notAfter,
            Locale.ROOT,
            subject,
            SubjectPublicKeyInfo.getInstance(keyPair.public.encoded)
        )

        val signer = JcaContentSignerBuilder("SHA256WithRSA").build(keyPair.private)
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))

        return SigningCredentials(certificate = cert, privateKey = keyPair.private)
    }
}
