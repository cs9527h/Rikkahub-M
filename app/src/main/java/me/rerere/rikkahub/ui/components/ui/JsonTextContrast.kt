package me.rerere.rikkahub.ui.components.ui

/** The JSON inspector uses small text; require 4.5:1 for its optional accent colors. */
internal fun hasReadableJsonTextContrast(textLuminance: Float, backgroundLuminance: Float): Boolean =
    (maxOf(textLuminance, backgroundLuminance) + 0.05f) /
        (minOf(textLuminance, backgroundLuminance) + 0.05f) >= 4.5f
