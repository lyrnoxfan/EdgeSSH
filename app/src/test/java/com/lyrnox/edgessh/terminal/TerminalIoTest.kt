package com.lyrnox.edgessh.terminal

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TerminalIoTest {
    @Test(timeout = 3000)
    fun largeInputPreservesOrderAcrossUtf8BoundariesAndBufferReuse() = runBlocking {
        val input = TerminalInputBuffer()
        val expected = "中文🙂\u001B[A\r".repeat(3000).encodeToByteArray()
        val scratch = ByteArray(4096)
        for (offset in expected.indices step scratch.size) {
            val end = minOf(expected.size, offset + scratch.size)
            expected.copyInto(scratch, 0, offset, end)
            input.offer(scratch, end - offset)
            scratch.fill(0)
        }
        input.close()
        val result = ByteArrayOutputStream()
        input.writeTo(result)
        assertArrayEquals(expected, result.toByteArray())
    }

    @Test
    fun backlogFailsExplicitlyInsteadOfDroppingPartOfACommand() {
        val input = TerminalInputBuffer(limit = 4)
        input.offer(byteArrayOf(1, 2, 3), 3)
        assertThrows(InputBacklogException::class.java) { input.offer(byteArrayOf(4, 5), 2) }
        input.close()
        val result = ByteArrayOutputStream()
        runBlocking { input.writeTo(result) }
        assertArrayEquals(byteArrayOf(1, 2, 3), result.toByteArray())
    }

    @Test
    fun downstreamWriteFailuresReachTheController() {
        val input = TerminalInputBuffer()
        input.offer(byteArrayOf(1), 1)
        input.close()
        val broken = object : OutputStream() {
            override fun write(b: Int) { throw IOException("closed") }
        }
        assertThrows(IOException::class.java) { runBlocking { input.writeTo(broken) } }
    }

    @Test
    fun fillNeverSendsReturnOrControlKeys() {
        assertEquals("甲 乙 丙 丁 ", TerminalText.forFill("甲\r\n乙\r丙\n丁\t\u0003\u001b\u009b"))
    }

    @Test
    fun pasteRetainsVisibleUnicodeAndNormalizesLineBreaks() {
        assertEquals("远程🙂\n\t下一行\n", TerminalText.forPaste("远程🙂\r\n\t下一行\r\u0000\u007f"))
    }
}
