package cz.daciaspring.app.data.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

@Serializable
data class GitHubReleaseAssetDto(
    val name: String = "",
    val size: Long = 0L,
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    @SerialName("url") val apiUrl: String = ""
)

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    val name: String = "",
    val body: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    val assets: List<GitHubReleaseAssetDto> = emptyList()
)

sealed class UpdateCheckResult {
    data class UpToDate(
        val currentVersion: String,
        val latestVersion: String,
        val releaseUrl: String
    ) : UpdateCheckResult()

    data class UpdateAvailable(
        val currentVersion: String,
        val latestVersion: String,
        val releaseTitle: String,
        val releaseNotes: String?,
        val releaseUrl: String,
        val apkName: String?,
        val apkDownloadUrl: String?,
        val apkSizeBytes: Long?
    ) : UpdateCheckResult()

    data class PrivateRepoAuthRequired(
        val releasesWebUrl: String
    ) : UpdateCheckResult()

    data class Error(
        val message: String,
        val releasesWebUrl: String
    ) : UpdateCheckResult()
}

/**
 * Checks GitHub Releases for newer Spring Control APK builds.
 * Supports both public repositories and private repositories (via optional read-only GitHub PAT
 * stored encrypted in Android Keystore).
 */
class GitHubUpdateChecker(
    private val okHttpClient: OkHttpClient,
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    private val repository: String = DEFAULT_REPOSITORY
) {
    private val json = Json { ignoreUnknownKeys = true }

    val releasesWebUrl: String
        get() = "https://github.com/$repository/releases/latest"

    suspend fun checkLatestRelease(
        currentVersion: String,
        githubToken: String? = null
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val url = "${apiBaseUrl.trimEnd('/')}/repos/$repository/releases/latest"
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "SpringControl-Android/$currentVersion")

        val cleanToken = githubToken?.trim().orEmpty()
        if (cleanToken.isNotEmpty()) {
            reqBuilder.header("Authorization", "Bearer $cleanToken")
        }

        try {
            okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                when {
                    resp.isSuccessful -> {
                        val dto = json.decodeFromString<GitHubReleaseDto>(bodyStr)
                        val latestNormalized = normalizeVersion(dto.tagName.ifBlank { dto.name })
                        val currentNormalized = normalizeVersion(currentVersion)
                        val apkAsset = dto.assets.firstOrNull {
                            it.name.endsWith(".apk", ignoreCase = true)
                        }
                        val releaseUrl = dto.htmlUrl.ifBlank { releasesWebUrl }

                        if (isNewerVersion(latestNormalized, currentNormalized)) {
                            UpdateCheckResult.UpdateAvailable(
                                currentVersion = currentNormalized,
                                latestVersion = latestNormalized,
                                releaseTitle = dto.name.ifBlank { "Spring Control v$latestNormalized" },
                                releaseNotes = dto.body?.trim()?.takeIf { it.isNotEmpty() },
                                releaseUrl = releaseUrl,
                                apkName = apkAsset?.name,
                                apkDownloadUrl = apkAsset?.browserDownloadUrl?.takeIf { it.isNotBlank() },
                                apkSizeBytes = apkAsset?.size?.takeIf { it > 0L }
                            )
                        } else {
                            UpdateCheckResult.UpToDate(
                                currentVersion = currentNormalized,
                                latestVersion = latestNormalized,
                                releaseUrl = releaseUrl
                            )
                        }
                    }

                    resp.code == 401 -> {
                        UpdateCheckResult.Error(
                            message = "Neplatný nebo vypršelý GitHub token (HTTP 401). Zkontrolujte token v Nastavení.",
                            releasesWebUrl = releasesWebUrl
                        )
                    }

                    resp.code == 404 && cleanToken.isEmpty() -> {
                        // GitHub returns 404 for unauthenticated requests to private repos
                        UpdateCheckResult.PrivateRepoAuthRequired(releasesWebUrl = releasesWebUrl)
                    }

                    resp.code == 403 -> {
                        val msg = if (cleanToken.isEmpty()) {
                            "GitHub omezil anonymní kontrolu (HTTP 403). Otevřete Releases v prohlížeči nebo zadejte token."
                        } else {
                            "GitHub token nemá oprávnění ke čtení repozitáře (HTTP 403)."
                        }
                        UpdateCheckResult.Error(message = msg, releasesWebUrl = releasesWebUrl)
                    }

                    else -> {
                        UpdateCheckResult.Error(
                            message = "Kontrola aktualizací selhala (HTTP ${resp.code}).",
                            releasesWebUrl = releasesWebUrl
                        )
                    }
                }
            }
        } catch (e: IOException) {
            UpdateCheckResult.Error(
                message = "Nepodařilo se spojit s GitHubem: ${e.localizedMessage ?: "chyba sítě"}",
                releasesWebUrl = releasesWebUrl
            )
        } catch (e: Exception) {
            UpdateCheckResult.Error(
                message = "Chyba při zpracování odpovědi z GitHubu: ${e.localizedMessage ?: "neznámá chyba"}",
                releasesWebUrl = releasesWebUrl
            )
        }
    }

    companion object {
        const val DEFAULT_API_BASE_URL = "https://api.github.com"
        const val DEFAULT_REPOSITORY = "martinxsin/dacia-spring-app"
        const val DEFAULT_RELEASES_WEB_URL = "https://github.com/$DEFAULT_REPOSITORY/releases/latest"
        const val VAULT_KEY_GITHUB_TOKEN = "github_pat_releases"

        fun normalizeVersion(raw: String): String =
            raw.trim().removePrefix("v").removePrefix("V").substringBefore("-").substringBefore("+")

        /**
         * Returns true if [latestVersion] is strictly newer than [currentVersion]
         * using numeric dot-separated comparison (e.g. 1.10.0 > 1.9.0).
         */
        fun isNewerVersion(latestVersion: String, currentVersion: String): Boolean {
            val latestParts = parseNumericParts(latestVersion)
            val currentParts = parseNumericParts(currentVersion)
            if (latestParts.isEmpty() || currentParts.isEmpty()) return false
            val maxLen = maxOf(latestParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val l = latestParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (l != c) return l > c
            }
            return false
        }

        private fun parseNumericParts(version: String): List<Int> =
            normalizeVersion(version)
                .split(".")
                .mapNotNull { it.toIntOrNull() }
    }
}
