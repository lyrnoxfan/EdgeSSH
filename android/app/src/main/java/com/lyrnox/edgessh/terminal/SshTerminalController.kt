package com.lyrnox.edgessh.terminal

import com.lyrnox.edgessh.ssh.ShellHandle
import com.lyrnox.edgessh.ssh.SshConnection
import com.termux.terminal.SshTermBridge
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 每个控制器仅服务一次连接。主线程构造，start / close 在 IO 线程执行。 */
class SshTerminalController(
    private val conn: SshConnection,
    sessionClient: TerminalSessionClient,
    transcriptRows: Int = 5000,
) {
    val termSession: TerminalSession = SshTermBridge.createSession(sessionClient, transcriptRows)
    private val workers = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean()
    private val finished = CompletableDeferred<Exception?>()
    private val input = TerminalInputBuffer()
    private val sizes = Channel<Pair<Int, Int>>(Channel.CONFLATED)
    private var shell: ShellHandle? = null

    @Volatile var onDisconnected: (() -> Unit)? = null

    fun start(cols: Int, rows: Int) {
        check(started.compareAndSet(false, true) && !finished.isCompleted)
        val handle = try {
            conn.openShell(cols, rows)
        } catch (e: Exception) {
            close()
            throw e
        }
        val attached = synchronized(this) {
            if (!finished.isCompleted) shell = handle
            shell === handle
        }
        if (!attached) {
            handle.release()
            return
        }

        worker {
            val buffer = ByteArray(4096)
            while (isActive) {
                val n = SshTermBridge.readInput(termSession, buffer)
                if (n < 0) break
                if (n > 0) input.offer(buffer, n)
            }
        }
        worker { input.writeTo(handle.stdin) }
        worker {
            val buffer = ByteArray(16 * 1024)
            while (isActive) {
                val n = handle.stdout.read(buffer)
                if (n < 0) break
                if (n > 0) withContext(Dispatchers.Main) {
                    SshTermBridge.feedOutput(termSession, buffer, 0, n)
                }
            }
        }
        worker {
            var previous = cols to rows
            for (size in sizes) {
                // IME 动画及双指缩放期间合并连续尺寸，空闲时无轮询。
                delay(80)
                val latest = sizes.tryReceive().getOrNull() ?: size
                if (latest != previous) {
                    handle.shell.changeWindowDimensions(latest.first, latest.second, 0, 0)
                    previous = latest
                }
            }
        }
    }

    private fun worker(block: suspend CoroutineScope.() -> Unit) {
        workers.launch {
            try {
                block()
                finish(null, remote = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                finish(e, remote = true)
            }
        }
    }

    suspend fun awaitDisconnect(): Exception? = finished.await()

    fun sendWindowChange(cols: Int, rows: Int) {
        if (cols > 0 && rows > 0) sizes.trySend(cols to rows)
    }

    fun currentCols(): Int = SshTermBridge.columns(termSession)
    fun currentRows(): Int = SshTermBridge.rows(termSession)

    /** EOF、读写失败、主动断开可能同时到达，只有第一个负责释放资源。 */
    private fun finish(cause: Exception?, remote: Boolean) {
        if (!finished.complete(cause)) return
        val handle = synchronized(this) { shell.also { shell = null } }
        SshTermBridge.close(termSession)
        workers.cancel()
        sizes.close()
        input.close()
        handle?.release()
        conn.disconnect()
        if (remote) onDisconnected?.invoke()
        onDisconnected = null
    }

    private fun ShellHandle.release() {
        runCatching { shell.close() }
        runCatching { session.close() }
    }

    fun close() = finish(null, remote = false)
}
