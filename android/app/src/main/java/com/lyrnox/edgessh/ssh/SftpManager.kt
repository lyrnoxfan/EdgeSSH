package com.lyrnox.edgessh.ssh

import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.RenameFlags
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.sftp.SFTPException

/** 每条 SSH 连接懒建一个 SFTP 通道；阻塞的关闭操作也应从 IO 线程调用。 */
class SftpManager(private val conn: SshConnection) {
    data class Entry(
        val name: String,
        val path: String,
        val isDir: Boolean,
        val size: Long,
        val lastModified: Long,
        val isLink: Boolean = false,
    )

    private val lock = Any()
    private var sftp: SFTPClient? = null

    private fun client(): SFTPClient = synchronized(lock) {
        sftp ?: conn.openSftp().also { sftp = it }
    }

    suspend fun listDir(path: String): List<Entry> = withContext(Dispatchers.IO) {
        val dir = RemotePaths.directory(path)
        val c = client()
        check(c.lstat(dir).type == FileMode.Type.DIRECTORY) { "文件夹已变化，请返回上级目录" }
        c.ls(dir).asSequence()
            .filter { RemotePaths.nameError(it.name) == null }
            .distinctBy { it.name }
            .map { info ->
                ensureActive()
                val attrs = info.attributes
                Entry(
                    name = info.name,
                    path = RemotePaths.join(dir, info.name),
                    isDir = attrs.type == FileMode.Type.DIRECTORY,
                    size = if (attrs.has(FileAttributes.Flag.SIZE)) attrs.size else -1L,
                    lastModified = attrs.mtime * 1000L,
                    isLink = attrs.type == FileMode.Type.SYMLINK,
                )
            }
            .sortedWith(compareBy<Entry> { !it.isDir }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            .toList()
    }

    suspend fun download(remotePath: String, localFile: File) = download(remotePath, localFile) {}

    internal suspend fun download(remotePath: String, localFile: File, progress: (Long) -> Unit) =
        withContext(Dispatchers.IO) {
            val path = RemotePaths.target(remotePath)
            val c = client()
            check(c.lstat(path).type == FileMode.Type.REGULAR) { "仅支持下载普通文件" }
            FileTransfers.downloadTo(localFile) { temp ->
                c.open(path).use { remote ->
                    val attrs = remote.fetchAttributes()
                    val size = attrs.size.takeIf { attrs.has(FileAttributes.Flag.SIZE) }
                    remote.ReadAheadRemoteFileInputStream(4).use { input ->
                        temp.outputStream().use { output ->
                            runInterruptible {
                                FileTransfers.copy(input, output, { ensureActive() }, progress, size)
                            }
                        }
                    }
                }
                ensureActive()
            }
        }

    /** 保留原有覆盖接口；界面只在用户确认后才启用覆盖。输入流由调用方关闭。 */
    suspend fun uploadStream(input: InputStream, remotePath: String) =
        uploadStream(input, remotePath, overwrite = true) {}

    internal suspend fun uploadStream(
        input: InputStream,
        remotePath: String,
        overwrite: Boolean,
        progress: (Long) -> Unit,
    ): Unit = withContext(Dispatchers.IO) {
        val path = RemotePaths.target(remotePath)
        val c = client()
        val existing = try {
            c.lstat(path)
        } catch (e: SFTPException) {
            if (e.statusCode != Response.StatusCode.NO_SUCH_FILE) throw e
            null
        }
        if (existing != null) {
            check(overwrite) { "目标已存在，请刷新后重试" }
            check(existing.type == FileMode.Type.REGULAR) { "仅支持覆盖普通文件" }
        }
        ensureActive()
        val temp = RemotePaths.join(RemotePaths.parent(path), ".upload-${UUID.randomUUID()}.part")
        val remote = c.open(
            temp,
            setOf(OpenMode.CREAT, OpenMode.EXCL, OpenMode.WRITE),
            FileAttributes.Builder().withPermissions(0x180).build(), // 0600
        )
        try {
            remote.use { handle ->
                handle.RemoteFileOutputStream(0L, 4).use { output ->
                    runInterruptible {
                        FileTransfers.copy(input, output, { ensureActive() }, progress)
                    }
                }
                // Keep ordinary rwx bits on replacement (e.g. executable scripts), never setuid/gid.
                if (existing != null) {
                    ensureActive()
                    val mode = existing.mode.permissionsMask and 0x1ff
                    handle.setAttributes(FileAttributes.Builder().withPermissions(mode).build())
                }
            }
            ensureActive()
            // 普通 rename 不覆盖同名目标。服务器不支持原子替换时保留原文件并报错。
            if (existing != null) c.rename(temp, path, setOf(RenameFlags.OVERWRITE, RenameFlags.ATOMIC))
            else c.rename(temp, path)
        } catch (failure: Throwable) {
            try {
                c.rm(temp)
            } catch (cleanup: Exception) {
                failure.addSuppressed(cleanup)
            }
            throw failure
        }
    }

    suspend fun mkdir(path: String) = withContext(Dispatchers.IO) {
        client().mkdir(RemotePaths.target(path))
    }

    suspend fun rename(oldPath: String, newPath: String) = withContext(Dispatchers.IO) {
        client().rename(RemotePaths.target(oldPath), RemotePaths.target(newPath))
    }

    suspend fun delete(entry: Entry) = withContext(Dispatchers.IO) {
        require(entry.path.substringAfterLast('/') == entry.name) { "文件名与路径不符" }
        val c = client()
        val parent = RemotePaths.parent(RemotePaths.target(entry.path))
        check(c.canonicalize(parent) == parent) { "上级路径指向其他位置，请刷新后重试" }
        deleteRemoteTree(
            root = entry.path,
            allowDirectory = entry.isDir && !entry.isLink,
            isDirectory = { c.lstat(it).type == FileMode.Type.DIRECTORY },
            children = { dir -> c.ls(dir).map { it.name } },
            removeFile = c::rm,
            removeDirectory = c::rmdir,
            checkActive = { ensureActive() },
        )
    }

    fun close() {
        val client = synchronized(lock) { sftp.also { sftp = null } }
        runCatching { client?.close() }
    }
}
