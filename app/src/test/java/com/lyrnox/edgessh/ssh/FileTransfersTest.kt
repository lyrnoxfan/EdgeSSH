package com.lyrnox.edgessh.ssh

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileTransfersTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun streamsUnknownLengthWithBoundedBufferAndLongProgress() {
        val size = Int.MAX_VALUE.toLong() + 1234
        var remaining = size
        var sent = 0L
        var last = 0L
        val source = object : InputStream() {
            override fun read(): Int = error("unexpected single-byte read")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                assertTrue(b.size <= 32 * 1024)
                if (remaining == 0L) return -1
                val count = minOf(remaining, len.toLong()).toInt()
                remaining -= count
                return count
            }
        }
        val target = object : OutputStream() {
            override fun write(b: Int) = error("unexpected single-byte write")
            override fun write(b: ByteArray, off: Int, len: Int) { sent += len }
        }
        assertEquals(size, FileTransfers.copy(source, target, {}, { last = it }))
        assertEquals(size, sent)
        assertEquals(size, last)
    }

    @Test fun checksCancellationBetweenChunksAndDetectsTruncation() {
        val target = ByteArrayOutputStream()
        assertThrows(CancellationException::class.java) {
            FileTransfers.copy(ByteArray(65536).inputStream(), target, {
                if (target.size() > 0) throw CancellationException()
            }, {})
        }
        assertTrue(target.size() in 1..32768)
        assertThrows(IOException::class.java) {
            FileTransfers.copy(ByteArray(1).inputStream(), target, {}, {}, expectedSize = 2L)
        }
    }

    @Test fun failedOrCancelledDownloadDoesNotReplaceOriginalOrLeaveParts() {
        val file = folder.newFile("a")
        file.writeText("original")
        listOf(IOException("read failed"), CancellationException()).forEach { failure ->
            assertThrows(failure.javaClass) {
                runBlocking { FileTransfers.downloadTo(file) { it.writeText("partial"); throw failure } }
            }
            assertEquals("original", file.readText())
            assertEquals(listOf("a"), folder.root.list()?.toList())
        }
        runBlocking { FileTransfers.downloadTo(file) { it.writeText("complete") } }
        assertEquals("complete", file.readText())
    }
}
