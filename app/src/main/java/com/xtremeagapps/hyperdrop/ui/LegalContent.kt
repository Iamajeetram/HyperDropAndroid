package com.xtremeagapps.hyperdrop.ui

object BrandConfig {
    const val APP_NAME = "HyperDrop"
    const val DEVELOPER_NAME = "Xtreme AG Apps"
    const val SUPPORT_EMAIL = "ajeetram3@gmail.com"
    const val LAST_UPDATED = "December 2026"
}

object LegalContent {

    val PRIVACY_POLICY: String = """
Privacy Policy — ${BrandConfig.APP_NAME}
Developed by ${BrandConfig.DEVELOPER_NAME}
Last Updated: ${BrandConfig.LAST_UPDATED}

1. Zero Cloud Collection (100% Local Transfers)
${BrandConfig.APP_NAME} is an offline, local peer-to-peer (P2P) file transfer application developed by ${BrandConfig.DEVELOPER_NAME}. All files, photos, videos, and metadata are transferred directly between your devices over your local Wi-Fi network or temporary local hotspot. We do NOT upload, store, inspect, sell, or transmit your files or personal data to any external server.

2. Permissions We Request & Why
• Nearby Wi-Fi Devices (Android 13+) / Location (Android 8–12): Required strictly by the Android operating system to create a temporary offline Local-Only Hotspot and discover nearby devices on your local network. We never track, store, or share your GPS location.
• Wi-Fi & Network State: Used to detect local IP addresses, check 5 GHz vs 2.4 GHz band quality, and alert you if an active VPN is slowing down local transfers.
• Notifications & Foreground Service (Data Sync): Keeps large multi-gigabyte file transfers running reliably in the background and shows live transfer progress.
• File Access (System File Picker): We only access the specific files you explicitly select to share. Received files are saved to your device's Downloads/HyperDrop folder.

3. Third-Party Services & Analytics
${BrandConfig.APP_NAME} does not include invasive third-party ad trackers or cloud telemetry for your transferred files.

4. Children's Privacy
${BrandConfig.APP_NAME} does not knowingly collect any personal information from children under 13 (or the applicable age of digital consent in your jurisdiction).

5. Security
Transfers stay strictly inside your local Wi-Fi or temporary WPA2/WPA3 hotspot, and every completed file is verified with a SHA-256 integrity checksum.

6. Changes to This Policy
${BrandConfig.DEVELOPER_NAME} may update this Privacy Policy from time to time. Updated versions will be reflected inside the app and on our official Play Store listing page.

7. Contact Us
If you have any questions about this Privacy Policy, please contact ${BrandConfig.DEVELOPER_NAME} at:
Email: ${BrandConfig.SUPPORT_EMAIL}
""".trimIndent()

    val TERMS_AND_CONDITIONS: String = """
Terms & Conditions — ${BrandConfig.APP_NAME}
Developed by ${BrandConfig.DEVELOPER_NAME}
Last Updated: ${BrandConfig.LAST_UPDATED}

1. Acceptance of Terms
By downloading, installing, or using ${BrandConfig.APP_NAME}, you agree to these Terms & Conditions. If you do not agree, please discontinue use of the application.

2. Permitted Use & User Responsibility
${BrandConfig.APP_NAME} is provided as a local file-transfer utility for personal and lawful business use. You are solely responsible for the files you send or receive. You agree NOT to use this app to distribute illegal, harmful, malware-infected, or unauthorized copyrighted material.

3. Local Network & Device Safety
File transfers occur over your local Wi-Fi network or offline hotspot. Only share your transfer URL, QR code, or hotspot credentials with trusted people and devices.

4. Intellectual Property
All branding, UI design, logos, and original source code of ${BrandConfig.APP_NAME} are the intellectual property of ${BrandConfig.DEVELOPER_NAME}, except for open-source libraries used under their respective licenses (Apache 2.0).

5. Disclaimer of Warranties
${BrandConfig.APP_NAME} is provided on an "AS IS" and "AS AVAILABLE" basis without warranties of any kind. While SHA-256 verification and auto-resume are built in for reliability, ${BrandConfig.DEVELOPER_NAME} is not liable for data loss caused by hardware failure, storage corruption, or interrupted device power. Always keep backups of critical files.

6. Limitation of Liability
To the maximum extent permitted by applicable law, ${BrandConfig.DEVELOPER_NAME} shall not be liable for any indirect, incidental, or consequential damages arising from use of the app.

7. Contact & Support
For questions, bug reports, or legal inquiries, contact ${BrandConfig.DEVELOPER_NAME}:
Email: ${BrandConfig.SUPPORT_EMAIL}
""".trimIndent()

    val OPEN_SOURCE_LICENSES: String = """
Open Source Attributions:
• Kotlin Standard Library & Coroutines — Apache License 2.0
• AndroidX & Jetpack Compose Material 3 — Apache License 2.0
• Ktor Server & Client (CIO) — Apache License 2.0
• ZXing Core (QR Code Generator) — Apache License 2.0
""".trimIndent()

    val HELP_FAQS: List<Pair<String, String>> = listOf(
        "Windows, macOS ya iPhone par bina app ke file kaise bhejein?" to
            "Web & Hotspot tab mein jayein. Agar dono devices same Wi-Fi par hain to seedha Web QR scan karein ya URL browser mein kholein. Agar Wi-Fi nahi hai to 'Offline Hotspot' on karein, pehle Wi-Fi QR scan karein aur phir Web QR kholein.",
        "Transfer speed slow kyu aa rahi hai?" to
            "Top banner mein check karein: agar VPN ON hai to use temporarily off karein. 2.4 GHz Wi-Fi par speed ~10 MB/s tak limited hoti hai — full 50–100 MB/s speed ke liye 5 GHz Wi-Fi ya Offline Hotspot use karein.",
        "Received files phone mein kahan save hoti hain?" to
            "Saari received files original quality aur timestamp ke saath internal storage ke Downloads/HyperDrop folder mein save hoti hain.",
        "Agar transfer beech mein disconnect ho jaye to kya hoga?" to
            "Large files 4 MB chunks mein jaati hain. Dobara Send dabane par HyperDrop automatically jahan ruka tha wahin se resume kar leta hai.",
        "Nearby Wi-Fi / Location permission kyu maangi jaati hai?" to
            "Android OS offline Local-Only Hotspot aur nearby device discovery ke liye yeh permission compulsory maangta hai. Xtreme AG Apps aapki location kabhi track ya save nahi karta."
    )
}
