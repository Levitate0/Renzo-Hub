package top.levitatemedia.renzo.hub.desktop

import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.delay

/*
 * Windows keeps the system clipboard locked for a moment after each copy, and
 * AWT throws IllegalStateException ("cannot open system clipboard") instead of
 * waiting. Compose's text fields don't catch it, so a fast Ctrl+C took the
 * window down with an error. These wrappers retry briefly, then give up quietly.
 */

private const val TRIES = 5
private const val WAIT_MS = 40L

private inline fun <T> retryingBlocking(fallback: T, block: () -> T): T {
    repeat(TRIES) { attempt ->
        try { return block() } catch (_: IllegalStateException) {
            if (attempt < TRIES - 1) Thread.sleep(WAIT_MS)
        }
    }
    return fallback
}

internal class SafeClipboard(private val real: Clipboard) : Clipboard {
    private suspend inline fun <T> retrying(fallback: T, block: () -> T): T {
        repeat(TRIES) { attempt ->
            try { return block() } catch (_: IllegalStateException) {
                if (attempt < TRIES - 1) delay(WAIT_MS)
            }
        }
        return fallback
    }

    override suspend fun getClipEntry(): ClipEntry? = retrying(null) { real.getClipEntry() }
    override suspend fun setClipEntry(clipEntry: ClipEntry?) = retrying(Unit) { real.setClipEntry(clipEntry) }
    override val nativeClipboard get() = real.nativeClipboard
}

@Suppress("DEPRECATION")
internal class SafeClipboardManager(private val real: ClipboardManager) : ClipboardManager {
    override fun setText(annotatedString: AnnotatedString) = retryingBlocking(Unit) { real.setText(annotatedString) }
    override fun getText(): AnnotatedString? = retryingBlocking(null) { real.getText() }
    override fun hasText(): Boolean = retryingBlocking(false) { real.hasText() }
    override fun getClip(): ClipEntry? = retryingBlocking(null) { real.getClip() }
    override fun setClip(clipEntry: ClipEntry?) = retryingBlocking(Unit) { real.setClip(clipEntry) }
    override val nativeClipboard get() = real.nativeClipboard
}
