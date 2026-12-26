@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package io.github.goumang.txtnote.ui

import androidx.compose.ui.input.pointer.*

internal actual fun PointerEvent.isPrimaryLinkPress(): Boolean = buttons.isPrimaryPressed || button == PointerButton.Primary
