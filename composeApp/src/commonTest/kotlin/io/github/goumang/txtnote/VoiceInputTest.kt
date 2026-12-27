package io.github.goumang.txtnote

import io.github.goumang.txtnote.model.Language
import io.github.goumang.txtnote.ui.appendVoiceInput
import io.github.goumang.txtnote.ui.speechTag
import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceInputTest {
    @Test fun existingTextAndSpacingArePreserved() {
        assertEquals("旧文  \n你好", appendVoiceInput("旧文  ", " 你好 ", false))
        assertEquals("Existing\nNext", appendVoiceInput("Existing\n", "Next", false))
        assertEquals("# Heading\n\nIdea", appendVoiceInput("# Heading", "Idea", true))
        assertEquals("# Heading\n\nIdea", appendVoiceInput("# Heading\n", "Idea", true))
        assertEquals("# Heading\n\nIdea", appendVoiceInput("# Heading\n\n", "Idea", true))
    }

    @Test fun emptyOrCancelledInputDoesNotModifyTheNote() {
        assertEquals("Keep", appendVoiceInput("Keep", " \t\n", false))
        assertEquals("", appendVoiceInput("", "", true))
        assertEquals("新想法", appendVoiceInput("", "新想法", true))
    }

    @Test fun recognitionLanguageIsExplicit() {
        assertEquals("zh-CN", Language.ZH.speechTag())
        assertEquals("en-US", Language.EN.speechTag())
        assertEquals("ja-JP", Language.JA.speechTag())
    }
}
