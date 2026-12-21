package top.levitatemedia.renzo.hub.core

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable

/**
 * Copyable text on touch and desktop. On TV a SelectionContainer is a D-pad
 * stop that draws no focus ring (and a remote can't select text), so the
 * text is plain there.
 */
@Composable
fun HubSelectable(content: @Composable () -> Unit) {
    if (HubPlatform.isTv) content() else SelectionContainer(content = content)
}
