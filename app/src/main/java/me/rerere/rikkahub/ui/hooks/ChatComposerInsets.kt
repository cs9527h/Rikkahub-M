package me.rerere.rikkahub.ui.hooks

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * The composer owns these insets. The scroll follower observes the same union: the navigation bar
 * is already reserved before the keyboard opens, so it must not count again as keyboard travel.
 */
@Composable
internal fun rememberChatComposerInsets(
    ime: WindowInsets = WindowInsets.ime,
    navigationBars: WindowInsets = WindowInsets.navigationBars,
): WindowInsets = remember(ime, navigationBars) { ime.union(navigationBars) }
