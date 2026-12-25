package com.lyrnox.edgessh.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/** 由同一个会话复用的回调；不持有 Activity，重建视图无需重新登录。 */
internal class TerminalClient(
    private val current: () -> SshTerminalController?,
    private val paste: (String) -> Unit,
) : TerminalSessionClient, TerminalViewClient {
    private var viewRef: WeakReference<TerminalView>? = null
    private val view get() = viewRef?.get()?.takeIf { it.mTermSession === current()?.termSession }
    private var fontSp = 13

    fun attach(target: TerminalView, controller: SshTerminalController) {
        viewRef = WeakReference(target)
        target.setTerminalViewClient(this)
        target.updateFont()
        target.attachSession(controller.termSession)
        target.isFocusableInTouchMode = true
        target.post { if (target === view && target.isAttachedToWindow) target.requestFocus() }
    }

    fun detach(target: TerminalView) {
        if (viewRef?.get() === target) viewRef = null
        target.clearFocus()
    }

    private fun TerminalView.updateFont() {
        setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSp.toFloat(), resources.displayMetrics).roundToInt())
        invalidate()
    }

    override fun onScale(scale: Float): Float {
        if (scale in 0.9f..1.1f) return scale
        val next = (fontSp + if (scale > 1f) 1 else -1).coerceIn(9, 26)
        if (fontSp != next) {
            fontSp = next
            view?.updateFont()
        }
        return 1f
    }

    override fun onEmulatorSet() {
        val controller = current() ?: return
        if (view != null) controller.sendWindowChange(controller.currentCols(), controller.currentRows())
    }

    fun key(keyCode: Int) { view?.handleKeyCode(keyCode, 0) }

    fun keyboard() {
        val target = view ?: return
        target.requestFocus()
        target.context.getSystemService(InputMethodManager::class.java)?.showSoftInput(target, 0)
    }

    override fun onSingleTapUp(e: MotionEvent) = keyboard()

    override fun onTextChanged(changedSession: TerminalSession) {
        view?.takeIf { it.mTermSession === changedSession }?.onScreenUpdated()
    }

    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        val target = view?.takeIf { it.mTermSession === session } ?: return
        try {
            target.context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("终端选区", text))
        } catch (_: RuntimeException) {
            Toast.makeText(target.context, "复制失败，请缩短选区后重试", Toast.LENGTH_SHORT).show()
        }
    }

    fun pasteClipboard() {
        val target = view ?: return
        val text = try {
            target.context.getSystemService(ClipboardManager::class.java)?.primaryClip
                ?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        } catch (_: RuntimeException) { null }
        if (text.isNullOrEmpty()) {
            Toast.makeText(target.context, "剪贴板没有可粘贴的文字", Toast.LENGTH_SHORT).show()
        } else paste(text)
    }

    override fun onPasteTextFromClipboard(session: TerminalSession) {
        if (current()?.termSession === session) pasteClipboard()
    }

    // 主标题保持本地保存的主机名，不允许服务器 OSC 文本冒充连接状态。
    override fun onTitleChanged(changedSession: TerminalSession) = Unit
    override fun onSessionFinished(finishedSession: TerminalSession) = Unit
    override fun onBell(session: TerminalSession) = Unit
    override fun onColorsChanged(session: TerminalSession) = Unit
    override fun onTerminalCursorStateChange(state: Boolean) = Unit
    override fun getTerminalCursorStyle(): Int? = null
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = false
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = view != null
    override fun copyModeChanged(copyMode: Boolean) = Unit
    override fun onKeyDown(keyCode: Int, e: KeyEvent, currentSession: TerminalSession) = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey() = false
    override fun readAltKey() = false
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession) =
        codePoint !in 0..0x10FFFF || codePoint in 0xD800..0xDFFF

    // Termux 日志参数可能含终端输入、输出或转义序列，不写入设备日志。
    override fun logError(tag: String?, message: String?) = Unit
    override fun logWarn(tag: String?, message: String?) = Unit
    override fun logInfo(tag: String?, message: String?) = Unit
    override fun logDebug(tag: String?, message: String?) = Unit
    override fun logVerbose(tag: String?, message: String?) = Unit
    override fun logStackTraceWithMessage(tag: String?, message: String?, e: Exception?) = Unit
    override fun logStackTrace(tag: String?, e: Exception?) = Unit
}
