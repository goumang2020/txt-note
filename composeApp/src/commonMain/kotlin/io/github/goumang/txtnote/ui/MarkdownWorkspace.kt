@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package io.github.goumang.txtnote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.compose.components.CurrentComponentsBridge
import com.mikepenz.markdown.compose.components.MarkdownComponent
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.m3.markdownTypography
import io.github.goumang.txtnote.data.*
import io.github.goumang.txtnote.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext

// Compose Desktop exposes the changed button; other targets expose only pressed buttons.
internal expect fun PointerEvent.isPrimaryLinkPress(): Boolean

internal enum class MarkdownMode { SOURCE, READ, SPLIT }
internal data class MarkdownPosition(val mode: MarkdownMode = MarkdownMode.SOURCE, val sourceScroll: Int = 0, val readScroll: Int = 0)
internal data class MarkdownJump(val serial: Int, val anchor: String? = null, val position: MarkdownPosition = MarkdownPosition(MarkdownMode.READ))

@Composable
internal fun MarkdownWorkspace(
    s: Strings, draft: Draft, notes: List<Note>, prefs: Preferences, busy: Boolean, modifier: Modifier,
    jump: MarkdownJump?, onChange: (String) -> Unit, onLink: (String) -> Unit,
    onPosition: (MarkdownPosition) -> Unit,
) {
    val source = draft.content
    // Small notes parse immediately (modifier-clicks work as soon as the editor is visible).
    // Long clippings parse off the UI thread; stale ranges are never used for new text.
    val immediate = remember(source) {
        if (source.length <= 32_768) runCatching { MarkdownDocument.parse(source) }.getOrNull() else null
    }
    val parsed by produceState<Pair<String, MarkdownDocument>?>(null, source, immediate) {
        if (immediate == null) value = withContext(Dispatchers.Default) {
            source to runCatching { MarkdownDocument.parse(source) }.getOrElse { MarkdownDocument(emptyList(), emptyList()) }
        }
    }
    val document = immediate ?: parsed?.takeIf { it.first == source }?.second
    val headings = document?.headings.orEmpty()
    var mode by remember { mutableStateOf(MarkdownMode.SOURCE) }
    var outline by remember { mutableStateOf(true) }
    var insertLink by remember { mutableStateOf(false) }
    var linkQuery by remember { mutableStateOf("") }
    var selectedValue by remember { mutableStateOf(TextFieldValue(source)) }
    val value = if (selectedValue.text == source) selectedValue else TextFieldValue(source)
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var heldModifiers by remember { mutableStateOf(emptySet<Key>()) }
    var localAnchor by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var anchorSerial by remember { mutableIntStateOf(0) }
    val readScroll = rememberScrollState(jump?.position?.readScroll ?: 0)
    val sourceScroll = rememberScrollState(jump?.position?.sourceScroll ?: 0)
    val currentPosition by rememberUpdatedState(onPosition)
    val currentLink by rememberUpdatedState(onLink)
    val currentDocument by rememberUpdatedState(document)
    val currentLayout by rememberUpdatedState(layout)

    LaunchedEffect(jump?.serial) {
        if (jump != null) {
            mode = jump.position.mode
            if (jump.anchor != null) {
                if (mode == MarkdownMode.SOURCE) mode = MarkdownMode.READ
                localAnchor = jump.anchor to ++anchorSerial
            } else {
                sourceScroll.scrollTo(jump.position.sourceScroll)
                readScroll.scrollTo(jump.position.readScroll)
            }
        }
    }
    LaunchedEffect(mode, sourceScroll, readScroll) {
        snapshotFlow { MarkdownPosition(mode, sourceScroll.value, readScroll.value) }.collect { currentPosition(it) }
    }

    val incoming by produceState<List<Note>>(emptyList(), notes, draft.noteId) {
        this.value = withContext(Dispatchers.Default) {
            val id = draft.noteId
            if (id == null) emptyList() else notes.filter { note ->
                note.id != id && note.name.isMarkdownName() &&
                    runCatching { MarkdownDocument.parse(note.content).links.any { resolveNoteTarget(it.target, notes, note.id)?.note?.id == id } }.getOrDefault(false)
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(modifier) {
        val sideOutline = maxWidth >= 640.dp
        val allowSplit = maxWidth >= 700.dp
        val activeMode = if (!allowSplit && mode == MarkdownMode.SPLIT) MarkdownMode.READ else mode
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(MarkdownMode.SOURCE, MarkdownMode.READ, MarkdownMode.SPLIT).filter { it != MarkdownMode.SPLIT || allowSplit }.forEach { choice ->
                    val label = when (choice) {
                        MarkdownMode.SOURCE -> s.text("源码", "Write", "編集")
                        MarkdownMode.READ -> s.text("阅读", "Read", "閲覧")
                        MarkdownMode.SPLIT -> s.text("双栏", "Split", "分割")
                    }
                    FilterChip(activeMode == choice, { mode = choice }, modifier = if (sideOutline) Modifier.height(32.dp) else Modifier, label = { Text(label, fontSize = 12.sp) })
                }
                Spacer(Modifier.weight(1f))
                if (activeMode != MarkdownMode.READ) IconButton(enabled = !busy, onClick = { linkQuery = ""; insertLink = true }) {
                    Icon(Icons.Default.Link, s.text("引用笔记", "Insert note link", "ノートをリンク"))
                }
                IconButton(onClick = { outline = !outline }) { Icon(Icons.AutoMirrored.Filled.List, s.text("目录与引用", "Outline & links", "目次とリンク")) }
            }
            if (outline && !sideOutline) {
                Outline(s, headings, incoming, Modifier.fillMaxWidth().heightIn(max = 150.dp),
                    onHeading = { mode = MarkdownMode.READ; localAnchor = it.anchor to ++anchorSerial },
                    onIncoming = { currentLink("txtnote:${it.id}") })
                Spacer(Modifier.height(8.dp))
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activeMode != MarkdownMode.READ) {
                    Surface(Modifier.weight(1f).fillMaxHeight(), color = colors.surface, shape = RoundedCornerShape(10.dp)) {
                        Column(Modifier.fillMaxSize().padding(12.dp)) {
                            Text(s.text("Ctrl / ⌘ + 点击链接跳转", "Ctrl / ⌘ + click to follow a link", "Ctrl / ⌘ + クリックで移動"),
                                fontSize = 10.sp, color = colors.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(sourceScroll)) {
                                BasicTextField(
                                    value = value, onValueChange = { selectedValue = it; onChange(it.text) },
                                    enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp).testTag("note-content")
                                        .onFocusChanged { if (!it.hasFocus) heldModifiers = emptySet() }
                                        .onPreviewKeyEvent {
                                            if (it.key in setOf(Key.CtrlLeft, Key.CtrlRight, Key.MetaLeft, Key.MetaRight)) {
                                                when (it.type) {
                                                    KeyEventType.KeyDown -> heldModifiers = heldModifiers + it.key
                                                    KeyEventType.KeyUp -> heldModifiers = heldModifiers - it.key
                                                }
                                            }
                                            false
                                        }
                                        .pointerInput(Unit) {
                                            awaitPointerEventScope {
                                                while (true) {
                                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                                    val modifierPressed = event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed || heldModifiers.isNotEmpty()
                                                    if (modifierPressed && event.type == PointerEventType.Press &&
                                                        event.isPrimaryLinkPress()) {
                                                        val change = event.changes.firstOrNull { it.pressed && !it.previousPressed } ?: continue
                                                        val textLayout = currentLayout ?: continue
                                                        val offset = textLayout.getOffsetForPosition(change.position)
                                                        // Layout offset is nearest caret, which can be just after a clicked glyph.
                                                        val hit = listOf(offset, offset - 1).firstOrNull { glyph ->
                                                            glyph in 0 until textLayout.layoutInput.text.length &&
                                                                textLayout.getBoundingBox(glyph).contains(change.position)
                                                        } ?: continue
                                                        val link = currentDocument?.linkAt(hit) ?: continue
                                                        change.consume()
                                                        currentLink(link.target)
                                                    }
                                                }
                                            }
                                        },
                                    textStyle = TextStyle(color = colors.onSurface, fontFamily = FontFamily.Monospace,
                                        fontSize = prefs.fontSize.sp, lineHeight = (prefs.fontSize * 1.5f).sp),
                                    cursorBrush = SolidColor(colors.primary),
                                    onTextLayout = { layout = it },
                                    visualTransformation = VisualTransformation { text ->
                                        val styled = buildAnnotatedString {
                                            append(text)
                                            currentDocument?.links?.forEach {
                                                if (it.start >= 0 && it.end <= text.length) addStyle(
                                                    SpanStyle(color = colors.primary, textDecoration = TextDecoration.Underline), it.start, it.end)
                                            }
                                        }
                                        TransformedText(styled, OffsetMapping.Identity)
                                    },
                                    decorationBox = { inner ->
                                        Box {
                                            if (source.isEmpty()) Text(s.text("# 你的标题\n\n开始记录…", "# Your heading\n\nStart writing…", "# 見出し\n\n書き始める…"),
                                                fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant.copy(alpha = .75f))
                                            inner()
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                if (activeMode != MarkdownMode.SOURCE) Surface(Modifier.weight(1f).fillMaxHeight(), color = colors.surface, shape = RoundedCornerShape(10.dp)) {
                    Column(Modifier.fillMaxSize().verticalScroll(readScroll).padding(horizontal = 16.dp, vertical = 12.dp)) {
                        val systemUri = LocalUriHandler.current
                        val handler = remember(systemUri) { object : UriHandler {
                            override fun openUri(uri: String) {
                                // Internal and relative links go through the notebook resolver; remote websites open only on user click.
                                if (uri.startsWith("https://", true) || uri.startsWith("http://", true)) {
                                    runCatching { systemUri.openUri(uri) }
                                } else currentLink(uri)
                            }
                        } }
                        val typography = MaterialTheme.typography
                        val body = typography.bodyLarge.copy(fontSize = prefs.fontSize.sp, lineHeight = (prefs.fontSize * 1.5f).sp)
                        val mdTypography = markdownTypography(
                            h1 = typography.titleLarge.copy(fontSize = (prefs.fontSize + 7).sp, lineHeight = (prefs.fontSize + 13).sp, fontWeight = FontWeight.SemiBold),
                            h2 = typography.titleMedium.copy(fontSize = (prefs.fontSize + 4).sp, lineHeight = (prefs.fontSize + 10).sp, fontWeight = FontWeight.SemiBold),
                            h3 = typography.titleSmall.copy(fontSize = (prefs.fontSize + 2).sp, lineHeight = (prefs.fontSize + 8).sp, fontWeight = FontWeight.SemiBold),
                            h4 = body.copy(fontWeight = FontWeight.SemiBold), h5 = body.copy(fontWeight = FontWeight.Medium), h6 = body.copy(fontWeight = FontWeight.Medium),
                            text = body, paragraph = body, ordered = body, bullet = body, table = body,
                        )
                        fun numbered(base: MarkdownComponent): MarkdownComponent = { model ->
                            val heading = headings.firstOrNull { it.offset == model.node.startOffset }
                            if (heading == null) base(model) else {
                                val requester = remember { BringIntoViewRequester() }
                                LaunchedEffect(localAnchor) {
                                    if (localAnchor?.first == heading.anchor) requester.bringIntoView()
                                }
                                Row(Modifier.fillMaxWidth().testTag("markdown-heading:${heading.anchor}").bringIntoViewRequester(requester).padding(top = 6.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Text(heading.number, color = colors.primary, fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    Box(Modifier.weight(1f)) { base(model) }
                                }
                            }
                        }
                        val components = markdownComponents(
                            heading1 = numbered(CurrentComponentsBridge.heading1), heading2 = numbered(CurrentComponentsBridge.heading2),
                            heading3 = numbered(CurrentComponentsBridge.heading3), heading4 = numbered(CurrentComponentsBridge.heading4),
                            heading5 = numbered(CurrentComponentsBridge.heading5), heading6 = numbered(CurrentComponentsBridge.heading6),
                            setextHeading1 = numbered(CurrentComponentsBridge.setextHeading1), setextHeading2 = numbered(CurrentComponentsBridge.setextHeading2),
                        )
                        CompositionLocalProvider(LocalUriHandler provides handler) {
                            SelectionContainer {
                                Markdown(source, modifier = Modifier.fillMaxWidth().testTag("markdown-preview"), typography = mdTypography,
                                    components = components, padding = markdownPadding(block = 1.dp, list = 2.dp, listItemTop = 1.dp, listItemBottom = 1.dp),
                                    error = { Text(s.text("无法渲染 Markdown，请切换到源码查看。", "Markdown could not be rendered; switch to Write.", "Markdown を表示できません。")) })
                            }
                        }
                    }
                }
                if (outline && sideOutline) Outline(s, headings, incoming, Modifier.width(148.dp).fillMaxHeight(),
                    onHeading = { if (activeMode == MarkdownMode.SOURCE) mode = MarkdownMode.READ; localAnchor = it.anchor to ++anchorSerial },
                    onIncoming = { currentLink("txtnote:${it.id}") })
            }
        }
    }

    if (insertLink) {
        AlertDialog(onDismissRequest = { insertLink = false }, title = { Text(s.text("引用另一篇笔记", "Link another note", "ノートをリンク")) },
            text = { Column {
                OutlinedTextField(linkQuery, { linkQuery = it }, singleLine = true, label = { Text(s.search) })
                Spacer(Modifier.height(8.dp))
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    notes.filter { it.id != draft.noteId && it.name.isMarkdownName() && it.name.contains(linkQuery, true) }.forEach { note ->
                        TextButton(onClick = {
                            val link = noteReference(note)
                            val start = value.selection.min.coerceIn(0, source.length)
                            val end = value.selection.max.coerceIn(start, source.length)
                            val updated = source.replaceRange(start, end, link)
                            selectedValue = TextFieldValue(updated, TextRange(start + link.length))
                            onChange(updated)
                            insertLink = false
                        }, modifier = Modifier.fillMaxWidth()) { Text(note.name.noteStem(), modifier = Modifier.weight(1f)) }
                    }
                }
            } }, confirmButton = { TextButton(onClick = { insertLink = false }) { Text(s.cancel) } })
    }
}

@Composable
private fun Outline(s: Strings, headings: List<Heading>, backlinks: List<Note>, modifier: Modifier,
                    onHeading: (Heading) -> Unit, onIncoming: (Note) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.background(colors.surfaceVariant.copy(alpha = .45f), RoundedCornerShape(10.dp))
        .verticalScroll(rememberScrollState()).padding(9.dp)) {
        Text(s.text("目录", "OUTLINE", "目次"), fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold, color = colors.primary)
        Spacer(Modifier.height(6.dp))
        if (headings.isEmpty()) Text(s.text("输入 # 标题生成目录", "Add a # heading", "# 見出しを入力"), fontSize = 12.sp, color = colors.onSurfaceVariant)
        headings.forEach { heading ->
            Row(Modifier.fillMaxWidth().testTag("outline:${heading.anchor}").clickable { onHeading(heading) }.padding(start = ((heading.number.count { it == '.' }).coerceAtMost(3) * 8).dp, top = 4.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                Text(heading.number, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = colors.primary)
                Text(heading.title, fontSize = 12.sp, color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(9.dp))
        Text(s.text("反向引用", "BACKLINKS", "バックリンク") + "  ${backlinks.size}", fontSize = 11.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 1.sp, color = colors.primary)
        if (backlinks.isEmpty()) Text(s.text("还没有引用", "No linked notes", "リンクなし"), fontSize = 12.sp, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
        backlinks.forEach { note -> Text(note.name.noteStem(), fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().testTag("backlink:${note.id}").clickable { onIncoming(note) }.padding(vertical = 5.dp), color = colors.primary) }
    }
}
