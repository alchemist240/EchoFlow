package com.kshitijai.echoflow.security

/**
 * Hard-coded + user-editable foreground package blocklist protecting sensitive apps
 * (Indian UPI/banking, password managers, authenticators, incognito/work apps)
 * from accidental screen capture.
 */
object SensitivePackageBlocklist {

    val DEFAULT_PACKAGES: Set<String> = linkedSetOf(
        // Indian UPI & Payment Apps
        "com.google.android.apps.nbu.paisa.user", // Google Pay (India)
        "com.phonepe.app",                        // PhonePe
        "net.one97.paytm",                        // Paytm
        "in.org.npci.upiapp",                     // BHIM UPI
        "com.dreamplug.androidapp",               // CRED
        "com.mobikwik_new",                       // MobiKwik
        "in.amazon.mShop.android.shopping",       // Amazon Pay / Shopping checkout
        "com.whatsapp.w4b",                       // WhatsApp Business

        // Indian & Global Banking Apps
        "com.snapwork.hdfc",                      // HDFC Bank MobileBanking
        "com.hdfcbank.payzapp",                   // HDFC PayZapp
        "com.csam.icici.bank.imobile",            // ICICI iMobile Pay
        "com.sbi.lotusintouch",                   // SBI YONO
        "com.sbi.SBIFreedomPlus",                 // SBI YONO Lite
        "com.sbi.upi",                            // BHIM SBI Pay
        "com.enstage.wibmo.hdfc",                 // HDFC Secure / PayZapp Legacy
        "com.icicibank.pockets",                  // ICICI Pockets
        "com.axis.mobile",                        // Axis Mobile
        "com.msf.kbank.mobile",                   // Kotak Mobile Banking
        "com.kotak.bank.kotak811",                // Kotak811
        "com.bankofbaroda.mconnect",              // bob World
        "com.idfcfirstbank.optimus",              // IDFC FIRST Bank
        "com.indusind.indusmobile",               // IndusMobile
        "com.zerodha.kite3",                      // Zerodha Kite
        "com.nextbillion.groww",                  // Groww

        // Password Managers
        "com.x8bit.bitwarden",                    // Bitwarden
        "com.agilebits.onepassword",              // 1Password (legacy)
        "com.onepassword.android",                // 1Password 8
        "com.kunzisoft.keepass.free",             // KeePassDX
        "com.kunzisoft.keepass.pro",              // KeePassDX Pro
        "keepass2android.keepass2android",        // Keepass2Android
        "com.dashlane",                           // Dashlane
        "com.lastpass.lpandroid",                 // LastPass
        "com.proton.pass.android",                // Proton Pass
        "com.google.android.gms.credential.manager", // Google Password Manager

        // 2FA Authenticators
        "com.google.android.apps.authenticator2", // Google Authenticator
        "com.azure.authenticator",                // Microsoft Authenticator
        "com.authy.authy",                        // Twilio Authy
        "com.beemdevelopment.aegis",              // Aegis Authenticator
        "org.shadowice.flocke.andotp",            // andOTP
        "com.ente.auth",                          // Ente Auth
        "com.duosecurity.duomobile",              // Duo Mobile

        // Corporate / Work / Privacy Browsers / Sensitive Vaults
        "com.microsoft.teams",                    // Microsoft Teams
        "com.microsoft.office.outlook",           // Outlook Work
        "com.Slack",                              // Slack
        "com.microsoft.windowsintune.companyportal", // Intune Company Portal
        "com.google.android.apps.work.clouddpc",  // Android Enterprise DPC
        "org.mozilla.focus",                      // Firefox Focus (privacy browser)
        "com.torproject.torbrowser",              // Tor Browser
        "com.kshitijai.echoflow"                  // Never screenshot EchoFlow itself
    )

    fun effectiveBlocklist(
        customAdded: Set<String>,
        removedDefaults: Set<String>
    ): Set<String> {
        val result = LinkedHashSet<String>(DEFAULT_PACKAGES.size + customAdded.size)
        for (pkg in DEFAULT_PACKAGES) {
            if (pkg == "com.kshitijai.echoflow" || pkg !in removedDefaults) {
                result.add(pkg)
            }
        }
        for (pkg in customAdded) {
            val trimmed = pkg.trim()
            if (trimmed.isNotEmpty()) {
                result.add(trimmed)
            }
        }
        return result
    }

    fun isBlocked(
        packageName: String?,
        customAdded: Set<String> = emptySet(),
        removedDefaults: Set<String> = emptySet()
    ): Boolean {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty()) return false
        return pkg in effectiveBlocklist(customAdded, removedDefaults)
    }
}
