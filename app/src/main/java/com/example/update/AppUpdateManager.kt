package com.example.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.example.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.text.RegexOption

data class GitHubRelease(
    val tagName: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val apkName: String?,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long,
    val isPrerelease: Boolean = false
) {
    val normalizedVersion: String
        get() = AppUpdateManager.normalizeVersionLabel(tagName)

    val effectiveVersion: String
        get() = AppUpdateManager.effectiveVersion(this)
}

sealed interface UpdateErrorKind {
    data object InvalidRepo : UpdateErrorKind
    data object RepoNotFound : UpdateErrorKind
    data object NoReleases : UpdateErrorKind
    data object NoApkAsset : UpdateErrorKind
    data object RateLimit : UpdateErrorKind
    data object Network : UpdateErrorKind
    data object Download : UpdateErrorKind
    data object SignatureMismatch : UpdateErrorKind
    data object InsufficientSpace : UpdateErrorKind
    data object Installer : UpdateErrorKind
}

class SignatureMismatchException(message: String) : SecurityException(message)
class InsufficientSpaceException(message: String) : IllegalStateException(message)
class HttpStatusException(val code: Int, val host: String) : IllegalStateException("HTTP $code ($host)")

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val release: GitHubRelease) : UpdateCheckResult
    data class UpToDate(val currentVersion: String) : UpdateCheckResult
    data class Error(val kind: UpdateErrorKind, val detail: String? = null) : UpdateCheckResult
}

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data class UpToDate(val version: String) : UpdateUiState
    data class UpdateAvailable(val release: GitHubRelease) : UpdateUiState
    data class Downloading(
        val release: GitHubRelease,
        val bytesRead: Long,
        val totalBytes: Long
    ) : UpdateUiState {
        val progress: Float
            get() = if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else -1f
    }

    data class NeedsInstallPermission(val release: GitHubRelease, val apkPath: String) : UpdateUiState
    data class ReadyToInstall(val release: GitHubRelease, val apkPath: String) : UpdateUiState
    data class Error(
        val kind: UpdateErrorKind,
        val lastRelease: GitHubRelease? = null,
        val detail: String? = null
    ) : UpdateUiState
}

object AppUpdateManager {
    private const val TAG = "IronVowUpdater"

    const val DEFAULT_REPO_SLUG = "ShenFRusH/MOG"
    private const val LEGACY_REPO_SLUG = "ShenFRusH/Dangeon"

    private const val PREFS_NAME = "ironvow_updater"
    private const val KEY_REPO_SLUG = "github_repo_slug"
    private const val UPDATES_DIR_NAME = "updates"
    private const val APK_FILE_NAME = "ironvow-update.apk"
    private const val PART_FILE_NAME = "ironvow-update.apk.part"

    private const val MAX_APK_BYTES = 180L * 1024L * 1024L
    private const val MIN_APK_BYTES = 1024L
    private const val FREE_SPACE_MARGIN_BYTES = 24L * 1024L * 1024L
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 25_000
    private const val USER_AGENT = "IronVow-Android-Updater/2.0"

    private val REPO_SLUG_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
    private val VERSION_PART_REGEX = Regex("\\d+")
    private val BUILD_NUMBER_REGEX = Regex("#(\\d+)")
    private val RELEASE_CERT_SHA256_REGEX = Regex(
        "SHA-256:\\s*([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){31}|[0-9A-Fa-f]{64})"
    )
    private val ATOM_ENTRY_REGEX = Regex("<entry\\b[^>]*>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL)
    private val ATOM_TITLE_REGEX = Regex("<title\\b[^>]*>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
    private val ATOM_LINK_HREF_REGEX = Regex("<link\\b[^>]*\\bhref=[\"']([^\"']+)[\"'][^>]*>")
    private val ATOM_CONTENT_REGEX = Regex("<content\\b[^>]*>(.*?)</content>", RegexOption.DOT_MATCHES_ALL)
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val HTML_APK_HREF_REGEX = Regex(
        "href=[\"']([^\"']*?/releases/download/[^\"']+\\.apk)[\"']",
        RegexOption.IGNORE_CASE
    )

    fun loadRepoSlug(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_REPO_SLUG, null)?.takeIf { it.isNotBlank() }
        if (saved == null || saved.equals(LEGACY_REPO_SLUG, ignoreCase = true)) {
            if (saved != null) {
                prefs.edit().putString(KEY_REPO_SLUG, DEFAULT_REPO_SLUG).apply()
            }
            return DEFAULT_REPO_SLUG
        }
        return saved
    }

    fun saveRepoSlug(context: Context, slug: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_REPO_SLUG, slug).apply()
    }

