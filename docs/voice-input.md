# Voice input / 语音输入

## 使用方式 / Usage

1. 打开或新建 TXT / Markdown 笔记，点击编辑器底部麦克风。
2. Android：选择语言，点「开始识别」，使用设备的语音识别界面。其他平台：使用设备系统键盘或系统听写功能在确认框内输入。
3. 检查、修改转写结果，点击「添加到正文」。原有文本保持不变，新增一行（Markdown 为独立段落）。
4. 取消、空转写或识别错误不会改变笔记；Android 仍按现有规则自动保存，iOS 和桌面仍按原规则持久化草稿、手动保存。

Open the microphone action in the editor, dictate using your device’s speech provider or system keyboard, review the transcript, and add it to the note. Existing content is preserved. Android can launch the recognition activity directly, while iOS and desktop depend on available system dictation. Existing autosave/explicit-save behavior is unchanged.

## 隐私 / Privacy

- 本应用仅在明确点击时打开 Android 语音识别服务；不新增录音权限、后台录音、音频存储或外部语音 API。
- 设备语音服务可能在线处理音频，请遵从所选服务的隐私条款。
- 只有用户确认添加的转写文字进入现有本地笔记存储；不新增文件格式或云同步。
- iOS 键盘听写、macOS 听写和 Windows 语音输入由操作系统管理；Linux 取决于配置。

The app itself handles only completed text, not audio. No API key is required. System providers may process audio online.

## Verification scope / 验证范围

Automated tests cover appended plain-text and Markdown spacing, cancellation, language tags, editor review and editing, and Android's actual activity-result and local autosave integration with a synthetic transcript. Speech-provider accuracy, system microphone availability, iOS keyboard dictation and OS-specific shortcuts need physical-device acceptance.

References:
- [Android RecognizerIntent](https://developer.android.com/reference/android/speech/RecognizerIntent)
- [Windows voice typing](https://support.microsoft.com/en-us/accessibility/windows/use-voice-typing-to-talk-instead-of-type-on-your-pc)
