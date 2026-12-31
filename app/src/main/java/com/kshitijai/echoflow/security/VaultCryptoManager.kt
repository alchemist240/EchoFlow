package com.kshitijai.echoflow.security

import android.content.Context
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Manages a Tink [StreamingAead] primitive backed by an Android Keystore master key
 * (StrongBox / TEE when available on device). Used to encrypt Jetpack Proto DataStore
 * at rest without relying on deprecated EncryptedSharedPreferences.
 */
class VaultCryptoManager(context: Context) {

    private val streamingAead: StreamingAead

    init {
        StreamingAeadConfig.register()
        val keysetHandle = AndroidKeysetManager.Builder()
            .withSharedPref(context.applicationContext, KEYSET_NAME, PREF_FILE_NAME)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM_HKDF_4KB"))
            .withMasterKeyUri(MASTER_KEY_URI)
            .build()
            .keysetHandle
        streamingAead = keysetHandle.getPrimitive(StreamingAead::class.java)
    }

    fun newDecryptingStream(input: InputStream): InputStream {
        return streamingAead.newDecryptingStream(input, ASSOCIATED_DATA)
    }

    fun encryptToStream(output: OutputStream, writeBlock: (OutputStream) -> Unit) {
        // Wrap output so closing the Tink encrypting stream flushes and finalizes the AEAD tag
        // without prematurely closing DataStore's underlying FileOutputStream.
        val nonClosingOutput = object : FilterOutputStream(output) {
            override fun write(b: ByteArray, off: Int, len: Int) {
                out.write(b, off, len)
            }

            override fun close() {
                out.flush()
            }
        }
        streamingAead.newEncryptingStream(nonClosingOutput, ASSOCIATED_DATA).use { encryptedOut ->
            writeBlock(encryptedOut)
            encryptedOut.flush()
        }
    }

    companion object {
        private const val KEYSET_NAME = "echoflow_vault_streaming_keyset"
        private const val PREF_FILE_NAME = "echoflow_vault_keyset_prefs"
        private const val MASTER_KEY_URI = "android-keystore://echoflow_vault_master_key"
        private val ASSOCIATED_DATA = "com.kshitijai.echoflow.vault.v1".toByteArray(Charsets.UTF_8)
    }
}
