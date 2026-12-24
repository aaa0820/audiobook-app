package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.ui.upgradeCoverUrl
import org.junit.Assert.assertEquals
import org.junit.Test

/** 封面升大图不限图床，避免与列表小图同 URL 命中小图缓存触发内缩卡 */
class CoverUrlTest {

    @Test
    fun xmcdnColumnsRowsUpgraded() {
        assertEquals(
            "https://imagev2.xmcdn.com/a.jpg!op_type=3&columns=1080&rows=1080",
            upgradeCoverUrl("https://imagev2.xmcdn.com/a.jpg!op_type=3&columns=290&rows=290"),
        )
    }

    @Test
    fun genericSizeTokenUpgraded() {
        assertEquals(
            "https://cdn.example.com/cover_1080x1080.jpg",
            upgradeCoverUrl("https://cdn.example.com/cover_290x290.jpg"),
        )
        assertEquals(
            "https://cdn.example.com/c.jpg?w=1080&h=1080",
            upgradeCoverUrl("https://cdn.example.com/c.jpg?w=200&h=200"),
        )
    }

    @Test
    fun noSizeTokenUnchanged() {
        assertEquals(
            "https://cdn.example.com/cover.jpg",
            upgradeCoverUrl("https://cdn.example.com/cover.jpg"),
        )
    }
}
