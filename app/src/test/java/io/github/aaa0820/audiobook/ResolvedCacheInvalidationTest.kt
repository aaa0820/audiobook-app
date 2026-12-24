package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.player.resolvedKeysForSource
import org.junit.Assert.assertEquals
import org.junit.Test

/** 源更新后按 sourceKey 失效地址缓存：只清该源，不误伤其他源 */
class ResolvedCacheInvalidationTest {

    @Test
    fun onlyMatchingSource() {
        val keys = listOf(
            "youting|bookA:0",
            "youting|bookA:1",
            "youting2|bookB:0",
            "bokan|bookC:3",
        )
        assertEquals(
            listOf("youting|bookA:0", "youting|bookA:1"),
            resolvedKeysForSource(keys, "youting"),
        )
        assertEquals(emptyList<String>(), resolvedKeysForSource(keys, "missing"))
    }
}
