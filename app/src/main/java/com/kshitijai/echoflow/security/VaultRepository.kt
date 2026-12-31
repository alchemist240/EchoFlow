package com.kshitijai.echoflow.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import com.kshitijai.echoflow.vault.EchoFlowVault
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class VaultState(
    val baseUrl: String = DEFAULT_BASE_URL,
    val bearerToken: String = "",
    val deviceName: String = "",
    val scopes: List<String> = emptyList(),
    val enrolledEmbedding: FloatArray = FloatArray(0),
    val enrolledSampleCount: Int = 0,
    val voiceThreshold: Float = DEFAULT_VOICE_THRESHOLD,
    val deleteAudioImmediately: Boolean = false,
    val customBlockedPackages: Set<String> = emptySet(),
    val removedDefaultBlockedPackages: Set<String> = emptySet(),
    val customStartPhrases: List<String> = emptyList(),
    val customStopPhrases: List<String> = emptyList(),
    val customScreenPhrases: List<String> = emptyList()
) {
    val isPaired: Boolean
        get() = baseUrl.isNotBlank() && bearerToken.isNotBlank()

    val isVoiceEnrolled: Boolean
        get() = enrolledEmbedding.isNotEmpty() && enrolledSampleCount > 0

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VaultState) return false
        return baseUrl == other.baseUrl &&
            bearerToken == other.bearerToken &&
            deviceName == other.deviceName &&
            scopes == other.scopes &&
            enrolledEmbedding.contentEquals(other.enrolledEmbedding) &&
            enrolledSampleCount == other.enrolledSampleCount &&
            voiceThreshold == other.voiceThreshold &&
            deleteAudioImmediately == other.deleteAudioImmediately &&
            customBlockedPackages == other.customBlockedPackages &&
            removedDefaultBlockedPackages == other.removedDefaultBlockedPackages &&
            customStartPhrases == other.customStartPhrases &&
            customStopPhrases == other.customStopPhrases &&
            customScreenPhrases == other.customScreenPhrases
    }

    override fun hashCode(): Int {
        var result = baseUrl.hashCode()
        result = 31 * result + bearerToken.hashCode()
        result = 31 * result + deviceName.hashCode()
        result = 31 * result + scopes.hashCode()
        result = 31 * result + enrolledEmbedding.contentHashCode()
        result = 31 * result + enrolledSampleCount
        result = 31 * result + voiceThreshold.hashCode()
        result = 31 * result + deleteAudioImmediately.hashCode()
        result = 31 * result + customBlockedPackages.hashCode()
        result = 31 * result + removedDefaultBlockedPackages.hashCode()
        result = 31 * result + customStartPhrases.hashCode()
        result = 31 * result + customStopPhrases.hashCode()
        result = 31 * result + customScreenPhrases.hashCode()
        return result
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://echo-log-livid.vercel.app"
        const val DEFAULT_VOICE_THRESHOLD = 0.62f
    }
}

class VaultRepository(context: Context) {

    private val cryptoManager = VaultCryptoManager(context.applicationContext)

    private val dataStore: DataStore<EchoFlowVault> = DataStoreFactory.create(
        serializer = VaultSerializer(cryptoManager),
        corruptionHandler = ReplaceFileCorruptionHandler { EchoFlowVault.getDefaultInstance() },
        produceFile = { context.applicationContext.dataStoreFile("echoflow_vault.pb.enc") }
    )

    val vaultState: Flow<VaultState> = dataStore.data.map { proto ->
        VaultState(
            baseUrl = proto.baseUrl.ifBlank { VaultState.DEFAULT_BASE_URL },
            bearerToken = proto.bearerToken,
            deviceName = proto.deviceName,
            scopes = proto.scopesList,
            enrolledEmbedding = proto.enrolledEmbeddingList.toFloatArray(),
            enrolledSampleCount = proto.enrolledSampleCount,
            voiceThreshold = if (proto.voiceThreshold <= 0f) {
                VaultState.DEFAULT_VOICE_THRESHOLD
            } else {
                proto.voiceThreshold.coerceIn(0.40f, 0.90f)
            },
            deleteAudioImmediately = proto.deleteAudioImmediately,
            customBlockedPackages = proto.customBlockedPackagesList.toSet(),
            removedDefaultBlockedPackages = proto.removedDefaultBlockedPackagesList.toSet(),
            customStartPhrases = proto.customStartPhrasesList,
            customStopPhrases = proto.customStopPhrasesList,
            customScreenPhrases = proto.customScreenPhrasesList
        )
    }

    suspend fun getSnapshot(): VaultState = vaultState.first()

    suspend fun savePairing(
        baseUrl: String,
        bearerToken: String,
        deviceName: String,
        scopes: List<String>
    ) {
        val normalizedUrl = baseUrl.trim().trimEnd('/')
        val cleanToken = bearerToken.trim()
        dataStore.updateData { current ->
            current.toBuilder()
                .setBaseUrl(normalizedUrl)
                .setBearerToken(cleanToken)
                .setDeviceName(deviceName.trim())
                .clearScopes()
                .addAllScopes(scopes)
                .build()
        }
    }

    suspend fun clearPairing() {
        dataStore.updateData { current ->
            current.toBuilder()
                .clearBearerToken()
                .clearDeviceName()
                .clearScopes()
                .build()
        }
    }

