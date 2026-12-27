package io.github.goumang.txtnote

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.speech.RecognizerIntent
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.closeSoftKeyboard
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import io.github.goumang.txtnote.data.FileNotebookStore
import io.github.goumang.txtnote.model.*
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the real application and Android storage/API wiring on an isolated emulator package. */
@RunWith(AndroidJUnit4::class)
class MarkdownDeviceTest {
    @get:Rule val rule = createEmptyComposeRule()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val notebookDir get() = File(context.filesDir, "notebook")
    private val store get() = FileNotebookStore(notebookDir.absolutePath)
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before fun setup() {
        check(context.packageName == "io.github.goumang.txtnote.ci") { "Never run destructive fixtures on a production package" }
        // The CI app ID belongs exclusively to disposable fixture data.
        notebookDir.deleteRecursively()
        store.save(Notebook(notes = listOf(
            Note("guide", "Guide.md", "# Guide\n\n## Start\n\nHello Android", createdAt = 1, updatedAt = 1),
            Note("ref", "Reference.md", "# Reference\n\n[Open guide](txtnote:guide#start)", createdAt = 1, updatedAt = 2),
            Note("plain", "Legacy.txt", "Old text", createdAt = 1, updatedAt = 3),
        ), preferences = Preferences(language = Language.EN, theme = ThemeMode.LIGHT)))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        awaitTag("note:ref")
    }

    @After fun teardown() {
        scenario?.close()
        scenario = null
    }

    private fun awaitTag(tag: String) {
        rule.waitUntil(timeoutMillis = 15_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun screenshot(name: String) {
        // Gradle uninstalls the test target after connected tests, deleting app-scoped
        // external files. Keep synthetic screenshots in Downloads until CI collects them.
        val temporary = File(context.cacheDir, "$name.png")
        assertTrue("UiAutomator screenshot failed", device.takeScreenshot(temporary))
        val uri = requireNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.png")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/txtnote-ci-evidence")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }))
        try {
            requireNotNull(context.contentResolver.openOutputStream(uri)).use { out ->
                temporary.inputStream().use { it.copyTo(out) }
            }
            context.contentResolver.update(uri, ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }, null, null)
        } catch (failure: Throwable) {
            context.contentResolver.delete(uri, null, null)
            throw failure
        } finally {
            temporary.delete()
        }
    }

    @Test fun markdownReadLinkSystemBackAndAutosaveAcrossRecreate() {
        rule.onNodeWithTag("note:ref").performClick()
        awaitTag("note-content")
        rule.onNodeWithText("Read", ignoreCase = true).performClick()
        awaitTag("markdown-preview")
        awaitTag("markdown-heading:reference")
        rule.onNodeWithText("Open guide", substring = true).performTouchInput { click(center) }
        awaitTag("markdown-heading:start")
        rule.onNodeWithText("Hello Android", substring = true).assertExists()
        screenshot("android-markdown-reading")

        // The actual Android back gesture/button returns to the previous Markdown document.
        // pressBack() waits for a window-state accessibility event, which an in-place
        // Compose navigation need not emit. Inject the real system key and assert outcome.
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        awaitTag("markdown-heading:reference")
        rule.onNodeWithText("Write", ignoreCase = true).performClick()
        awaitTag("note-content")
        val edited = "# Reference\n\nSaved across Android recreation."
        rule.onNodeWithTag("note-content").performTextReplacement(edited)
        rule.waitUntil(timeoutMillis = 15_000) {
            runCatching { store.load()?.notes?.singleOrNull { it.id == "ref" }?.content == edited }.getOrDefault(false)
        }
        closeSoftKeyboard()
        scenario!!.recreate()
        awaitTag("note:ref")
        rule.onNodeWithTag("note:ref").performClick()
        awaitTag("note-content")
        rule.onNodeWithTag("note-content").assertTextContains(edited)
        val saved = checkNotNull(store.load())
        assertEquals(1, saved.notes.count { it.id == "ref" })
        assertEquals("Old text", saved.notes.single { it.id == "plain" }.content)
        screenshot("android-markdown-editor")
    }

    @Test fun voiceInputReviewsBeforeAddingAndAutosavesExistingNote() {
        rule.onNodeWithTag("note:plain").performClick()
        awaitTag("note-content")
        rule.onNodeWithTag("voice-input").performClick()
        awaitTag("voice-start")
        rule.onNodeWithTag("voice-insert").assertIsNotEnabled()
        Intents.init()
        try {
            val result = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("An idea spoken aloud."))
            Intents.intending(hasAction(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)).respondWith(
                Instrumentation.ActivityResult(Activity.RESULT_OK, result))
            rule.onNodeWithTag("voice-start").performClick()
            rule.onNodeWithTag("voice-transcript").assertTextContains("An idea spoken aloud.")
            // Review screen is not persisted until the user explicitly adds it.
            assertEquals("Old text", store.load()!!.notes.single { it.id == "plain" }.content)
            rule.onNodeWithTag("voice-transcript").performTextReplacement("An edited spoken idea.")
            rule.onNodeWithTag("voice-insert").performClick()
            Intents.intended(hasAction(RecognizerIntent.ACTION_RECOGNIZE_SPEECH))
            rule.waitUntil(timeoutMillis = 15_000) {
                runCatching { store.load()?.notes?.singleOrNull { it.id == "plain" }?.content == "Old text\nAn edited spoken idea." }.getOrDefault(false)
            }
            rule.onNodeWithTag("note-content").assertTextContains("Old text\nAn edited spoken idea.")
        } finally { Intents.release() }

        // Opening and cancelling a second session must leave the saved note intact.
        rule.onNodeWithTag("voice-input").performClick()
        rule.onNodeWithText("Cancel").performClick()
        rule.onNodeWithTag("note-content").assertTextContains("Old text\nAn edited spoken idea.")
    }

    @Test fun importMarkdownThroughAndroidDocumentResult() {
        // Real content URI backed by Android MediaStore. Stub just the external picker selection,
        // then exercise the actual ActivityResult, ContentResolver, importer, store, and renderer.
        val fixtureName = "txtnote-ci-web-clip.md"
        val fixture = "# Imported clip\n\n## Details\n\nMarkdown imported through Android."
        val uri: Uri = requireNotNull(context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fixtureName)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/markdown")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }))
        try {
            context.contentResolver.openOutputStream(uri)!!.use { it.write(fixture.toByteArray()) }
            Intents.init()
            try {
                Intents.intending(hasAction(Intent.ACTION_OPEN_DOCUMENT)).respondWith(
                    Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                )
                rule.onNodeWithContentDescription("Import").performClick()
                rule.waitUntil(timeoutMillis = 15_000) {
                    runCatching { store.load()?.notes?.any { it.name == fixtureName && it.content == fixture } == true }.getOrDefault(false)
                }
                Intents.intended(hasAction(Intent.ACTION_OPEN_DOCUMENT))
                val imported = checkNotNull(store.load()).notes.single { it.name == fixtureName }
                awaitTag("note:${imported.id}")
                rule.onNodeWithTag("note:${imported.id}").performClick()
                rule.onNodeWithText("Read", ignoreCase = true).performClick()
                awaitTag("markdown-heading:details")
                screenshot("android-markdown-import")
            } finally { Intents.release() }
        } finally { context.contentResolver.delete(uri, null, null) }
    }
}
