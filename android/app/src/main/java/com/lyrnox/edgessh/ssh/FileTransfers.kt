package com.lyrnox.edgessh.ssh

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal object FileTransfers {
    private const val BUFFER_SIZE = 32 * 1024

    /** 不依赖 available()，也不在内存中缓存整个文件。流由调用方关闭。 */
    fun copy(
        input: InputStream,
        output: OutputStream,
        checkActive: () -> Unit,
        progress: (Long) -> Unit,
        expectedSize: Long? = null,
    ): Long {
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        while (true) {
            checkActive()
            val count = input.read(buffer)
            checkActive()
            if (count < 0) break
            if (count == 0) throw IOException("读取文件时没有收到数据")
            if (expectedSize != null && count > expectedSize - total) {
                throw IOException("文件大小发生变化，请刷新后重试")
            }
            output.write(buffer, 0, count)
            total += count
            progress(total)
        }
        if (expectedSize != null && expectedSize != total) {
            throw IOException("文件大小发生变化或传输不完整，请刷新后重试")
        }
        output.flush()
        checkActive()
        return total
    }

    /** 先写入同目录临时文件，只有全部写完、关闭成功后才发布。 */
    suspend fun downloadTo(file: File, write: suspend (File) -> Unit) {
        val dir = requireNotNull(file.absoluteFile.parentFile) { "保存路径无效" }
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("创建保存目录失败")
        val temp = File.createTempFile(".download-", ".part", dir)
        try {
            write(temp)
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } finally {
            temp.delete()
        }
    }
}
