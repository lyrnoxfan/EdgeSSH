package com.lyrnox.edgessh.data

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StoreTest {
    @Test fun preservesLegacyMultilineSnippets() {
        val raw = """[{"id":"a","title":"示例","command":"  first\n  second\n"}]"""
        assertEquals(listOf(Snippet("a", "示例", "  first\n  second\n")), decodeSnippets(raw))
    }

    @Test fun corruptedRecordsDoNotSilentlyEraseData() {
        assertThrows(JSONException::class.java) { decodeSnippets("[{\"id\":\"a\"}]") }
        assertThrows(JSONException::class.java) { decodeSnippets("not JSON") }
    }

    @Test fun editingDoesNotReorderOrDuplicateItems() {
        val a = Snippet("a", "A", "1")
        val b = Snippet("b", "B", "2")
        val edited = a.copy(command = "3")
        val items = listOf(a).upsert(b, Snippet::id)
        assertEquals(listOf(edited, b), items.upsert(edited, Snippet::id))
        assertEquals(listOf(a, b), items)
    }
}
