package com.bmkf.tv.data.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import com.bmkf.tv.BuildConfig
import com.bmkf.tv.data.network.HttpClient
import com.bmkf.tv.data.storage.LocalStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@Immutable
data class RemoteReleaseInfo(
    val appId: String,
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val fallbackApkUrl: String = "",
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val minSupportedVersionCode: Int = 1,
    val forceUpdate: Boolean = false,
    val releaseNotes: String = "",
    val publishedAt: String = ""
) {
    fun isMandatoryFor(currentVersionCode: Int): Boolean =
        forceUpdate || currentVersionCode < minSupportedVersionCode

    fun formattedSizeMb(): String {
        if (sizeBytes <= 0L) return "3.9 MB"
        val mb = sizeBytes.toDouble() / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }
}

@Immutable
data class UpdateDecision(
    val hasNewerVersion: Boolean,
    val shouldPromptAndAutoDownload: Boolean,
    val isMandatory: Boolean
)

@Immutable
sealed interface OtaPhase {
    data object Idle : OtaPhase
    data object Checking : OtaPhase
    data class Available(val release: RemoteReleaseInfo) : OtaPhase
    data class Downloading(
        val release: RemoteReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val percent: Int
    ) : OtaPhase
    data class ReadyToInstall(
        val release: RemoteReleaseInfo,
        val apkFilePath: String,
        val needsUnknownSourcesPermission: Boolean = false
    ) : OtaPhase
    data class UpToDate(
        val versionName: String,
        val versionCode: Int
    ) : OtaPhase
    data class Failed(
        val release: RemoteReleaseInfo?,
        val message: String
    ) : OtaPhase
}

/**
 * Self-contained Remote OTA Update Engine for BMKF TV (`com.bmkf.tv`).
 *
 * - Auto-scans Cloudflare Global Edge (`https://car.nguyendong.cv/api/bmkf-update` +
 *   `https://carhub-vf5.pages.dev/api/bmkf-update`) on startup and periodic resume.
 * - Streams APK to `cacheDir/ota_updates/`, verifies SHA-256 integrity before installation,
 *   handles Android 8+ `REQUEST_INSTALL_PACKAGES` permission with automatic `onResume` continuation,
 *   and cleans up older downloaded APKs automatically after upgrade.
 */
