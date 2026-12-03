package me.rerere.rikkahub.ui.a11y

import androidx.annotation.StringRes
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.ViewOff
import me.rerere.rikkahub.R

@Composable
internal fun CredentialVisibilityButton(
    @StringRes credentialLabel: Int,
    visible: Boolean,
    onClick: () -> Unit,
) {
    val actionLabel = stringResource(
        if (visible) R.string.setting_provider_page_hide_credential else R.string.setting_provider_page_show_credential,
        stringResource(credentialLabel),
    )
    IconButton(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = actionLabel },
    ) {
        Icon(
            imageVector = if (visible) HugeIcons.ViewOff else HugeIcons.View,
            contentDescription = null,
        )
    }
}
