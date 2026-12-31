package ai.sourcereader.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionConsistencyTest {
    private fun gradle(): String = repoFile("app/build.gradle").readText()

    @Test
    fun gradleBuildConfigAndAppInfoAgree() {
        val text = gradle()
        val name = Regex("versionName\\s+\"([^\"]+)\"").find(text)?.groupValues?.get(1)
        val code = Regex("versionCode\\s+(\\d+)").find(text)?.groupValues?.get(1)?.toInt()
        assertEquals(AppInfo.VERSION_NAME, name)
        assertEquals(AppInfo.VERSION_CODE, code)
        assertEquals(AppInfo.VERSION_NAME, BuildConfig.VERSION_NAME)
        assertEquals(AppInfo.VERSION_CODE, BuildConfig.VERSION_CODE)
    }

    @Test
    fun aboutAndUninstallCopyComeFromVersionMetadata() {
        val settings = repoFile("app/src/main/java/ai/sourcereader/app/ui/SettingsScreen.kt").readText()
        assertTrue(settings.contains("BuildConfig.VERSION_NAME"))
        assertTrue(settings.contains("AppInfo.UNINSTALL_NOTICE"))
        val home = repoFile("app/src/main/java/ai/sourcereader/app/ui/HomeScreen.kt").readText()
        assertTrue(home.contains("AppInfo.UNINSTALL_NOTICE"))
        val notice = AppInfo.UNINSTALL_NOTICE.lowercase()
        assertTrue(notice.contains("uninstall"))
        assertTrue(notice.contains("deletes"))
        assertTrue(notice.contains("backup"))
    }

    @Test
    fun releaseBuildRequiresSecretsAndHasNoDebugFallback() {
        val text = gradle()
        assertFalse("release must not fall back to the debug signing key", text.contains("?: signingConfigs.debug"))
        assertTrue(text.contains("hasReleaseSigning"))
        assertTrue(text.contains("Release signing secrets are missing"))
        assertTrue(text.contains("SIGNING_KEYSTORE"))
        assertTrue(repoFile("docs/release-signing.md").readText().contains("SIGNING_KEYSTORE_B64"))
    }

    @Test
    fun networkConfigAllowsCleartextOnlyForLoopback() {
        val network = repoFile("app/src/main/res/xml/network_security.xml").readText()
        assertTrue(network.contains("cleartextTrafficPermitted=\"false\""))
        assertTrue(network.contains(">127.0.0.1<"))
        assertTrue(network.contains(">localhost<"))
        assertFalse(network.contains("<base-config cleartextTrafficPermitted=\"true\""))
        val manifest = repoFile("app/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.POST_NOTIFICATIONS"))
        assertTrue(manifest.contains("android:networkSecurityConfig"))
    }

    @Test
    fun sharedSchemaFileIsValidJsonWithEveryMessage() {
        val defs = Json.parseToJsonElement(repoFile("docs/ecosystem/schemas.json").readText()).jsonObject.getValue("\$defs").jsonObject
        listOf("IdeaBrief", "BotPlan", "BuildPacket", "GitHubRun", "BuildReport", "IssueEvent").forEach { assertNotNull(it, defs[it]) }
    }
}