    suspend fun saveVoiceprint(embedding: FloatArray, sampleCount: Int) {
        dataStore.updateData { current ->
            current.toBuilder()
                .clearEnrolledEmbedding()
                .addAllEnrolledEmbedding(embedding.asList())
                .setEnrolledSampleCount(sampleCount)
                .build()
        }
    }

    suspend fun clearVoiceprint() {
        dataStore.updateData { current ->
            current.toBuilder()
                .clearEnrolledEmbedding()
                .setEnrolledSampleCount(0)
                .build()
        }
    }

    suspend fun setVoiceThreshold(threshold: Float) {
        val clamped = threshold.coerceIn(0.40f, 0.90f)
        dataStore.updateData { current ->
            current.toBuilder()
                .setVoiceThreshold(clamped)
                .build()
        }
    }

    suspend fun setDeleteAudioImmediately(enabled: Boolean) {
        dataStore.updateData { current ->
            current.toBuilder()
                .setDeleteAudioImmediately(enabled)
                .build()
        }
    }

    suspend fun addBlockedPackage(packageName: String) {
        val clean = packageName.trim()
        if (clean.isEmpty()) return
        dataStore.updateData { current ->
            val custom = current.customBlockedPackagesList.toMutableSet()
            val removed = current.removedDefaultBlockedPackagesList.toMutableSet()
            removed.remove(clean)
            if (!SensitivePackageBlocklist.DEFAULT_PACKAGES.contains(clean)) {
                custom.add(clean)
            }
            current.toBuilder()
                .clearCustomBlockedPackages()
                .addAllCustomBlockedPackages(custom.sorted())
                .clearRemovedDefaultBlockedPackages()
                .addAllRemovedDefaultBlockedPackages(removed.sorted())
                .build()
        }
    }

    suspend fun removeBlockedPackage(packageName: String) {
        val clean = packageName.trim()
        if (clean.isEmpty()) return
        dataStore.updateData { current ->
            val custom = current.customBlockedPackagesList.toMutableSet()
            val removed = current.removedDefaultBlockedPackagesList.toMutableSet()
            custom.remove(clean)
            if (SensitivePackageBlocklist.DEFAULT_PACKAGES.contains(clean)) {
                removed.add(clean)
            }
            current.toBuilder()
                .clearCustomBlockedPackages()
                .addAllCustomBlockedPackages(custom.sorted())
                .clearRemovedDefaultBlockedPackages()
                .addAllRemovedDefaultBlockedPackages(removed.sorted())
                .build()
        }
    }

    suspend fun resetBlocklistToDefaults() {
        dataStore.updateData { current ->
            current.toBuilder()
                .clearCustomBlockedPackages()
                .clearRemovedDefaultBlockedPackages()
                .build()
        }
    }

    suspend fun addCustomVoicePhrase(command: com.kshitijai.echoflow.voice.VoiceCommand, phrase: String) {
        val clean = phrase.trim().replace(Regex("\\s+"), " ")
        if (clean.length < 3) return
        dataStore.updateData { current ->
            val builder = current.toBuilder()
            when (command) {
                com.kshitijai.echoflow.voice.VoiceCommand.START_AUDIO -> {
                    val updated = (current.customStartPhrasesList + clean).distinctBy { it.uppercase() }
                    builder.clearCustomStartPhrases().addAllCustomStartPhrases(updated)
                }
                com.kshitijai.echoflow.voice.VoiceCommand.STOP_AUDIO -> {
                    val updated = (current.customStopPhrasesList + clean).distinctBy { it.uppercase() }
                    builder.clearCustomStopPhrases().addAllCustomStopPhrases(updated)
                }
                com.kshitijai.echoflow.voice.VoiceCommand.ANALYZE_SCREEN -> {
                    val updated = (current.customScreenPhrasesList + clean).distinctBy { it.uppercase() }
                    builder.clearCustomScreenPhrases().addAllCustomScreenPhrases(updated)
                }
            }
            builder.build()
        }
    }

    suspend fun removeCustomVoicePhrase(command: com.kshitijai.echoflow.voice.VoiceCommand, phrase: String) {
        dataStore.updateData { current ->
            val builder = current.toBuilder()
            when (command) {
                com.kshitijai.echoflow.voice.VoiceCommand.START_AUDIO -> {
                    val updated = current.customStartPhrasesList.filterNot { it.equals(phrase, ignoreCase = true) }
                    builder.clearCustomStartPhrases().addAllCustomStartPhrases(updated)
                }
                com.kshitijai.echoflow.voice.VoiceCommand.STOP_AUDIO -> {
                    val updated = current.customStopPhrasesList.filterNot { it.equals(phrase, ignoreCase = true) }
                    builder.clearCustomStopPhrases().addAllCustomStopPhrases(updated)
                }
                com.kshitijai.echoflow.voice.VoiceCommand.ANALYZE_SCREEN -> {
                    val updated = current.customScreenPhrasesList.filterNot { it.equals(phrase, ignoreCase = true) }
                    builder.clearCustomScreenPhrases().addAllCustomScreenPhrases(updated)
                }
            }
            builder.build()
        }
    }
}
