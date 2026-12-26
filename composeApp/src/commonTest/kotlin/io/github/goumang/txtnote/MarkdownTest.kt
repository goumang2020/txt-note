package io.github.goumang.txtnote

import io.github.goumang.txtnote.data.*
import io.github.goumang.txtnote.model.*
import io.github.goumang.txtnote.platform.ImportedFile
import kotlin.test.*

class MarkdownTest {
    @Test fun markdownFileNamesDoNotChangeLegacyTextNames() {
        assertEquals("old.txt", normalizeName("old"))
        assertEquals("old.txt", normalizeName("old.TXT"))
        assertEquals("Guide.md", normalizeName("Guide.MARKDOWN"))
        assertEquals("Guide_2.md", uniqueName("Guide.md", setOf("guide.md")))
        assertEquals("标题.md", Draft(content = "# 标题\n正文", markdown = true).fileName())
        assertEquals("notes.md", Draft(name = "notes.txt").withMarkdown(true).fileName())
        assertEquals("notes.txt", Draft(name = "notes.md").withMarkdown(false).fileName())
        val md = "# txtNote TSV v2\n\tMarkdown content\n"
        assertEquals(listOf(ImportedNote("clip.md", md)), TextExchange.parse(ImportedFile("clip.md", md.encodeToByteArray())))
    }

    @Test fun headingsAreNumberedWithoutModifyingSourceAndIgnoreCode() {
        val body = """
            # 项目
            ## 背景
            ### 方案
            ```md
            # Not a heading
            [Bogus](not.md)
            ```
            ## 背景
            # Next
            Setext
            ------
        """.trimIndent().replace("Next\nSetext", "Next\n\nSetext")
        val document = MarkdownDocument.parse(body)
        assertEquals(listOf("1", "1.1", "1.1.1", "1.2", "2", "2.1"), document.headings.map { it.number })
        assertEquals(listOf("项目", "背景", "方案", "背景-1", "next", "setext"), document.headings.map { it.anchor })
        assertTrue(document.links.isEmpty())
        assertEquals('#', body[document.headings.first().offset])
    }

    @Test fun linksResolveStableIdsRelativeNamesAndAnchors() {
        val note = Note("abc", "多词.md", createdAt = 1, updatedAt = 1)
        val notes = listOf(note)
        assertEquals(NoteTarget(note, "标题"), resolveNoteTarget("txtnote:abc#标题", notes, null))
        assertEquals(NoteTarget(note, "标题"), resolveNoteTarget("./%E5%A4%9A%E8%AF%8D.md#%E6%A0%87%E9%A2%98", notes, null))
        assertEquals(NoteTarget(note, "标题"), resolveNoteTarget("#标题", notes, "abc"))
        assertNull(resolveNoteTarget("../多词.md", notes, null))
        assertNull(resolveNoteTarget("file:///多词.md", notes, null))
        assertEquals("[多词](txtnote:abc)", noteReference(note))
        val text = "Read [this](txtnote:abc#标题) and `[not a link](txtnote:abc)`."
        val document = MarkdownDocument.parse(text)
        assertEquals("txtnote:abc#标题", document.linkAt(text.indexOf("this"))?.target)
        assertNull(document.linkAt(text.indexOf("not a link")))
        assertEquals(1, document.links.size)
    }

    @Test fun restoringAndRenamingKeepsLinksInsideImportedBatch() {
        val old = Note("old", "Guide.md", createdAt = 1, updatedAt = 1)
        val new = old.copy(id = "new", name = "Guide_2.md")
        val source = "[Stable](txtnote:old#start) [Portable](Guide.md)\n`[example](txtnote:old)`"
        assertEquals("[Stable](txtnote:new#start) [Portable](txtnote:new)\n`[example](txtnote:old)`",
            rebindMarkdownLinks(source, listOf(old), listOf(new)))
    }
}