    fun cleanupUpdateCache(context: Context) {
        try {
            val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME)
            if (updatesDir.exists() && updatesDir.isDirectory) {
                updatesDir.listFiles()?.forEach { file ->
                    if (file.isFile && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
                        file.delete()
                    }
                }
            }
        } catch (_: Exception) {
            // Non-critical cache cleanup
        }
    }

    /**
     * Accepts "owner/repo" or full GitHub URLs like "https://github.com/owner/repo(.git)/".
     * Returns normalized "owner/repo" or null if invalid.
     */
    fun normalizeRepoSlug(raw: String): String? {
        var cleaned = raw.trim()
        if (cleaned.isEmpty()) return null
        cleaned = cleaned
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .trim('/')
        if (cleaned.endsWith(".git")) {
            cleaned = cleaned.removeSuffix(".git")
        }
        val parts = cleaned.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val slug = "${parts[0]}/${parts[1]}"
        return if (REPO_SLUG_REGEX.matches(slug)) slug else null
    }

    fun normalizeVersionLabel(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").trim()

    /**
     * Returns the comparable version string for a release. If the tag itself has no numeric
     * segments (e.g. a legacy "latest-debug" tag), falls back to extracting "#<build>" from title.
     */
    fun effectiveVersion(release: GitHubRelease): String {
        val tagNorm = normalizeVersionLabel(release.tagName)
        if (VERSION_PART_REGEX.containsMatchIn(tagNorm)) return tagNorm
        val buildNum = BUILD_NUMBER_REGEX.find(release.title)?.groupValues?.getOrNull(1)
        if (!buildNum.isNullOrBlank()) return "1.0.$buildNum"
        return tagNorm
    }

    /**
     * Compares version strings numerically by segments (e.g. "v1.10.0" > "1.2").
     * Returns > 0 if candidate is newer than current, 0 if equal, < 0 if older.
     */
    fun compareVersions(candidate: String, current: String): Int {
        val candNorm = normalizeVersionLabel(candidate)
        val currNorm = normalizeVersionLabel(current)
        val candBase = candNorm.substringBefore('+')
        val currBase = currNorm.substringBefore('+')
        val candCore = candBase.substringBefore('-')
        val currCore = currBase.substringBefore('-')
        val candNums = VERSION_PART_REGEX.findAll(candCore).mapNotNull { it.value.toIntOrNull() }.toList()
        val currNums = VERSION_PART_REGEX.findAll(currCore).mapNotNull { it.value.toIntOrNull() }.toList()
        if (candNums.isEmpty() && currNums.isEmpty()) {
            return candNorm.compareTo(currNorm, ignoreCase = true)
        }
        if (candNums.isEmpty()) return -1
        if (currNums.isEmpty()) return 1
        val maxLen = maxOf(candNums.size, currNums.size)
        for (i in 0 until maxLen) {
            val a = candNums.getOrElse(i) { 0 }
            val b = currNums.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        val candPre = candBase.contains('-')
        val currPre = currBase.contains('-')
        return when {
            !candPre && currPre -> 1
            candPre && !currPre -> -1
            else -> 0
        }
    }

    fun isAllowedDownloadHost(host: String): Boolean {
        val h = host.trim().lowercase(Locale.US)
        if (h.isEmpty()) return false
        return h == "github.com" ||
            h.endsWith(".github.com") ||
            h == "githubusercontent.com" ||
            h.endsWith(".githubusercontent.com") ||
            h.endsWith(".s3.amazonaws.com") ||
            h.endsWith(".blob.core.windows.net")
    }

    fun parseReleaseJson(jsonBody: String): GitHubRelease? {
        return try {
            parseReleaseObject(JSONObject(jsonBody))
        } catch (_: Exception) {
            null
        }
    }

    fun parseLatestReleaseFromListJson(jsonBody: String): GitHubRelease? {
        return try {
            val arr = JSONArray(jsonBody)
            val list = ArrayList<GitHubRelease>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.optBoolean("draft", false)) continue
                parseReleaseObject(obj)?.let(list::add)
            }
            pickLatestRelease(list)
        } catch (_: Exception) {
            null
        }
    }

    fun parseLatestReleaseFromAtomXml(xmlBody: String, repoSlug: String): GitHubRelease? {
        val releases = mutableListOf<GitHubRelease>()
        for (match in ATOM_ENTRY_REGEX.findAll(xmlBody)) {
            val entryXml = match.groupValues.getOrNull(1) ?: continue
            val link = ATOM_LINK_HREF_REGEX.find(entryXml)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val decodedLink = decodeXmlEntities(link)
            val tag = decodedLink.substringAfter("/releases/tag/", "").substringBefore('?').trim()
            if (tag.isEmpty()) continue
            val rawTitle = ATOM_TITLE_REGEX.find(entryXml)?.groupValues?.getOrNull(1).orEmpty()
            val title = cleanAtomText(rawTitle).ifEmpty { tag }
            val rawContent = ATOM_CONTENT_REGEX.find(entryXml)?.groupValues?.getOrNull(1).orEmpty()
            val notes = cleanAtomText(rawContent)
            val htmlUrl = if (decodedLink.startsWith("https://")) {
                decodedLink
            } else {
                "https://github.com/$repoSlug/releases/tag/$tag"
            }
            releases.add(
                GitHubRelease(
                    tagName = tag,
                    title = title,
                    notes = notes,
                    htmlUrl = htmlUrl,
                    apkName = null,
                    apkDownloadUrl = null,
                    apkSizeBytes = 0L,
                    isPrerelease = true
                )
            )
        }
        return pickLatestRelease(releases)
    }

    fun parseApkAssetFromHtml(htmlBody: String): Pair<String, String>? {
        for (match in HTML_APK_HREF_REGEX.findAll(htmlBody)) {
            val rawHref = match.groupValues.getOrNull(1)?.trim() ?: continue
            val href = decodeXmlEntities(rawHref)
            val fullUrl = when {
                href.startsWith("https://") -> href
                href.startsWith("/") -> "https://github.com$href"
                else -> continue
            }
            val cleanUrl = fullUrl.substringBefore('?')
            val apkName = cleanUrl.substringAfterLast('/', "").trim()
            if (apkName.lowercase(Locale.US).endsWith(".apk")) {
                return apkName to cleanUrl
            }
        }
        return null
    }

    private fun pickLatestRelease(releases: List<GitHubRelease>): GitHubRelease? {
        var best: GitHubRelease? = null
        for (rel in releases) {
            val currentBest = best
            if (currentBest == null) {
                best = rel
            } else {
                val cmp = compareVersions(effectiveVersion(rel), effectiveVersion(currentBest))
                if (cmp > 0 || (cmp == 0 && !rel.isPrerelease && currentBest.isPrerelease)) {
                    best = rel
                }
            }
        }
        return best
    }

    private fun parseReleaseObject(obj: JSONObject): GitHubRelease? {
        val tag = obj.optString("tag_name").trim()
        if (tag.isEmpty()) return null
        val title = obj.optString("name").trim().ifEmpty { tag }
        val body = obj.optString("body").trim()
        val htmlUrl = obj.optString("html_url").trim()
        val isPrerelease = obj.optBoolean("prerelease", false)
        val assets = obj.optJSONArray("assets")

        var apkName: String? = null
        var apkUrl: String? = null
        var apkSize = 0L

        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").trim()
                val url = asset.optString("browser_download_url").trim()
                if (name.lowercase(Locale.US).endsWith(".apk") && url.startsWith("https://")) {
                    apkName = name
                    apkUrl = url
                    apkSize = asset.optLong("size", 0L).coerceAtLeast(0L)
                    break
                }
            }
        }

        return GitHubRelease(
            tagName = tag,
            title = title,
            notes = body,
            htmlUrl = htmlUrl,
            apkName = apkName,
            apkDownloadUrl = apkUrl,
            apkSizeBytes = apkSize,
            isPrerelease = isPrerelease
        )
    }

    private fun cleanAtomText(raw: String): String {
        val decodedOnce = decodeXmlEntities(raw)
        val stripped = HTML_TAG_REGEX.replace(decodedOnce, " ")
        return decodeXmlEntities(stripped)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun decodeXmlEntities(input: String): String {
        if (!input.contains('&')) return input
        return input
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 МБ"
        val mb = bytes / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f МБ", mb)
    }

    suspend fun checkLatestRelease(rawRepo: String, currentVersion: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            val slug = normalizeRepoSlug(rawRepo)
                ?: return@withContext UpdateCheckResult.Error(UpdateErrorKind.InvalidRepo)

            val apiAttempt = fetchLatestReleaseViaApi(slug)
            val resolvedReleaseResult = when (apiAttempt) {
                is ApiLookupResult.Found -> {
                    val rel = apiAttempt.release
                    if (!rel.apkDownloadUrl.isNullOrBlank()) {
                        ApiLookupResult.Found(rel)
                    } else {
                        val asset = fetchApkAssetViaWeb(slug, rel.tagName)
                        if (asset != null) {
                            ApiLookupResult.Found(rel.copy(apkName = asset.first, apkDownloadUrl = asset.second))
                        } else {
                            ApiLookupResult.Found(rel)
                        }
                    }
                }
                is ApiLookupResult.Empty,
                is ApiLookupResult.ShouldFallback -> {
                    val webAttempt = fetchLatestReleaseViaWeb(slug)
                    if (webAttempt is ApiLookupResult.Empty && apiAttempt is ApiLookupResult.Empty) {
                        ApiLookupResult.Empty
                    } else if (webAttempt is ApiLookupResult.Failure && apiAttempt is ApiLookupResult.ShouldFallback) {
                        // Preserve rate-limit error kind when API returned 403/429 and web fallback also failed
                        if (apiAttempt.isRateLimit) {
                            ApiLookupResult.Failure(UpdateErrorKind.RateLimit, apiAttempt.detail)
                        } else {
                            webAttempt
                        }
                    } else {
                        webAttempt
                    }
                }
                is ApiLookupResult.Failure -> apiAttempt
            }

            when (resolvedReleaseResult) {
                is ApiLookupResult.Found -> {
                    val release = resolvedReleaseResult.release
                    if (compareVersions(effectiveVersion(release), currentVersion) > 0) {
                        if (release.apkDownloadUrl.isNullOrBlank()) {
                            UpdateCheckResult.Error(
                                UpdateErrorKind.NoApkAsset,
                                "Релиз ${release.tagName} пока не содержит APK-файл"
                            )
                        } else {
                            UpdateCheckResult.UpdateAvailable(release)
                        }
                    } else {
                        UpdateCheckResult.UpToDate(currentVersion)
                    }
                }
                is ApiLookupResult.Empty -> UpdateCheckResult.Error(UpdateErrorKind.NoReleases)
                is ApiLookupResult.Failure -> UpdateCheckResult.Error(resolvedReleaseResult.kind, resolvedReleaseResult.detail)
                is ApiLookupResult.ShouldFallback -> UpdateCheckResult.Error(UpdateErrorKind.Network, resolvedReleaseResult.detail)
            }
        }

    private sealed interface ApiLookupResult {
        data class Found(val release: GitHubRelease) : ApiLookupResult
        data object Empty : ApiLookupResult
        data class ShouldFallback(val isRateLimit: Boolean, val detail: String) : ApiLookupResult
        data class Failure(val kind: UpdateErrorKind, val detail: String? = null) : ApiLookupResult
    }

    private fun fetchLatestReleaseViaApi(slug: String): ApiLookupResult {
        val endpoint = "https://api.github.com/repos/$slug/releases?per_page=15"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", USER_AGENT)
                instanceFollowRedirects = true
            }
            val code = conn.responseCode
            when {
                code == HttpURLConnection.HTTP_NOT_FOUND ->
                    ApiLookupResult.ShouldFallback(isRateLimit = false, detail = "API HTTP 404")
                code == 403 || code == 429 ->
                    ApiLookupResult.ShouldFallback(isRateLimit = true, detail = "GitHub API HTTP $code")
                code !in 200..299 ->
                    ApiLookupResult.ShouldFallback(isRateLimit = false, detail = "GitHub API HTTP $code")
                else -> {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val parsed = parseLatestReleaseFromListJson(body)
                    if (parsed != null) ApiLookupResult.Found(parsed) else ApiLookupResult.Empty
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.w(TAG, "GitHub API check failed, falling back to web feed: ${e.message}")
            ApiLookupResult.ShouldFallback(isRateLimit = false, detail = e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchLatestReleaseViaWeb(slug: String): ApiLookupResult {
        val feedUrl = "https://github.com/$slug/releases.atom"
        val (code, body, err) = fetchText(feedUrl, "application/atom+xml, application/xml, text/xml")
        if (code == HttpURLConnection.HTTP_NOT_FOUND) {
            return ApiLookupResult.Failure(UpdateErrorKind.RepoNotFound, "HTTP 404 ($slug)")
        }
        if (code == 403 || code == 429) {
            return ApiLookupResult.Failure(UpdateErrorKind.RateLimit, "HTTP $code")
        }
        if (code !in 200..299 || body == null) {
            return ApiLookupResult.Failure(UpdateErrorKind.Network, err ?: "HTTP $code")
        }
        val latest = parseLatestReleaseFromAtomXml(body, slug)
            ?: return ApiLookupResult.Empty
        val asset = fetchApkAssetViaWeb(slug, latest.tagName)
        val enriched = if (asset != null) {
            latest.copy(apkName = asset.first, apkDownloadUrl = asset.second)
        } else {
            latest
        }
        return ApiLookupResult.Found(enriched)
    }

    private fun fetchApkAssetViaWeb(slug: String, tagName: String): Pair<String, String>? {
        val encodedTag = try {
            URLEncoder.encode(tagName, "UTF-8").replace("+", "%20")
        } catch (_: Exception) {
            tagName
        }
        val candidates = listOf(
            "https://github.com/$slug/releases/expanded_assets/$encodedTag",
            "https://github.com/$slug/releases/tag/$encodedTag"
        )
        for (url in candidates) {
            val (code, html, _) = fetchText(url, "text/html,application/xhtml+xml")
            if (code in 200..299 && !html.isNullOrBlank()) {
                val parsed = parseApkAssetFromHtml(html)
                if (parsed != null) return parsed
            }
        }
        return null
    }

    private fun fetchText(urlString: String, accept: String): Triple<Int, String?, String?> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", accept)
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", USER_AGENT)
                instanceFollowRedirects = true
            }
            val code = conn.responseCode
            val body = if (code in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
            Triple(code, body, null)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Triple(-1, null, e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: GitHubRelease,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        val urlString = release.apkDownloadUrl?.trim()?.takeIf { it.isNotEmpty() }
            ?: return@withContext Result.failure(IllegalStateException("В релизе отсутствует ссылка на APK"))

        val signaturePreCheck = checkReleaseSignatureCompatibility(context, release)
        if (signaturePreCheck != null) {
            return@withContext Result.failure(SignatureMismatchException(signaturePreCheck))
        }

        val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME).apply { mkdirs() }
        val targetFile = File(updatesDir, APK_FILE_NAME)
        val partFile = File(updatesDir, PART_FILE_NAME)
        cleanupUpdateCache(context)

        var conn: HttpURLConnection? = null
        try {
            conn = openFollowingRedirects(urlString)
            val code = conn.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(HttpStatusException(code, conn.url.host))
            }

            val headerLen = conn.contentLengthLong
            val expectedTotal = when {
                headerLen > 0L -> headerLen
                release.apkSizeBytes > 0L -> release.apkSizeBytes
                else -> -1L
            }

            if (expectedTotal > MAX_APK_BYTES) {
                return@withContext Result.failure(IllegalStateException("Размер APK (${formatBytes(expectedTotal)}) превышает лимит"))
            }

            val freeBytes = try {
                StatFs(updatesDir.absolutePath).availableBytes
            } catch (_: IllegalArgumentException) {
                Long.MAX_VALUE
            }
            val requiredBytes = (if (expectedTotal > 0L) expectedTotal else 0L) + FREE_SPACE_MARGIN_BYTES
            if (freeBytes < requiredBytes) {
                return@withContext Result.failure(
                    InsufficientSpaceException("Недостаточно памяти: нужно ${formatBytes(requiredBytes)}, доступно ${formatBytes(freeBytes)}")
                )
            }

            var totalRead = 0L
            var lastEmitMs = 0L
            val buffer = ByteArray(32 * 1024)
            BufferedInputStream(conn.inputStream, 32 * 1024).use { input ->
                FileOutputStream(partFile).use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        totalRead += read
                        if (totalRead > MAX_APK_BYTES) {
                            partFile.delete()
                            return@withContext Result.failure(IllegalStateException("Загружаемый поток превысил допустимый размер"))
                        }
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 80L) {
                            lastEmitMs = now
                            onProgress(totalRead, expectedTotal)
                        }
                    }
                    output.flush()
                }
            }
            onProgress(totalRead, expectedTotal)

            if (totalRead < MIN_APK_BYTES) {
                partFile.delete()
                return@withContext Result.failure(IllegalStateException("Загружен пустой или повреждённый файл ($totalRead Б)"))
            }
            if (headerLen > 0L && totalRead != headerLen) {
                partFile.delete()
                return@withContext Result.failure(IllegalStateException("Загрузка оборвалась ($totalRead из $headerLen Б)"))
            }
            if (release.apkSizeBytes > 0L && totalRead != release.apkSizeBytes) {
                partFile.delete()
                return@withContext Result.failure(IllegalStateException("Размер файла не совпадает ($totalRead из ${release.apkSizeBytes} Б)"))
            }
            if (!hasZipMagicHeader(partFile)) {
                partFile.delete()
                return@withContext Result.failure(IllegalStateException("Сервер вернул не APK-архив (неверный заголовок)"))
            }

            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }

            val sigCheck = verifyApkSignatureMatchesInstalled(context, targetFile)
            if (sigCheck.isFailure) {
                targetFile.delete()
                return@withContext Result.failure(
                    sigCheck.exceptionOrNull() ?: SignatureMismatchException("Подпись APK не совпадает")
                )
            }
            Result.success(targetFile)
        } catch (ce: CancellationException) {
            partFile.delete()
            throw ce
        } catch (e: Exception) {
            partFile.delete()
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    private fun hasZipMagicHeader(file: File): Boolean {
        return try {
            FileInputStream(file).use { fis ->
                val magic = ByteArray(4)
                val read = fis.read(magic)
                read == 4 &&
                    magic[0] == 0x50.toByte() &&
                    magic[1] == 0x4B.toByte() &&
                    magic[2] == 0x03.toByte() &&
                    magic[3] == 0x04.toByte()
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun openFollowingRedirects(initialUrl: String, maxHops: Int = 8): HttpURLConnection {
        var currentUrl = initialUrl
        val initialHost = URL(currentUrl).host.lowercase(Locale.US)
        if (!currentUrl.startsWith("https://") || !isAllowedDownloadHost(initialHost)) {
            throw SecurityException("Недоверенный адрес загрузки: $initialHost")
        }
        repeat(maxHops) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream, */*")
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", USER_AGENT)
                instanceFollowRedirects = false
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 || code == 308
            ) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) {
                    throw IllegalStateException("Сервер прислал редирект HTTP $code без Location")
                }
                val resolved = URL(URL(currentUrl), loc).toString()
                val host = URL(resolved).host.lowercase(Locale.US)
                if (!resolved.startsWith("https://") || !isAllowedDownloadHost(host)) {
                    throw SecurityException("Заблокирован редирект на хост: $host")
                }
                currentUrl = resolved
            } else {
                return conn
            }
        }
        throw IllegalStateException("Слишком много перенаправлений при загрузке")
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun buildInstallPermissionIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun buildInstallApkIntent(context: Context, apkFile: File): Intent {
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, apkFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun buildLegacyInstallPackageIntent(context: Context, apkFile: File): Intent {
        val authority = "${context.packageName}.fileprovider"
        val contentUri = FileProvider.getUriForFile(context, authority, apkFile)
        return Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            data = contentUri
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            putExtra(Intent.EXTRA_RETURN_RESULT, false)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> {
        if (!apkFile.exists() || apkFile.length() < MIN_APK_BYTES) {
            return Result.failure(IllegalStateException("Файл обновления не найден или удалён системой"))
        }
        return try {
            context.startActivity(buildInstallApkIntent(context, apkFile))
            Result.success(Unit)
        } catch (primaryErr: Exception) {
            Log.w(TAG, "ACTION_VIEW installer launch failed (${primaryErr.message}), trying ACTION_INSTALL_PACKAGE")
            if (primaryErr is ActivityNotFoundException || primaryErr is SecurityException || primaryErr is IllegalArgumentException) {
                try {
                    context.startActivity(buildLegacyInstallPackageIntent(context, apkFile))
                    Result.success(Unit)
                } catch (fallbackErr: Exception) {
                    Log.e(TAG, "Fallback installer launch failed", fallbackErr)
                    Result.failure(fallbackErr)
                }
            } else {
                Log.e(TAG, "Installer launch failed", primaryErr)
                Result.failure(primaryErr)
            }
        }
    }

    fun extractExpectedCertSha256(notes: String): String? {
        val raw = RELEASE_CERT_SHA256_REGEX.find(notes)?.groupValues?.getOrNull(1) ?: return null
        return raw.uppercase(Locale.US).replace(":", "").takeIf { it.length == 64 }
    }

    internal fun hasKnownSignatureMismatch(context: Context, release: GitHubRelease): Boolean =
        checkReleaseSignatureCompatibility(context, release) != null

    private fun checkReleaseSignatureCompatibility(context: Context, release: GitHubRelease): String? {
        val expectedHex = extractExpectedCertSha256(release.notes) ?: return null
        return try {
            val installedCerts = getCertSha256Set(context.packageManager, context.packageName, isArchive = false)
            if (installedCerts.isNotEmpty() && !installedCerts.contains(expectedHex)) {
                val installedShort = installedCerts.first().take(8)
                val expectedShort = expectedHex.take(8)
                "Ключ установленной версии ($installedShort…) отличается от ключа сборки ($expectedShort…)"
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun buildOpenReleaseIntent(release: GitHubRelease): Intent? {
        val candidate = release.htmlUrl.trim().takeIf { it.isNotEmpty() }
            ?: release.apkDownloadUrl?.trim().orEmpty()
        if (!candidate.startsWith("https://")) return null
        return try {
            val host = URL(candidate).host.lowercase(Locale.US)
            if (host != "github.com") return null
            Intent(Intent.ACTION_VIEW, Uri.parse(candidate)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun verifyApkSignatureMatchesInstalled(context: Context, apkFile: File): Result<Unit> {
        return try {
            val pm = context.packageManager
            val archivePkg = pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
                ?: return Result.failure(IllegalStateException("Не удалось прочитать метаданные скачанного APK"))
            if (archivePkg.packageName != context.packageName) {
                return Result.failure(
                    SignatureMismatchException("Другой ID пакета в APK: ${archivePkg.packageName}")
                )
            }

            val installedCerts = getCertSha256Set(pm, context.packageName, isArchive = false)
            val archiveCerts = getCertSha256Set(pm, apkFile.absolutePath, isArchive = true)
            if (archiveCerts.isEmpty()) {
                return Result.failure(SignatureMismatchException("У скачанного APK отсутствует подпись"))
            }
            val pinned = BuildConfig.PINNED_UPDATE_CERT_SHA256.trim().uppercase(Locale.US).replace(":", "")
            if (pinned.isNotEmpty() && !archiveCerts.contains(pinned)) {
                return Result.failure(
                    SignatureMismatchException("Подпись APK (${archiveCerts.first().take(8)}…) не совпадает с закреплённой")
                )
            }
            if (installedCerts.isNotEmpty() && installedCerts.intersect(archiveCerts).isEmpty()) {
                return Result.failure(
                    SignatureMismatchException(
                        "Подпись APK (${archiveCerts.first().take(8)}…) отличается от установленной (${installedCerts.first().take(8)}…)"
                    )
                )
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "APK signature verification failed", e)
            Result.failure(e)
        }
    }

    @Suppress("DEPRECATION")
    private fun getCertSha256Set(pm: PackageManager, target: String, isArchive: Boolean): Set<String> {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = if (isArchive) {
            pm.getPackageArchiveInfo(target, flags)
        } else {
            pm.getPackageInfo(target, flags)
        } ?: return emptySet()
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = info.signingInfo ?: return emptySet()
            if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
        } else {
            info.signatures
        } ?: return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02X".format(it) }
        }.toSet()
    }
}
