package dev.safekin.link

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager
import javax.security.auth.x500.X500Principal

internal fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

private const val STORE = "AndroidKeyStore"

private fun store() = KeyStore.getInstance(STORE).apply { load(null) }

class Endpoint(private val alias: String) {
    init {
        require(alias.matches(Regex("safekin[.][a-z0-9.]{1,60}")))
    }

    /** Called only as the result of a fresh pairing action. */
    fun replace(): String {
        forget()
        val now = System.currentTimeMillis()
        val spec =
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                // Conscrypt hashes the transcript itself. This key is used exclusively by TLS.
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
                .setCertificateSubject(X500Principal("CN=SafeKin Link"))
                .setCertificateSerialNumber(BigInteger(120, SecureRandom()).add(BigInteger.ONE))
                .setCertificateNotBefore(Date(now - 86_400_000L))
                .setCertificateNotAfter(Date(now + 366L * 86_400_000L))
                .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, STORE).apply {
            initialize(spec)
            generateKeyPair()
        }
        return fingerprint()
    }

    fun forget() {
        val keys = store()
        if (keys.containsAlias(alias)) keys.deleteEntry(alias)
    }

    fun fingerprint(): String = sha256(checkNotNull(store().getCertificate(alias)).encoded)

    internal fun open(client: Boolean, own: String, peer: String): Connection {
        require(own != peer)
        val keys = store()
        val identity = keys.getCertificate(alias) as X509Certificate
        check(sha256(identity.encoded) == own)
        identity.checkValidity()
        val key = keys.getKey(alias, null) as PrivateKey
        val tls = SSLContext.getInstance("TLSv1.3")
        tls.init(arrayOf(LocalKey(key, identity)), arrayOf(ApprovedPeer(peer)), SecureRandom())
        val engine = tls.createSSLEngine()
        engine.useClientMode = client
        engine.enabledProtocols = arrayOf("TLSv1.3")
        if (!client) engine.needClientAuth = true
        engine.beginHandshake()
        return Connection(engine, peer)
    }
}

private class ApprovedPeer(private val pin: String) : X509TrustManager {
    private fun verify(chain: Array<out X509Certificate>?) {
        val leaf = chain?.singleOrNull() ?: throw CertificateException()
        if (sha256(leaf.encoded) != pin || leaf.publicKey.algorithm != "EC") {
            throw CertificateException()
        }
        leaf.checkValidity()
    }

    override fun getAcceptedIssuers() = emptyArray<X509Certificate>()

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
        verify(chain)

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) =
        verify(chain)
}

private class LocalKey(private val key: PrivateKey, private val leaf: X509Certificate) :
    X509ExtendedKeyManager() {
    private fun ec(type: String?) = if (type == "EC") "link" else null

    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) =
        ec(keyType)?.let { arrayOf(it) }

    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) =
        getClientAliases(keyType, issuers)

    override fun chooseClientAlias(
        keyType: Array<out String>?,
        issuers: Array<out Principal>?,
        socket: Socket?
    ) = keyType?.firstNotNullOfOrNull(::ec)

    override fun chooseServerAlias(
        keyType: String?,
        issuers: Array<out Principal>?,
        socket: Socket?
    ) = ec(keyType)

    override fun chooseEngineClientAlias(
        keyType: Array<out String>?,
        issuers: Array<out Principal>?,
        engine: SSLEngine?
    ) = chooseClientAlias(keyType, issuers, null)

    override fun chooseEngineServerAlias(
        keyType: String?,
        issuers: Array<out Principal>?,
        engine: SSLEngine?
    ) = ec(keyType)

    override fun getCertificateChain(alias: String?) = if (alias == "link") arrayOf(leaf) else null

    override fun getPrivateKey(alias: String?) = if (alias == "link") key else null
}
