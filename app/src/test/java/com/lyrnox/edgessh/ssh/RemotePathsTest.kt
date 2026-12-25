package com.lyrnox.edgessh.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RemotePathsTest {
    @Test fun preservesValidNamesAndRoot() {
        assertEquals("/", RemotePaths.parent("/"))
        assertEquals("/", RemotePaths.parent("/abc/"))
        assertEquals("/abc", RemotePaths.parent("/abc/def//"))
        assertEquals("/.hidden", RemotePaths.join("/", ".hidden"))
        assertEquals("/目录/ a 📂 ", RemotePaths.join("/目录///", " a 📂 "))
    }

    @Test fun rejectsNonLeafNamesAndUnsafePaths() {
        listOf("", " ", ".", " .. ", "../file", "/file", "a\\b", "x\u0000", "a\nb", "\u202ex", "\ud800").forEach {
            assertThrows(IllegalArgumentException::class.java) { RemotePaths.join("/home", it) }
        }
        listOf("/", "//", "file", "/x/../y", "/./x", "/home//x", "/x/").forEach {
            assertThrows(IllegalArgumentException::class.java) { RemotePaths.target(it) }
        }
    }

    @Test fun neverListsLinksEvenWhenRootWasPreviouslyADirectory() {
        val removed = mutableListOf<String>()
        fun delete(path: String) = deleteRemoteTree(
            path, true, isDirectory = { it == "/dir" },
            children = { assertEquals("/dir", it); listOf(".", "..", "link") },
            removeFile = { removed.add("unlink $it") }, removeDirectory = { removed.add("rmdir $it") },
            checkActive = {},
        )
        delete("/dir")
        delete("/link")
        assertEquals(listOf("unlink /dir/link", "rmdir /dir", "unlink /link"), removed)
    }

    @Test fun stopsBeforeDeletingIfListingChangesOrEscapes() {
        val removed = mutableListOf<String>()
        fun delete(child: String, allowDirectory: Boolean = true) {
            var checks = 0
            deleteRemoteTree("/dir", allowDirectory, { ++checks == 1 }, { listOf(child) },
                { removed.add(it) }, { removed.add(it) }, {})
        }
        assertThrows(IllegalArgumentException::class.java) { delete("../other") }
        assertThrows(IllegalStateException::class.java) { delete("name") }
        assertThrows(IllegalStateException::class.java) { delete("name", false) }
        assertTrue(removed.isEmpty())
    }
}
