package com.kshitijai.echoflow.security

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.google.protobuf.InvalidProtocolBufferException
import com.kshitijai.echoflow.vault.EchoFlowVault
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException

class VaultSerializer(
    private val cryptoManager: VaultCryptoManager
) : Serializer<EchoFlowVault> {

    override val defaultValue: EchoFlowVault = EchoFlowVault.getDefaultInstance()

    override suspend fun readFrom(input: InputStream): EchoFlowVault {
        val rawBytes = input.readBytes()
        if (rawBytes.isEmpty()) {
            return defaultValue
        }
        return try {
            cryptoManager.newDecryptingStream(rawBytes.inputStream()).use { decrypted ->
                EchoFlowVault.parseFrom(decrypted)
            }
        } catch (e: InvalidProtocolBufferException) {
            throw CorruptionException("Cannot read EchoFlowVault proto.", e)
        } catch (e: GeneralSecurityException) {
            throw CorruptionException("Cannot decrypt EchoFlowVault.", e)
        } catch (e: EOFException) {
            throw CorruptionException("Truncated EchoFlowVault ciphertext.", e)
        }
    }

    override suspend fun writeTo(t: EchoFlowVault, output: OutputStream) {
        cryptoManager.encryptToStream(output) { encryptedOut ->
            t.writeTo(encryptedOut)
        }
    }
}
