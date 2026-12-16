package com.bmkf.tv

import com.bmkf.tv.data.update.AppUpdateManager
import com.bmkf.tv.data.update.RemoteReleaseInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AppUpdateManagerTest {

    @Test
    fun parseManifestJsonValidatesRemoteReleaseAndUnavailableState() {
        val noReleaseJson = """
            {"ok":true,"available":false,"appId":"com.bmkf.tv","versionCode":0,"versionName":"0.0.0"}
        """.trimIndent()
        assertNull(AppUpdateManager.parseManifestJson(noReleaseJson))

        val wrongAppJson = """
            {"ok":true,"available":true,"appId":"com.other.app","versionCode":25,"versionName":"4.0.0","apkUrl":"https://car.nguyendong.cv/api/bmkf-update?action=apk&v=25"}
        """.trimIndent()
        assertNull(AppUpdateManager.parseManifestJson(wrongAppJson))

        val validJson = """
            {
              "ok": true,
              "available": true,
              "appId": "com.bmkf.tv",
              "versionCode": 21,
              "versionName": "3.6.1",
              "sha256": "E3B0C44298FC1C149AFBF4C8996FB92427AE41E4649B934CA495991B7852B855",
              "sizeBytes": 4096000,
              "minSupportedVersionCode": 18,
              "forceUpdate": false,
              "releaseNotes": "Tự động cập nhật OTA từ xa",
              "apkUrl": "https://car.nguyendong.cv/api/bmkf-update?action=apk&v=21",
              "fallbackApkUrl": "https://carhub-vf5.pages.dev/api/bmkf-update?action=apk&v=21"
            }
        """.trimIndent()

        val parsed = AppUpdateManager.parseManifestJson(validJson)
        assertNotNull(parsed)
        assertEquals(21, parsed!!.versionCode)
        assertEquals("3.6.1", parsed.versionName)
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", parsed.sha256)
        assertEquals(4096000L, parsed.sizeBytes)
        assertEquals("3.9 MB", parsed.formattedSizeMb())
    }

    @Test
    fun evaluateReleaseHandlesAutoSkipManualAndMandatoryRules() {
        val release = RemoteReleaseInfo(
            appId = "com.bmkf.tv",
            versionCode = 21,
            versionName = "3.6.1",
            apkUrl = "https://car.nguyendong.cv/api/bmkf-update?action=apk&v=21",
            minSupportedVersionCode = 15,
            forceUpdate = false
        )

        // Already up-to-date
        val same = AppUpdateManager.evaluateRelease(21, release, autoUpdateEnabled = true, skippedVersionCode = 0, manual = false)
        assertFalse(same.hasNewerVersion)
        assertFalse(same.shouldPromptAndAutoDownload)

        // Normal startup auto-update
        val auto = AppUpdateManager.evaluateRelease(20, release, autoUpdateEnabled = true, skippedVersionCode = 0, manual = false)
        assertTrue(auto.hasNewerVersion)
        assertTrue(auto.shouldPromptAndAutoDownload)
        assertFalse(auto.isMandatory)

        // Skipped version suppressed on startup, but still triggered on manual check
        val skipped = AppUpdateManager.evaluateRelease(20, release, autoUpdateEnabled = true, skippedVersionCode = 21, manual = false)
        assertTrue(skipped.hasNewerVersion)
        assertFalse(skipped.shouldPromptAndAutoDownload)

        val manual = AppUpdateManager.evaluateRelease(20, release, autoUpdateEnabled = false, skippedVersionCode = 21, manual = true)
        assertTrue(manual.hasNewerVersion)
        assertTrue(manual.shouldPromptAndAutoDownload)

        // Mandatory update overrides skip and autoUpdate=false
        val forced = AppUpdateManager.evaluateRelease(
            currentVersionCode = 14,
            remote = release,
            autoUpdateEnabled = false,
            skippedVersionCode = 21,
            manual = false
        )
        assertTrue(forced.isMandatory)
        assertTrue(forced.shouldPromptAndAutoDownload)
    }

    @Test
    fun isValidDownloadedApkVerifiesZipHeaderSizeAndSha256Integrity() {
        val tempDir = Files.createTempDirectory("bmkf_ota_test").toFile()
        try {
            // 1. Corrupt HTML error page disguised as .apk -> rejected
            val htmlFile = File(tempDir, "bad.apk").apply {
                writeBytes(("<html>502 Bad Gateway</html>" + "x".repeat(120_000)).toByteArray())
            }
            assertFalse(AppUpdateManager.isValidDownloadedApk(htmlFile, ""))

            // 2. Valid ZIP/APK header + >100 KB payload + exact SHA-256 -> accepted
            val validPayload = ByteArray(140_000) { idx ->
                when (idx) {
                    0 -> 0x50.toByte() // 'P'
                    1 -> 0x4B.toByte() // 'K'
                    2 -> 0x03.toByte()
                    3 -> 0x04.toByte()
                    else -> (idx % 251).toByte()
                }
            }
            val validApk = File(tempDir, "valid.apk").apply { writeBytes(validPayload) }
            val expectedSha = AppUpdateManager.computeSha256Hex(validApk)
            assertEquals(64, expectedSha.length)
            assertTrue(AppUpdateManager.isValidDownloadedApk(validApk, expectedSha))

            // 3. Tampered / mismatched SHA-256 -> rejected!
            val wrongSha = "0".repeat(64)
            assertFalse(AppUpdateManager.isValidDownloadedApk(validApk, wrongSha))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
