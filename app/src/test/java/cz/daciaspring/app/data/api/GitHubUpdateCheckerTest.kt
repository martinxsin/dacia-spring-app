package cz.daciaspring.app.data.api

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GitHubUpdateCheckerTest {

    private lateinit var server: MockWebServer
    private lateinit var checker: GitHubUpdateChecker

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        checker = GitHubUpdateChecker(
            okHttpClient = OkHttpClient(),
            apiBaseUrl = server.url("/").toString(),
            repository = "martinxsin/dacia-spring-app"
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `isNewerVersion compares semantic versions numerically`() {
        assertTrue(GitHubUpdateChecker.isNewerVersion("v1.6.0", "1.5.0"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("v1.10.0", "1.9.9"))
        assertTrue(GitHubUpdateChecker.isNewerVersion("2.0.0", "1.9.9"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("v1.6.0", "1.6.0"))
        assertFalse(GitHubUpdateChecker.isNewerVersion("v1.5.0", "1.6.0"))
    }

    @Test
    fun `returns UpdateAvailable with APK asset when GitHub has newer release`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v1.7.0",
                      "name": "Spring Control v1.7.0",
                      "html_url": "https://github.com/martinxsin/dacia-spring-app/releases/tag/v1.7.0",
                      "body": "Novinky ve verzi 1.7.0",
                      "assets": [
                        {
                          "name": "SpringControl-v1.7.0.apk",
                          "size": 20489355,
                          "browser_download_url": "https://github.com/martinxsin/dacia-spring-app/releases/download/v1.7.0/SpringControl-v1.7.0.apk"
                        }
                      ]
                    }
                    """.trimIndent()
                )
        )

        val result = checker.checkLatestRelease(currentVersion = "1.6.0", githubToken = "ghp_secret123")
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val avail = result as UpdateCheckResult.UpdateAvailable
        assertEquals("1.7.0", avail.latestVersion)
        assertEquals("SpringControl-v1.7.0.apk", avail.apkName)
        assertEquals(20489355L, avail.apkSizeBytes)
        assertEquals("https://github.com/martinxsin/dacia-spring-app/releases/tag/v1.7.0", avail.releaseUrl)

        val recorded = server.takeRequest()
        assertEquals("/repos/martinxsin/dacia-spring-app/releases/latest", recorded.path)
        assertEquals("Bearer ghp_secret123", recorded.getHeader("Authorization"))
    }

    @Test
    fun `returns UpToDate when installed version matches latest release`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "tag_name": "v1.6.0",
                      "name": "Spring Control v1.6.0",
                      "html_url": "https://github.com/martinxsin/dacia-spring-app/releases/tag/v1.6.0",
                      "assets": []
                    }
                    """.trimIndent()
                )
        )

        val result = checker.checkLatestRelease(currentVersion = "1.6.0", githubToken = null)
        assertTrue(result is UpdateCheckResult.UpToDate)
        assertEquals("1.6.0", (result as UpdateCheckResult.UpToDate).latestVersion)
    }

    @Test
    fun `returns PrivateRepoAuthRequired on 404 without token`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"message":"Not Found"}"""))

        val result = checker.checkLatestRelease(currentVersion = "1.6.0", githubToken = null)
        assertTrue(result is UpdateCheckResult.PrivateRepoAuthRequired)
        assertEquals(
            "https://github.com/martinxsin/dacia-spring-app/releases/latest",
            (result as UpdateCheckResult.PrivateRepoAuthRequired).releasesWebUrl
        )
    }
}
