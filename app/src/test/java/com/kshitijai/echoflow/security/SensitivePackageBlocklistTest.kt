package com.kshitijai.echoflow.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitivePackageBlocklistTest {

    @Test
    fun blocksIndianUpiBankingPasswordAndAuthenticatorDefaults() {
        assertTrue(SensitivePackageBlocklist.isBlocked("com.google.android.apps.nbu.paisa.user"))
        assertTrue(SensitivePackageBlocklist.isBlocked("com.phonepe.app"))
        assertTrue(SensitivePackageBlocklist.isBlocked("net.one97.paytm"))
        assertTrue(SensitivePackageBlocklist.isBlocked("in.org.npci.upiapp"))
        assertTrue(SensitivePackageBlocklist.isBlocked("com.snapwork.hdfc"))
        assertTrue(SensitivePackageBlocklist.isBlocked("com.x8bit.bitwarden"))
        assertTrue(SensitivePackageBlocklist.isBlocked("com.google.android.apps.authenticator2"))
        assertTrue(SensitivePackageBlocklist.isBlocked("com.kshitijai.echoflow"))
    }

    @Test
    fun allowsNormalAppsAndRespectsCustomOverrides() {
        assertFalse(SensitivePackageBlocklist.isBlocked("com.android.chrome"))
        assertFalse(SensitivePackageBlocklist.isBlocked(null))
        assertFalse(SensitivePackageBlocklist.isBlocked(""))

        assertTrue(
            SensitivePackageBlocklist.isBlocked(
                packageName = "com.custom.privateapp",
                customAdded = setOf("com.custom.privateapp")
            )
        )
        assertFalse(
            SensitivePackageBlocklist.isBlocked(
                packageName = "com.Slack",
                removedDefaults = setOf("com.Slack")
            )
        )
        // EchoFlow itself remains permanently protected even if listed in removedDefaults
        assertTrue(
            SensitivePackageBlocklist.isBlocked(
                packageName = "com.kshitijai.echoflow",
                removedDefaults = setOf("com.kshitijai.echoflow")
            )
        )
    }
}
