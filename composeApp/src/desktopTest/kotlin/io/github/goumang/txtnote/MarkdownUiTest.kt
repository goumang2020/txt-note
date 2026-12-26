@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
package io.github.goumang.txtnote

import androidx.compose.ui.test.*
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import io.github.goumang.txtnote.data.NoteRepository
import io.github.goumang.txtnote.data.NotebookStore
import io.github.goumang.txtnote.model.*
import io.github.goumang.txtnote.platform.DesktopServices
import io.github.goumang.txtnote.ui.TxtNoteApp
import org.jetbrains.skia.Image
import java.io.File
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarkdownUiTest {
    @Test fun markdownOutlineBacklinkAndBackNavigationKeepTheOriginalNote() = runDesktopComposeUiTest(1440, 900) {
        val workspace = Notebook(notes = listOf(
            Note("guide", "Guide.md", "# Guide\n\n## Start", createdAt = 1798200000000, updatedAt = 1798200001000),
            Note("ref", "Reference.md", "[Go](txtnote:guide#start)", createdAt = 1798200000000, updatedAt = 1798200001000),
        ))
        val repository = NoteRepository(object : NotebookStore {
            override fun load() = workspace
            override fun save(notebook: Notebook) {}
        }, DesktopServices())
        setContent { Box(Modifier.requiredSize(1440.dp, 900.dp)) { TxtNoteApp(repository, DesktopServices()) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("note:guide").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("note:guide").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("outline:start").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("outline:start").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("markdown-heading:start").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("markdown-heading:start").assertExists()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("backlink:ref").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("backlink:ref").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("markdown-preview").fetchSemanticsNodes().isNotEmpty() &&
            onAllNodesWithText("Reference.md").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription("返回").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("markdown-heading:start").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(workspace.notes, repository.state.value.notes)
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test fun captureMarkdownReadingWorkspace() = runDesktopComposeUiTest(1440, 900) {
        val article = "# 专注 · 连接 · 沉淀\n\n笔记不应该只是文件列表。好的工作台让想法在文档之间流动。\n\n## 设计原则\n\n- Local first：数据留在设备。\n- Markdown：轻量、可长期阅读。\n- 双向链接：让相关知识自然聚集。\n\n## 下一步\n\n将网页剪藏与已有笔记关联：[剪藏方法](txtnote:clip)。\n\n> 让阅读和写作重新回到内容本身。"
        val workspace = Notebook(notes = listOf(
            Note("concept", "个人知识库.md", article, createdAt = 1798200000000, updatedAt = 1798200005000),
            Note("clip", "网页剪藏.md", "# 网页剪藏\n\n正文提取、Markdown 转换。", createdAt = 1798200000000, updatedAt = 1798200004000),
            Note("infra", "Agent Infra 研究.md", "# 研究计划\n\n参考 [个人知识库](txtnote:concept)。", createdAt = 1798200000000, updatedAt = 1798200003000, category = Category.WORK),
            Note("today", "日常灵感.txt", "在走路时想到的三个点子。", createdAt = 1798200000000, updatedAt = 1798200002000),
            Note("archive", "读书笔记.md", "# 阅读清单\n\n使用 [个人知识库](txtnote:concept) 整理。", createdAt = 1798200000000, updatedAt = 1798200001000),
        ), preferences = io.github.goumang.txtnote.model.Preferences(theme = io.github.goumang.txtnote.model.ThemeMode.LIGHT))
        val repository = NoteRepository(object : NotebookStore {
            override fun load() = workspace
            override fun save(notebook: Notebook) {}
        }, DesktopServices())
        setContent { Box(Modifier.requiredSize(1440.dp, 900.dp)) { TxtNoteApp(repository, DesktopServices()) } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("note:concept").fetchSemanticsNodes().isNotEmpty() }
        // Desktop density regression: these dimensions leave more horizontal room for content.
        assertEquals(144f, onNodeWithTag("workspace-sidebar").fetchSemanticsNode().boundsInRoot.width)
        assertEquals(218f, onNodeWithTag("workspace-note-list").fetchSemanticsNode().boundsInRoot.width)
        assertTrue(onNodeWithTag("note:concept").fetchSemanticsNode().boundsInRoot.height <= 60f)
        assertTrue(onNodeWithTag("search").fetchSemanticsNode().boundsInRoot.height <= 36f)
        onNodeWithTag("note:concept").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("outline:设计原则").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("阅读").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("markdown-heading:设计原则").fetchSemanticsNodes().isNotEmpty() &&
            onAllNodesWithTag("backlink:infra").fetchSemanticsNodes().isNotEmpty() }
        val bytes = Image.makeFromBitmap(onRoot().captureToImage().asSkiaBitmap()).encodeToData()!!.bytes
        File("build/previews/markdown-workspace.png").apply { parentFile.mkdirs(); writeBytes(bytes) }
    }

    @Test fun controlClickSourceLinkJumpsAndBackRestoresSource() = runDesktopComposeUiTest(1440, 900) {
        val body = "[Go](txtnote:guide#start)"
        val workspace = Notebook(notes = listOf(
            Note("guide", "Guide.md", "# Guide\n\n## Start", createdAt = 1, updatedAt = 1),
            Note("ref", "Reference.md", body, createdAt = 1, updatedAt = 1),
        ))
        val repository = NoteRepository(object : NotebookStore {
            override fun load() = workspace
            override fun save(notebook: Notebook) {}
        }, DesktopServices())
        setContent { TxtNoteApp(repository, DesktopServices()) }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("note:ref").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("note:ref").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("note-content").fetchSemanticsNodes().isNotEmpty() }
        val source = onNodeWithTag("note-content")
        source.assertTextContains(body)
        val results = mutableListOf<TextLayoutResult>()
        source.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val offset = results.single().getBoundingBox(1).center
        source.performMouseInput { click(offset) } // normal click edits/selects, does not navigate
        onNodeWithTag("note-content").assertTextContains(body)
        source.performMultiModalInput {
            key { keyDown(Key.CtrlLeft) }
            mouse { click(offset) }
            key { keyUp(Key.CtrlLeft) }
        }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("markdown-heading:start").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription("返回").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("note-content").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("note-content").assertTextContains(body)
    }
}
