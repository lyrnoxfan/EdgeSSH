package com.lyrnox.edgessh.terminal

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.channels.Channel

/** 独立于网络写入持续排空 Termux 的 4 KiB 输入队列，避免慢连接阻塞键盘。 */
internal class TerminalInputBuffer(private val limit: Int = 256 * 1024) {
    private val pending = ByteArrayOutputStream()
    private val ready = Channel<Unit>(Channel.CONFLATED)

    fun offer(bytes: ByteArray, count: Int) {
        synchronized(pending) {
            if (count > limit - pending.size()) throw InputBacklogException()
            pending.write(bytes, 0, count)
        }
        ready.trySend(Unit)
    }

    suspend fun writeTo(output: OutputStream) {
        for (signal in ready) {
            // 只在锁内取快照；网络写入期间输入线程仍可继续接收按键。
            val batch = synchronized(pending) {
                pending.toByteArray().also { pending.reset() }
            }
            if (batch.isNotEmpty()) {
                output.write(batch)
                output.flush()
            }
        }
    }

    fun close() { ready.close() }
}

internal class InputBacklogException : IOException("待发送的输入过多，连接已停止。请检查网络后重连。")

internal object TerminalText {
    const val MAX_LENGTH = 32 * 1024

    /** 丢弃控制序列引导符及其他不可见按键；保留换行供明确确认的多行粘贴使用。 */
    fun forPaste(text: String): String = text.replace("\r\n", "\n").replace('\r', '\n')
        .filter { it == '\n' || it == '\t' || !it.isISOControl() }

    /** “填入”永不发送换行或 Tab，防止误执行或触发补全。 */
    fun forFill(text: String): String = forPaste(text).replace('\n', ' ').replace('\t', ' ')
}
