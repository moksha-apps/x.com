@file:OptIn(ExperimentalComposeUiApi::class)

package applet

import android.os.Bundle
import android.os.Handler
import android.view.KeyEvent
import android.view.inputmethod.CompletionInfo
import android.view.inputmethod.CorrectionInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.SurroundingText
import android.view.inputmethod.TextAttribute
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest

/**
 * Ties the keyboard to what the fields inside stand for. [ground] is that: who is proven, or which draft may be changed,
 * and null while nothing may be typed. A keyboard keeps a word back until it is finished, so it can still send one long
 * after the field was closed. Each connection to it therefore ends for good when its ground changes. The next one begins
 * with the words the field accepted last. A key that is held down ends the same way, see [Touches.key].
 */
@Composable
fun Typing(touches: Touches, ground: () -> Any?, content: @Composable () -> Unit) {
    val now by rememberUpdatedState(ground)
    DisposableEffect(touches) { onDispose(touches.heed { now() }) }
    val ties = remember {
        PlatformTextInputInterceptor { request, next ->
            touches.writes()
            snapshotFlow { now() }.collectLatest { mine ->
                if (mine == null) awaitCancellation()
                var ended = false
                try {
                    next.startInputMethod(PlatformTextInputMethodRequest { info ->
                        Tie(request.createInputConnection(info)) { if (!ended && now() != mine) ended = true; !ended }
                    })
                } finally { ended = true }
            }
            awaitCancellation()
        }
    }
    InterceptPlatformTextInput(ties, content)
}

/** One connection to the keyboard. Once it no longer [holds] it changes nothing and tells nothing. */
private class Tie(target: InputConnection, private val holds: () -> Boolean) : InputConnectionWrapper(target, false) {
    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = if (holds()) super.getTextBeforeCursor(n, flags) else null
    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence? = if (holds()) super.getTextAfterCursor(n, flags) else null
    override fun getSelectedText(flags: Int): CharSequence? = if (holds()) super.getSelectedText(flags) else null
    override fun getSurroundingText(before: Int, after: Int, flags: Int): SurroundingText? = if (holds()) super.getSurroundingText(before, after, flags) else null
    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? = if (holds()) super.getExtractedText(request, flags) else null
    override fun getCursorCapsMode(modes: Int) = if (holds()) super.getCursorCapsMode(modes) else 0
    override fun requestCursorUpdates(mode: Int) = holds() && super.requestCursorUpdates(mode)
    override fun requestCursorUpdates(mode: Int, filter: Int) = holds() && super.requestCursorUpdates(mode, filter)
    override fun setComposingText(text: CharSequence?, at: Int) = holds() && super.setComposingText(text, at)
    override fun setComposingText(text: CharSequence, at: Int, about: TextAttribute?) = holds() && super.setComposingText(text, at, about)
    override fun setComposingRegion(start: Int, end: Int) = holds() && super.setComposingRegion(start, end)
    override fun setComposingRegion(start: Int, end: Int, about: TextAttribute?) = holds() && super.setComposingRegion(start, end, about)
    override fun finishComposingText() = holds() && super.finishComposingText()
    override fun commitText(text: CharSequence?, at: Int) = holds() && super.commitText(text, at)
    override fun commitText(text: CharSequence, at: Int, about: TextAttribute?) = holds() && super.commitText(text, at, about)
    override fun replaceText(start: Int, end: Int, text: CharSequence, at: Int, about: TextAttribute?) = holds() && super.replaceText(start, end, text, at, about)
    override fun commitCompletion(text: CompletionInfo?) = holds() && super.commitCompletion(text)
    override fun commitCorrection(text: CorrectionInfo?) = holds() && super.commitCorrection(text)
    override fun commitContent(content: InputContentInfo, flags: Int, more: Bundle?) = holds() && super.commitContent(content, flags, more)
    override fun deleteSurroundingText(before: Int, after: Int) = holds() && super.deleteSurroundingText(before, after)
    override fun deleteSurroundingTextInCodePoints(before: Int, after: Int) = holds() && super.deleteSurroundingTextInCodePoints(before, after)
    override fun setSelection(start: Int, end: Int) = holds() && super.setSelection(start, end)
    override fun performEditorAction(action: Int) = holds() && super.performEditorAction(action)
    override fun performContextMenuAction(id: Int) = holds() && super.performContextMenuAction(id)
    override fun performPrivateCommand(action: String?, data: Bundle?) = holds() && super.performPrivateCommand(action, data)
    override fun performSpellCheck() = holds() && super.performSpellCheck()
    override fun sendKeyEvent(event: KeyEvent?) = holds() && super.sendKeyEvent(event)
    override fun beginBatchEdit() = holds() && super.beginBatchEdit()
    override fun endBatchEdit() = holds() && super.endBatchEdit()
}
