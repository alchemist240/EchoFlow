package com.kshitijai.echoflow.assistant

import com.kshitijai.echoflow.security.SensitivePackageBlocklist

sealed class AssistantGuardDecision {
    data class Allow(
        val packageName: String?,
        val webUrl: String?
    ) : AssistantGuardDecision()

    data class Block(
        val overlayReason: String,
        val statusMessage: String
    ) : AssistantGuardDecision()
}

/**
 * Pure, deterministic coordinator for Android's asynchronous VoiceInteractionSession callbacks
 * (`onHandleAssist` and `onHandleScreenshot`), which Android may deliver in EITHER order
 * (or omit `onHandleAssist` if the user disabled "Use text from screen" in OS settings).
 */
class AssistantCaptureCoordinator(
    private val isDeviceLocked: Boolean,
    private val customBlockedPackages: Set<String>,
    private val removedDefaultBlockedPackages: Set<String>
) {
    private var assistReceived = false
    private var screenshotReceived = false
    private var resolved = false

    private var detectedPackageName: String? = null
    private var detectedWebUrl: String? = null
    private var hasValidScreenshot: Boolean = false

    fun onAssistReceived(packageName: String?, webUrl: String?): AssistantGuardDecision? {
        if (resolved) return null
        if (!assistReceived) {
            assistReceived = true
            detectedPackageName = packageName?.takeIf { it.isNotBlank() }
            detectedWebUrl = webUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        } else {
            // Keep first non-blank package / URL if multiple windows fire onHandleAssist
            if (detectedPackageName.isNullOrBlank() && !packageName.isNullOrBlank()) {
                detectedPackageName = packageName
            }
            if (detectedWebUrl.isNullOrBlank() && !webUrl.isNullOrBlank() &&
                (webUrl.startsWith("http://") || webUrl.startsWith("https://"))
            ) {
                detectedWebUrl = webUrl
            }
        }
        return tryResolveIfComplete()
    }

    fun onScreenshotReceived(hasBitmap: Boolean): AssistantGuardDecision? {
        if (resolved) return null
        screenshotReceived = true
        hasValidScreenshot = hasBitmap
        return tryResolveIfComplete()
    }

    /**
     * Called when the short coordination window expires (e.g., if user turned off
     * "Use text from screen" so onHandleAssist never fires, or OS blocked screenshot).
     */
    fun resolveOnTimeout(): AssistantGuardDecision? {
        if (resolved) return null
        return finalizeDecision()
    }

    private fun tryResolveIfComplete(): AssistantGuardDecision? {
        if (assistReceived && screenshotReceived) {
            return finalizeDecision()
        }
        return null
    }

    private fun finalizeDecision(): AssistantGuardDecision {
        resolved = true

        // Layer 1: Refuse capture when device is locked
        if (isDeviceLocked) {
            return AssistantGuardDecision.Block(
                overlayReason = "Device Locked · Zero Image Saved",
                statusMessage = "Screen capture refused — device is locked"
            )
        }

        // Layer 2: 45+ sensitive Indian UPI/banking/password/2FA/privacy package blocklist
        if (SensitivePackageBlocklist.isBlocked(
                packageName = detectedPackageName,
                customAdded = customBlockedPackages,
                removedDefaults = removedDefaultBlockedPackages
            )
        ) {
            return AssistantGuardDecision.Block(
                overlayReason = "Sensitive App Protected",
                statusMessage = "Screen capture blocked for protected app: $detectedPackageName"
            )
        }

        // Layer 3: OS FLAG_SECURE / Assistant screenshot toggle check
        if (!screenshotReceived || !hasValidScreenshot) {
            return AssistantGuardDecision.Block(
                overlayReason = "FLAG_SECURE or Screenshot Off",
                statusMessage = "Screen capture blocked by FLAG_SECURE or OS Assistant screenshot setting"
            )
        }

        return AssistantGuardDecision.Allow(
            packageName = detectedPackageName,
            webUrl = detectedWebUrl
        )
    }
}
