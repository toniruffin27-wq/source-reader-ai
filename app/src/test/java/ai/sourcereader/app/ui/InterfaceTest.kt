package ai.sourcereader.app.ui

import ai.sourcereader.app.MainActivity
import ai.sourcereader.app.SourceReaderApplication
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Drives the real activity. Set SCREENSHOTS to a folder to keep a picture of every screen. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
class InterfaceTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val graph get() = (compose.activity.application as SourceReaderApplication).graph

    @Before
    fun waitForLibrary() {
        compose.onNodeWithContentDescription("Password").performTextInput("0110")
        compose.onNodeWithText("UNLOCK").performClick()
        compose.waitUntil(20_000) { graph.library.records.value.isNotEmpty() }
        compose.waitUntil(20_000) { graph.router.catalog.value.any { it.name == "MUI" } && graph.router.catalog.value.any { it.name == "ZAY" } }
    }

    private fun picture(name: String) {
        compose.waitForIdle()
        val folder = System.getenv("SCREENSHOTS") ?: return
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(folder).mkdirs()
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitForDocument(matching: (String) -> Boolean = { true }) {
        try {
            compose.waitUntil(10_000) { graph.player.open.value?.content?.text?.let(matching) == true }
        } catch (late: ComposeTimeoutException) {
            throw AssertionError("Player is stuck at ${graph.player.state.value} with ${graph.library.records.value.map { it.title }}", late)
        }
    }

    private fun tap(label: String) = compose.onNodeWithContentDescription(label).performClick()

    @Test
    fun theLockRefusesAWrongPin() {
        compose.runOnUiThread { compose.activity.model.unlocked = false }
        compose.onNodeWithText("Enter your password").assertIsDisplayed()
        picture("lock")
        compose.onNodeWithContentDescription("Password").performTextInput("1234")
        compose.onNodeWithText("UNLOCK").performClick()
        compose.onNodeWithText("That password is not right.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Password").performTextInput("0110")
        compose.onNodeWithText("UNLOCK").performClick()
        compose.onNodeWithText("Listen now").assertExists()
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp-port-xhdpi")
    fun portraitTabletHome() {
        compose.onNodeWithText("PDF, EPUB, Documents").assertIsDisplayed()
        picture("portrait-home")
        compose.runOnUiThread { compose.activity.model.unlocked = false }
        picture("portrait-lock")
    }

    @Test
    fun homeShowsTheNameAndEveryWayIn() {
        compose.onAllNodesWithText("Source AI Reader").onFirst().assertIsDisplayed()
        listOf("PDF, EPUB, Documents", "Just the text", "Photograph", "Text in image", "Open file / link", "Listen now").forEach { compose.onNodeWithText(it).assertExists() }
        picture("home")
    }

    @Test
    fun composedTextOpensInTheReader() {
        compose.onNodeWithContentDescription("Paste or write something to hear").performTextInput("The tide went out. The lamps came on.")
        compose.onNodeWithText("Save for later").performScrollTo().performClick()
        waitForDocument { it.startsWith("The tide went out.") }
        assertEquals(2, graph.library.records.value.size)
        compose.onNodeWithContentDescription("Play").assertIsDisplayed()
    }

    @Test
    fun everyScreenOpens() {
        tap("Library")
        compose.onNodeWithText("Search your library").assertExists()
        picture("library")
        tap("Voices")
        compose.onNodeWithText("MUI").assertExists()
        compose.onNodeWithText("ZAY").assertExists()
        compose.onNodeWithText("Voice design").assertExists()
        picture("voices")
        compose.onNodeWithText("Voice design").performClick()
        compose.onNodeWithContentDescription("Description").performTextInput("a very warm, unhurried older man in a small wooden room")
        compose.onNodeWithText("Shape the voice").performClick()
        compose.onNode(hasText("Heard: Warmth", substring = true)).assertExists()
        picture("design")
        compose.onNodeWithText("Engines").performClick()
        compose.onNodeWithText("Add a server").assertExists()
        picture("engines")
        tap("Dictionary")
        compose.onNodeWithText("Add a word").assertExists()
        picture("dictionary")
        tap("Settings")
        compose.onNodeWithText("Delivery").assertExists()
        picture("settings")
        tap("Research")
        compose.onNodeWithText("OpenAlex").assertExists()
        picture("research")
    }

    @Test
    fun readerPanelsCastAndMarksWork() {
        compose.onNodeWithText("Listen").performScrollTo()
        graph.library.records.value.single().let { record ->
            compose.runOnUiThread { compose.activity.model.openDocument(record.id) }
            waitForDocument()
            picture("reader")
            compose.onNodeWithText("Cast").performClick()
            compose.onNodeWithText("Mira").assertExists()
            compose.onNodeWithText("Jonah").assertExists()
            picture("cast")
            tap("Bookmark this sentence")
            compose.onNodeWithText("Marks").performClick()
            compose.waitForIdle()
            assertEquals(1, graph.library.find(record.id)!!.annotations.size)
            compose.runOnUiThread { compose.activity.model.annotate(record.id, ai.sourcereader.app.model.AnnotationKind.HIGHLIGHT, 60, 130) }
            picture("marks")
            compose.onNodeWithText("Page").performClick()
            picture("page")
            compose.onNode(hasContentDescription("Speed 1×")).performClick()
            compose.onNodeWithText("4×").performClick()
            assertEquals(4f, graph.player.state.value.speed)
            compose.onNodeWithText("Done").performClick()
        }
        assertTrue(graph.player.open.value!!.plan.units.size > 20)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xxhdpi")
    fun phoneLayoutKeepsEverythingReachable() {
        picture("phone-home")
        listOf("Library", "Voices", "Dictionary", "Settings", "Home").forEach { tap(it) }
        val record = graph.library.records.value.single()
        compose.runOnUiThread { compose.activity.model.openDocument(record.id) }
        waitForDocument()
        picture("phone-reader")
        tap("Cast")
        compose.onNodeWithText("Assign voices for me").assertExists()
    }
}
