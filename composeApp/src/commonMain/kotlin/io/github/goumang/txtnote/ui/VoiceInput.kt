package io.github.goumang.txtnote.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.goumang.txtnote.model.Language
import io.github.goumang.txtnote.platform.PlatformServices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Add a reviewed transcript without replacing a single character of the existing note. */
internal fun appendVoiceInput(content: String, transcript: String, markdown: Boolean): String {
    val text = transcript.trim()
    if (text.isEmpty()) return content
    val separator = when {
        content.isEmpty() -> ""
        markdown && content.endsWith("\n\n") -> ""
        markdown && content.endsWith("\n") -> "\n"
        markdown -> "\n\n"
        content.endsWith("\n") -> ""
        else -> "\n"
    }
    return content + separator + text
}

internal fun Language.speechTag() = when (this) {
    Language.ZH -> "zh-CN"
    Language.EN -> "en-US"
    Language.JA -> "ja-JP"
}

/**
 * The recognizer is an explicit user action, with a separately editable result.
 * A blank/cancelled transcript cannot modify the note.
 */
@Composable
internal fun VoiceInputDialog(s: Strings, platform: PlatformServices, onDismiss: () -> Unit, onInsert: (String) -> Unit) {
    var transcript by remember { mutableStateOf("") }
    var language by remember { mutableStateOf(s.language) }
    var listening by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val direct = platform.hasDirectSpeechInput
    val hint = when {
        direct -> s.text(
            "使用设备语音识别服务，语音可能由设备服务在线处理。txtNote 不保存或上传录音。请确认文字后再添加。",
            "Your device’s speech provider may process audio online. txtNote does not save or upload recordings. Review the text before adding.",
            "端末の音声認識サービスは音声をオンラインで処理する場合があります。txtNote は録音を保存・送信しません。追加前に確認してください。")
        platform.platformName == "iOS" -> s.text(
            "点下方文本框，使用系统键盘上的麦克风听写；请确认文字后再添加。",
            "Tap the field, use the microphone on your system keyboard, then review the text before adding.",
            "下の入力欄をタップし、システムキーボードのマイクで音声入力してから追加してください。")
        platform.platformName.contains("Mac", ignoreCase = true) -> s.text(
            "点下方文本框，使用 macOS 系统听写快捷键；请确认文字后再添加。",
            "Tap the field and use the macOS Dictation shortcut. Review the text before adding.",
            "下の入力欄で macOS の音声入力ショートカットを使い、確認してから追加してください。")
        platform.platformName.contains("Windows", ignoreCase = true) -> s.text(
            "点下方文本框，按 Win+H 启动 Windows 语音输入；请确认文字后再添加。",
            "Tap the field, press Win+H for Windows voice typing, and review the text before adding.",
            "下の入力欄で Win+H を押して Windows 音声入力を起動し、確認してから追加してください。")
        else -> s.text(
            "如果你的系统或输入法支持语音听写，可以在下方文本框听写；也可以直接输入文字。",
            "If your OS or keyboard provides dictation, use it in the field below. Typing is also available.",
            "OS または入力方式が音声入力に対応していれば、下の入力欄で利用できます。")
    }
    AlertDialog(
        onDismissRequest = { if (!listening) onDismiss() },
        icon = { Icon(Icons.Default.Mic, null) },
        title = { Text(s.text("语音输入", "Voice input", "音声入力")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(hint, style = MaterialTheme.typography.bodySmall)
                if (direct) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(Language.ZH to "中文", Language.EN to "English", Language.JA to "日本語").forEach { (value, label) ->
                            FilterChip(selected = value == language, onClick = { language = value },
                                enabled = !listening, label = { Text(label) })
                        }
                    }
                    OutlinedButton(onClick = {
                        error = false
                        listening = true
                        scope.launch {
                            try {
                                platform.recognizeSpeech(language.speechTag())?.trim()?.takeIf { it.isNotEmpty() }?.let { transcript = it }
                            } catch (failure: CancellationException) {
                                throw failure
                            } catch (_: Exception) {
                                error = true
                            } finally { listening = false }
                        }
                    }, enabled = !listening, modifier = Modifier.fillMaxWidth().testTag("voice-start")) {
                        Icon(Icons.Default.Mic, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (listening) s.text("识别中…", "Recognizing…", "認識中…")
                            else if (transcript.isBlank()) s.text("开始识别", "Start recognition", "認識開始")
                            else s.text("重新识别", "Recognize again", "再認識"))
                    }
                    if (error) Text(s.text(
                        "设备语音服务不可用。可在下方使用键盘的语音输入或手动输入。",
                        "Speech service is unavailable. Use keyboard dictation or type below.",
                        "音声サービスが利用できません。下の入力欄を利用してください。"), color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(transcript, { transcript = it },
                    enabled = !listening,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("voice-transcript"),
                    label = { Text(s.text("确认转写文字", "Review transcript", "認識内容の確認")) }, minLines = 3, maxLines = 6)
                if (!direct) LaunchedEffect(Unit) { focus.requestFocus() }
            }
        },
        confirmButton = {
            Button(onClick = { onInsert(transcript) }, enabled = !listening && transcript.isNotBlank(),
                modifier = Modifier.testTag("voice-insert")) { Text(s.text("添加到正文", "Add to note", "本文に追加")) }
        },
        dismissButton = { TextButton(enabled = !listening, onClick = onDismiss) { Text(s.cancel) } }
    )
}
