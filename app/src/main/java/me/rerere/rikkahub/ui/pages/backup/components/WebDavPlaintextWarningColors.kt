package me.rerere.rikkahub.ui.pages.backup.components

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

internal data class WebDavPlaintextWarningColors(val text: Color, val container: Color)

internal fun webDavPlaintextWarningColors(scheme: ColorScheme) = WebDavPlaintextWarningColors(
    text = scheme.onErrorContainer,
    container = scheme.errorContainer,
)
