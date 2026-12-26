package io.github.goumang.txtnote.data

import io.github.goumang.txtnote.model.Note
import io.github.goumang.txtnote.model.isMarkdownName
import io.github.goumang.txtnote.model.normalizeName
import io.github.goumang.txtnote.model.noteStem
import org.intellij.markdown.MarkdownElementTypes as E
import org.intellij.markdown.MarkdownTokenTypes as T
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser

data class Heading(val level: Int, val number: String, val title: String, val anchor: String, val offset: Int)
data class MarkdownLink(val target: String, val start: Int, val end: Int, val destinationStart: Int, val destinationEnd: Int)
data class MarkdownDocument(val headings: List<Heading>, val links: List<MarkdownLink>) {
    fun linkAt(offset: Int): MarkdownLink? = links.firstOrNull { offset >= it.start && offset < it.end }

    companion object {
        fun parse(source: String): MarkdownDocument {
            val root = MarkdownParser(GFMFlavourDescriptor()).buildMarkdownTreeFromString(source)
            val headings = mutableListOf<Heading>()
            val links = mutableListOf<MarkdownLink>()
            val levels = mutableListOf<Pair<Int, Int>>()
            var rootNumber = 0
            val anchors = mutableSetOf<String>()
            fun ASTNode.raw() = source.substring(startOffset, endOffset)
            fun walk(node: ASTNode) {
                val level = when (node.type) {
                    E.ATX_1, E.SETEXT_1 -> 1
                    E.ATX_2, E.SETEXT_2 -> 2
                    E.ATX_3 -> 3
                    E.ATX_4 -> 4
                    E.ATX_5 -> 5
                    E.ATX_6 -> 6
                    else -> 0
                }
                if (level > 0) {
                    val content = node.children.firstOrNull { it.type == T.ATX_CONTENT || it.type == T.SETEXT_CONTENT }
                    val title = content?.raw()?.trim().orEmpty()
                    while (levels.isNotEmpty() && levels.last().first > level) levels.removeAt(levels.lastIndex)
                    if (levels.lastOrNull()?.first == level) {
                        val previous = levels.removeAt(levels.lastIndex)
                        levels += level to (previous.second + 1)
                        if (levels.size == 1) rootNumber = levels.first().second
                    } else levels += level to if (levels.isEmpty()) ++rootNumber else 1
                    val base = headingSlug(title)
                    var anchor = base
                    var suffix = 1
                    while (!anchors.add(anchor)) anchor = "$base-${suffix++}"
                    headings += Heading(level, levels.joinToString(".") { it.second.toString() }, title, anchor, node.startOffset)
                }
                // AST ranges mean fenced code, inline code, images and escaped syntax are not links.
                if (node.type == E.IMAGE || node.type == E.CODE_FENCE || node.type == E.CODE_BLOCK || node.type == E.CODE_SPAN) return
                if (node.type == E.INLINE_LINK || node.type == E.LINK_DEFINITION) {
                    node.children.firstOrNull { it.type == E.LINK_DESTINATION }?.let { destination ->
                        links += MarkdownLink(destination.raw().removeSurrounding("<", ">"), node.startOffset, node.endOffset,
                            destination.startOffset, destination.endOffset)
                    }
                }
                node.children.forEach(::walk)
            }
            walk(root)
            return MarkdownDocument(headings, links)
        }
    }
}

fun headingSlug(title: String): String = title.lowercase()
    .replace(Regex("[^\\p{L}\\p{N}\\p{M} _-]"), "")
    .trim().replace(Regex("\\s+"), "-").ifBlank { "section" }

/** Links never open arbitrary local files. Only internal note names/IDs and explicit anchors are resolved. */
data class NoteTarget(val note: Note, val anchor: String?)
fun resolveNoteTarget(target: String, notes: List<Note>, currentId: String?): NoteTarget? {
    val destination = target.substringBefore('#')
    val fragment = target.substringAfter('#', "").takeIf { it.isNotBlank() }?.let(::percentDecode)
    val note = when {
        destination.isEmpty() && target.startsWith("#") -> notes.find { it.id == currentId }
        destination.startsWith("txtnote:") -> notes.find { it.id == destination.removePrefix("txtnote:") }
        else -> {
            val path = percentDecode(destination.removePrefix("./"))
            if (!path.isMarkdownName() || path.any { it in "/\\\\:?" }) return null
            val name = runCatching { normalizeName(path) }.getOrNull() ?: return null
            notes.singleOrNull { it.name.equals(name, true) }
        }
    } ?: return null
    return NoteTarget(note, fragment)
}

fun noteReference(note: Note): String {
    val title = note.name.noteStem().replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]")
    return "[$title](txtnote:${note.id})"
}

private fun percentDecode(input: String): String {
    val result = StringBuilder()
    var i = 0
    while (i < input.length) {
        if (input[i] != '%' || i + 2 >= input.length || input.substring(i + 1, i + 3).toIntOrNull(16) == null) {
            result.append(input[i++]); continue
        }
        val bytes = mutableListOf<Byte>()
        while (i + 2 < input.length && input[i] == '%') {
            val value = input.substring(i + 1, i + 3).toIntOrNull(16) ?: break
            bytes += value.toByte()
            i += 3
        }
        result.append(bytes.toByteArray().decodeToString())
    }
    return result.toString()
}

/** Rebind links only within an imported group; do not accidentally attach a link to an unrelated local note. */
fun rebindMarkdownLinks(source: String, from: List<Note>, to: List<Note>): String {
    val mapping = from.zip(to).associate { (old, new) -> old.id to new }
    if (mapping.isEmpty()) return source
    var text = source
    for (link in MarkdownDocument.parse(source).links.sortedByDescending { it.destinationStart }) {
        if (link.target.startsWith("#")) continue
        val resolved = resolveNoteTarget(link.target, from, null) ?: continue
        val rebound = mapping[resolved.note.id] ?: continue
        // Leave portable relative links intact unless conflict-driven renaming changed their target.
        if (link.target.startsWith("txtnote:")) {
            if (rebound.id == resolved.note.id) continue
        } else if (rebound.name.equals(resolved.note.name, true)) continue
        val suffix = link.target.substringAfter('#', "").let { if (it.isEmpty()) "" else "#$it" }
        text = text.replaceRange(link.destinationStart, link.destinationEnd, "txtnote:${rebound.id}$suffix")
    }
    return text
}
