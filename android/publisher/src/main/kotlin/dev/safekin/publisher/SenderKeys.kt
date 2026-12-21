package dev.safekin.publisher

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dev.safekin.client.DailySource
import dev.safekin.client.TrialSender
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.ECGenParameterSpec
import java.time.Clock

/** Only a sealed action can reuse the original non-exportable trial keys. */
internal object SenderKeys {
    fun create(noBackup: File, source: DailySource): TrialSender = JournalLock.run {
        val restrictions = WithdrawalStore(noBackup)
        val uploads = UploadStore(noBackup, restrictions)
        val recover = restrictions.read() != null || uploads.read() != null
        TrialSender.recover(
            pair("proof", recover),
            pair("records", recover),
            Clock.systemUTC(),
            restrictions,
            uploads,
            source
        )
    }

    private fun pair(purpose: String, recover: Boolean): KeyPair {
        val alias = "safekin.trial.publisher.$purpose"
        if (recover) {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val privateKey = store.getKey(alias, null) as? PrivateKey ?: error("Missing trial key.")
            check(privateKey.encoded == null)
            return KeyPair(checkNotNull(store.getCertificate(alias)).publicKey, privateKey)
        }
        val config =
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
        return KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run {
            initialize(config)
            generateKeyPair().also { check(it.private.encoded == null) }
        }
    }
}