class AppUpdateManager(
    context: Context,
    private val storage: LocalStorage
) {
    private val appContext = context.applicationContext
    private val otaDir = File(appContext.cacheDir, "ota_updates")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val checkInFlight = AtomicBoolean(false)
    private val downloadInFlight = AtomicBoolean(false)

    @Volatile
    private var hostActivityRef: WeakReference<Activity>? = null

    @Volatile
    private var awaitingPermissionResume = false

    @Volatile
    private var lastAutoCheckEpochMs = System.currentTimeMillis()

    private val _phase = MutableStateFlow<OtaPhase>(OtaPhase.Idle)
    val phase: StateFlow<OtaPhase> = _phase.asStateFlow()

    private val _availableRelease = MutableStateFlow<RemoteReleaseInfo?>(null)
    val availableRelease: StateFlow<RemoteReleaseInfo?> = _availableRelease.asStateFlow()

    private val _dialogVisible = MutableStateFlow(false)
    val dialogVisible: StateFlow<Boolean> = _dialogVisible.asStateFlow()

    init {
        scope.launch { cleanupStaleApks(BuildConfig.VERSION_CODE) }
    }

    fun attachActivity(activity: Activity) {
        hostActivityRef = WeakReference(activity)
    }

    fun detachActivity(activity: Activity) {
        val current = hostActivityRef?.get()
        if (current === activity) {
            hostActivityRef = null
        }
    }

    fun onActivityResumed(activity: Activity) {
        hostActivityRef = WeakReference(activity)
        val curPhase = _phase.value
        if (curPhase is OtaPhase.ReadyToInstall) {
            val canInstall = canInstallPackages(activity)
            if (curPhase.needsUnknownSourcesPermission && canInstall) {
                _phase.value = curPhase.copy(needsUnknownSourcesPermission = false)
            }
            if (awaitingPermissionResume && canInstall) {
                awaitingPermissionResume = false
                launchSystemPackageInstaller(activity, File(curPhase.apkFilePath))
                return
            }
        }

        val now = System.currentTimeMillis()
        if (now - lastAutoCheckEpochMs >= AUTO_RECHECK_INTERVAL_MS) {
            checkForUpdate(manual = false)
        }
    }

    fun dismissDialog() {
        val rel = _availableRelease.value
        if (rel != null && rel.isMandatoryFor(BuildConfig.VERSION_CODE)) return
        _dialogVisible.value = false
    }

    fun showDialogIfAvailable() {
        if (_availableRelease.value != null) {
            _dialogVisible.value = true
        }
    }

    fun skipVersionForNow(versionCode: Int) {
        val rel = _availableRelease.value
        if (rel != null && rel.isMandatoryFor(BuildConfig.VERSION_CODE)) return
        storage.updateSettings { it.copy(skippedUpdateVersionCode = versionCode) }
        _dialogVisible.value = false
    }

    fun checkForUpdate(manual: Boolean = false) {
        if (!checkInFlight.compareAndSet(false, true)) return
        if (!manual) {
            lastAutoCheckEpochMs = System.currentTimeMillis()
        } else {
            _phase.value = OtaPhase.Checking
        }

        scope.launch {
            try {
                val rawJson = fetchManifestWithFailover()
                if (rawJson == null) {
                    if (manual) {
                        _phase.value = OtaPhase.Failed(
                            release = _availableRelease.value,
                            message = "Không thể kết nối máy chủ cập nhật. Vui lòng kiểm tra Wi-Fi."
                        )
                    }
                    return@launch
                }

                val remote = parseManifestJson(rawJson)
                val settings = storage.settings.value

                if (remote == null) {
                    _availableRelease.value = null
                    if (manual) {
                        _phase.value = OtaPhase.UpToDate(
                            versionName = BuildConfig.VERSION_NAME,
                            versionCode = BuildConfig.VERSION_CODE
                        )
                    }
                    return@launch
                }

                val decision = evaluateRelease(
                    currentVersionCode = BuildConfig.VERSION_CODE,
                    remote = remote,
                    autoUpdateEnabled = settings.autoUpdateApp,
                    skippedVersionCode = settings.skippedUpdateVersionCode,
                    manual = manual
                )

                if (!decision.hasNewerVersion) {
                    _availableRelease.value = null
                    if (manual) {
                        _phase.value = OtaPhase.UpToDate(
                            versionName = BuildConfig.VERSION_NAME,
                            versionCode = BuildConfig.VERSION_CODE
                        )
                    } else if (_phase.value is OtaPhase.Checking) {
                        _phase.value = OtaPhase.Idle
                    }
                    return@launch
                }

                _availableRelease.value = remote
                if (!decision.shouldPromptAndAutoDownload) {
                    _phase.value = OtaPhase.Available(remote)
                    return@launch
                }

                _phase.value = OtaPhase.Available(remote)
                _dialogVisible.value = true
                startDownloadAndAutoInstall(remote)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (manual) {
                    _phase.value = OtaPhase.Failed(
                        release = _availableRelease.value,
                        message = t.message ?: "Lỗi kiểm tra cập nhật."
                    )
                }
            } finally {
                checkInFlight.set(false)
            }
        }
    }

    fun startDownloadAndAutoInstall(release: RemoteReleaseInfo) {
        if (!downloadInFlight.compareAndSet(false, true)) {
            _dialogVisible.value = true
            return
        }
        _dialogVisible.value = true

        scope.launch {
            try {
                if (!otaDir.exists()) otaDir.mkdirs()
                val finalApk = File(otaDir, "BMKF-TV-v${release.versionCode}.apk")

                // Instant reuse if already downloaded & verified on disk
                if (finalApk.exists() && isValidDownloadedApk(finalApk, release.sha256)) {
                    onApkReady(release, finalApk, autoLaunchInstaller = true)
                    return@launch
                }

                val candidateUrls = listOfNotNull(
                    release.apkUrl.takeIf { it.startsWith("https://") || it.startsWith("http://") },
                    release.fallbackApkUrl.takeIf {
                        (it.startsWith("https://") || it.startsWith("http://")) && it != release.apkUrl
                    }
                )

                if (candidateUrls.isEmpty()) {
                    _phase.value = OtaPhase.Failed(release, "Đường dẫn tải APK không hợp lệ.")
                    return@launch
                }

                var lastError = "Tải bản cập nhật thất bại."
                for (url in candidateUrls) {
                    val tmpFile = File(otaDir, "download_v${release.versionCode}.apk.tmp")
                    val downloadedOk = runCatching {
                        downloadFileStreaming(url, tmpFile, release)
                    }.onFailure { err ->
                        lastError = err.message ?: "Mất kết nối khi tải bản cập nhật."
                    }.getOrDefault(false)

                    if (downloadedOk && isValidDownloadedApk(tmpFile, release.sha256)) {
                        if (finalApk.exists()) finalApk.delete()
                        val moved = tmpFile.renameTo(finalApk)
                        val readyFile = if (moved) finalApk else tmpFile
                        onApkReady(release, readyFile, autoLaunchInstaller = true)
                        return@launch
                    } else {
                        if (downloadedOk) {
                            lastError = "Chữ ký SHA-256 của file tải về không khớp, đã chặn cài đặt để bảo vệ TV."
                        }
                        runCatching { tmpFile.delete() }
                    }
                }

                _phase.value = OtaPhase.Failed(release, lastError)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _phase.value = OtaPhase.Failed(
                    release = release,
                    message = t.message ?: "Lỗi tải gói cập nhật."
                )
            } finally {
                downloadInFlight.set(false)
            }
        }
    }

    fun installReadyUpdateNow() {
        val cur = _phase.value
        if (cur !is OtaPhase.ReadyToInstall) {
            val rel = _availableRelease.value ?: return
            startDownloadAndAutoInstall(rel)
            return
        }
        val activity = hostActivityRef?.get()
        val targetCtx: Context = activity ?: appContext
        if (!canInstallPackages(targetCtx)) {
            awaitingPermissionResume = true
            _phase.value = cur.copy(needsUnknownSourcesPermission = true)
            openUnknownSourcesSettings(targetCtx)
        } else {
            awaitingPermissionResume = false
            _phase.value = cur.copy(needsUnknownSourcesPermission = false)
            launchSystemPackageInstaller(targetCtx, File(cur.apkFilePath))
        }
    }

    private suspend fun onApkReady(
        release: RemoteReleaseInfo,
        apkFile: File,
        autoLaunchInstaller: Boolean
    ) {
        val activity = hostActivityRef?.get()
        val ctx: Context = activity ?: appContext
        val needsPerm = !canInstallPackages(ctx)
        _phase.value = OtaPhase.ReadyToInstall(
            release = release,
            apkFilePath = apkFile.absolutePath,
            needsUnknownSourcesPermission = needsPerm
        )
        _dialogVisible.value = true

        // When install permission is already allowed, automatically open the TV updater screen!
        if (autoLaunchInstaller && !needsPerm && activity != null) {
            withContext(Dispatchers.Main) {
                launchSystemPackageInstaller(activity, apkFile)
            }
        }
    }

    private fun downloadFileStreaming(
        url: String,
        destFile: File,
        release: RemoteReleaseInfo
    ): Boolean {
        val client = HttpClient.okHttp.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()

        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Máy chủ trả mã HTTP ${resp.code}")
            }
            val body = resp.body ?: throw IllegalStateException("Gói tải về rỗng")
            val total = body.contentLength().takeIf { it > 0L } ?: release.sizeBytes.coerceAtLeast(1L)

            _phase.value = OtaPhase.Downloading(
                release = release,
                downloadedBytes = 0L,
                totalBytes = total,
                percent = 0
            )

            var downloaded = 0L
            var lastPercent = -1
            var lastEmitMs = 0L

            body.byteStream().use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val pct = if (total > 0L) {
                            ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                        } else 0
                        val now = System.currentTimeMillis()
                        if (pct != lastPercent && (now - lastEmitMs >= 110L || pct == 100)) {
                            lastPercent = pct
                            lastEmitMs = now
                            _phase.value = OtaPhase.Downloading(
                                release = release,
                                downloadedBytes = downloaded,
                                totalBytes = maxOf(total, downloaded),
                                percent = pct
                            )
                        }
                    }
                    output.flush()
                }
            }
            return downloaded >= MIN_VALID_APK_BYTES
        }
    }

    private fun fetchManifestWithFailover(): String? {
        val ts = System.currentTimeMillis() / 1000L
        val client = HttpClient.okHttp.newBuilder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(9, TimeUnit.SECONDS)
            .build()

        for (base in listOf(PRIMARY_OTA_MANIFEST_URL, FALLBACK_OTA_MANIFEST_URL)) {
            val body = runCatching {
                val req = Request.Builder()
                    .url("$base?_=$ts")
                    .header("Cache-Control", "no-cache")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            }.getOrNull()
            if (!body.isNullOrBlank() && body.contains("\"ok\"")) {
                return body
            }
        }
        return null
    }

    private fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(true)
        } else {
            true
        }
    }

    private fun openUnknownSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val pkgUri = Uri.parse("package:${context.packageName}")
        val candidates = listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkgUri),
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
            Intent(Settings.ACTION_SECURITY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in candidates) {
            val ok = runCatching {
                if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return
        }
    }

    private fun launchSystemPackageInstaller(context: Context, apkFile: File) {
        if (!apkFile.exists()) return
        val apkUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
        } else {
            runCatching { apkFile.setReadable(true, false) }
            Uri.fromFile(apkFile)
        }

        val baseFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK

        @Suppress("DEPRECATION")
        val candidates = listOf(
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, APK_MIME_TYPE)
                addFlags(baseFlags)
            },
            Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = apkUri
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
                putExtra(Intent.EXTRA_RETURN_RESULT, false)
                addFlags(baseFlags)
            }
        )

        for (intent in candidates) {
            val launched = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (launched) return
        }
    }

    private fun cleanupStaleApks(currentVersionCode: Int) {
        if (!otaDir.exists()) return
        val versionRegex = Regex("""BMKF-TV-v(\d+)\.apk""")
        otaDir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".tmp")) {
                runCatching { file.delete() }
            } else {
                val code = versionRegex.find(file.name)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (code == null || code <= currentVersionCode) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    companion object {
        const val PRIMARY_OTA_MANIFEST_URL = "https://car.nguyendong.cv/api/bmkf-update"
        const val FALLBACK_OTA_MANIFEST_URL = "https://carhub-vf5.pages.dev/api/bmkf-update"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val MIN_VALID_APK_BYTES = 100_000L
        private const val AUTO_RECHECK_INTERVAL_MS = 30L * 60L * 1000L

        internal fun parseManifestJson(
            rawJson: String,
            expectedAppId: String = "com.bmkf.tv"
        ): RemoteReleaseInfo? {
            val root = runCatching { HttpClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return null
            val ok = root["ok"]?.jsonPrimitive?.booleanOrNull ?: true
            if (!ok) return null
            val available = root["available"]?.jsonPrimitive?.booleanOrNull ?: true
            if (!available) return null

            val appId = root["appId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { expectedAppId }
            if (!appId.equals(expectedAppId, ignoreCase = true)) return null

            val versionCode = root["versionCode"]?.jsonPrimitive?.intOrNull ?: 0
            if (versionCode <= 0) return null

            val versionName = root["versionName"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                .ifBlank { "v$versionCode" }
            val apkUrl = root["apkUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (!apkUrl.startsWith("https://") && !apkUrl.startsWith("http://")) return null

            val fallbackApkUrl = root["fallbackApkUrl"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val sha256 = root["sha256"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty()
            val sizeBytes = root["sizeBytes"]?.jsonPrimitive?.longOrNull ?: 0L
            val minSupported = root["minSupportedVersionCode"]?.jsonPrimitive?.intOrNull ?: 1
            val forceUpdate = root["forceUpdate"]?.jsonPrimitive?.booleanOrNull ?: false
            val releaseNotes = root["releaseNotes"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val publishedAt = root["publishedAt"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

            return RemoteReleaseInfo(
                appId = appId,
                versionCode = versionCode,
                versionName = versionName,
                apkUrl = apkUrl,
                fallbackApkUrl = fallbackApkUrl,
                sha256 = sha256,
                sizeBytes = sizeBytes,
                minSupportedVersionCode = minSupported,
                forceUpdate = forceUpdate,
                releaseNotes = releaseNotes,
                publishedAt = publishedAt
            )
        }

        internal fun evaluateRelease(
            currentVersionCode: Int,
            remote: RemoteReleaseInfo,
            autoUpdateEnabled: Boolean,
            skippedVersionCode: Int,
            manual: Boolean
        ): UpdateDecision {
            if (remote.versionCode <= currentVersionCode) {
                return UpdateDecision(
                    hasNewerVersion = false,
                    shouldPromptAndAutoDownload = false,
                    isMandatory = false
                )
            }
            val mandatory = remote.isMandatoryFor(currentVersionCode)
            val shouldPrompt = when {
                manual -> true
                mandatory -> true
                !autoUpdateEnabled -> false
                skippedVersionCode >= remote.versionCode -> false
                else -> true
            }
            return UpdateDecision(
                hasNewerVersion = true,
                shouldPromptAndAutoDownload = shouldPrompt,
                isMandatory = mandatory
            )
        }

        internal fun computeSha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        internal fun isValidDownloadedApk(file: File, expectedSha256: String): Boolean {
            if (!file.exists() || file.length() < MIN_VALID_APK_BYTES) return false
            // Check ZIP/APK magic header ('PK\x03\x04')
            val hasZipMagic = runCatching {
                file.inputStream().use { inp ->
                    val hdr = ByteArray(4)
                    inp.read(hdr) == 4 &&
                        hdr[0] == 0x50.toByte() &&
                        hdr[1] == 0x4B.toByte() &&
                        hdr[2] == 0x03.toByte() &&
                        hdr[3] == 0x04.toByte()
                }
            }.getOrDefault(false)
            if (!hasZipMagic) return false

            val cleanExpected = expectedSha256.trim().lowercase()
            if (cleanExpected.length == 64 && cleanExpected.all { it in '0'..'9' || it in 'a'..'f' }) {
                val actual = runCatching { computeSha256Hex(file) }.getOrDefault("")
                if (actual != cleanExpected) return false
            }
            return true
        }
    }
}
