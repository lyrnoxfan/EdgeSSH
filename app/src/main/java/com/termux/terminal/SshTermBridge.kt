package com.termux.terminal

import androidx.annotation.MainThread

/** 仅在此处访问同包的 Termux v0.118.3 会话字段；不启动本地进程。 */
object SshTermBridge {
    @MainThread
    fun createSession(client: TerminalSessionClient, transcriptRows: Int = 5000): TerminalSession {
        val session = TerminalSession(null, null, null, null, transcriptRows, client)
        // TerminalSession.write 仅在 pid > 0 时入队。该会话绝不调用 finishIfRunning。
        session.mShellPid = 1
        val output = object : TerminalOutput() {
            override fun write(data: ByteArray, offset: Int, count: Int) {
                if (count > 0) session.write(data, offset, count)
            }
            override fun titleChanged(oldTitle: String?, newTitle: String?) =
                session.titleChanged(oldTitle, newTitle)
            override fun onBell() = session.onBell()
            override fun onColorsChanged() = session.onColorsChanged()

            // 远端 OSC 52 不应修改本机剪贴板。用户选区的复制/粘贴仍走 TerminalSession。
            override fun onCopyTextToClipboard(text: String?) = Unit
            override fun onPasteTextFromClipboard() = Unit
        }
        session.mEmulator = TerminalEmulator(output, 80, 24, 0, 0, transcriptRows, client).apply {
            mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND] = 0xFF071D20.toInt()
            mColors.mCurrentColors[TextStyle.COLOR_INDEX_FOREGROUND] = 0xFFDFF7EF.toInt()
            mColors.mCurrentColors[TextStyle.COLOR_INDEX_CURSOR] = 0xFF6EEBC6.toInt()
        }
        return session
    }

    /**
     * 调用方在主线程同步消费一块数据后再复用读缓冲。直接送入同一个模拟器以保留
     * 跨包 UTF-8 / ANSI 状态，并绕开 Termux 4 KiB 队列“写完才发通知”的死锁。
     */
    @MainThread
    fun feedOutput(
        session: TerminalSession,
        data: ByteArray,
        offset: Int = 0,
        count: Int = data.size - offset,
    ) {
        require(offset in 0..data.size && count in 0..(data.size - offset))
        if (count == 0 || !session.isRunning) return
        val chunk = if (offset == 0) data else data.copyOfRange(offset, offset + count)
        session.mEmulator.append(chunk, count)
        session.mClient.onTextChanged(session)
    }

    /** 仅供独立输入线程阻塞读取，关闭会话时唤醒并返回 -1。 */
    fun readInput(session: TerminalSession, buf: ByteArray): Int =
        session.mTerminalToProcessIOQueue.read(buf, true)

    fun columns(session: TerminalSession): Int = session.mEmulator?.mColumns ?: 80
    fun rows(session: TerminalSession): Int = session.mEmulator?.mRows ?: 24

    fun close(session: TerminalSession) {
        synchronized(session) { session.mShellPid = -1 }
        session.mTerminalToProcessIOQueue.close()
        session.mProcessToTerminalIOQueue.close()
    }
}
