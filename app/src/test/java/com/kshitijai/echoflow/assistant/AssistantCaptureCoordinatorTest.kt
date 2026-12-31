package com.kshitijai.echoflow.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantCaptureCoordinatorTest {

    @Test
    fun allowsNormalAppRegardlessOfAssistAndScreenshotCallbackOrder() {
        // Order A: assist arrives first, then screenshot
        val coordA = AssistantCaptureCoordinator(
            isDeviceLocked = false,
            customBlockedPackages = emptySet(),
            removedDefaultBlockedPackages = emptySet()
        )
        assertNull(coordA.onAssistReceived("com.android.chrome", "https://example.com/article"))
        val decA = coordA.onScreenshotReceived(hasBitmap = true)
        assertTrue(decA is AssistantGuardDecision.Allow)
        assertEquals("com.android.chrome", (decA as AssistantGuardDecision.Allow).packageName)
        assertEquals("https://example.com/article", decA.webUrl)

        // Order B: screenshot arrives first, then assist
        val coordB = AssistantCaptureCoordinator(
            isDeviceLocked = false,
            customBlockedPackages = emptySet(),
            removedDefaultBlockedPackages = emptySet()
        )
        assertNull(coordB.onScreenshotReceived(hasBitmap = true))
        val decB = coordB.onAssistReceived("com.android.chrome", "https://example.com/news")
        assertTrue(decB is AssistantGuardDecision.Allow)
        assertEquals("https://example.com/news", (decB as AssistantGuardDecision.Allow).webUrl)
    }

    @Test
    fun blocksGooglePayAndBankingAppsEvenWhenBitmapArrived() {
        val coord = AssistantCaptureCoordinator(
            isDeviceLocked = false,
            customBlockedPackages = emptySet(),
            removedDefaultBlockedPackages = emptySet()
        )
        assertNull(coord.onScreenshotReceived(hasBitmap = true))
        val decision = coord.onAssistReceived("com.google.android.apps.nbu.paisa.user", null)
        assertTrue(decision is AssistantGuardDecision.Block)
        assertTrue((decision as AssistantGuardDecision.Block).statusMessage.contains("paisa"))
    }

    @Test
    fun blocksWhenDeviceLockedOrScreenshotNullFlagSecure() {
        val lockedCoord = AssistantCaptureCoordinator(
            isDeviceLocked = true,
            customBlockedPackages = emptySet(),
            removedDefaultBlockedPackages = emptySet()
        )
        lockedCoord.onAssistReceived("com.android.chrome", null)
        val lockedDec = lockedCoord.onScreenshotReceived(hasBitmap = true)
        assertTrue(lockedDec is AssistantGuardDecision.Block)

        val secureCoord = AssistantCaptureCoordinator(
            isDeviceLocked = false,
            customBlockedPackages = emptySet(),
            removedDefaultBlockedPackages = emptySet()
        )
        secureCoord.onAssistReceived("com.android.chrome", null)
        val secureDec = secureCoord.onScreenshotReceived(hasBitmap = false)
        assertTrue(secureDec is AssistantGuardDecision.Block)
    }

    @Test
    fun resolvesCleanlyOnTimeoutWhenAssistStructureIsDisabledByUser() {
        val coord = AssistantCaptureCoordinator(
            isDeviceLocked = false,
            customBlockedPackages = emptySet(),
            removedDefaultBlockedPackages = emptySet()
        )
        assertNull(coord.onScreenshotReceived(hasBitmap = true))
        val timeoutDec = coord.resolveOnTimeout()
        assertTrue(timeoutDec is AssistantGuardDecision.Allow)
        assertNull((timeoutDec as AssistantGuardDecision.Allow).packageName)
    }
}
