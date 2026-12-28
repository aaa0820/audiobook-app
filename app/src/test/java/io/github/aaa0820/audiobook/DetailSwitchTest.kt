package io.github.aaa0820.audiobook

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 详情换源入口位置（2026-12-28 用户）：源名标签上点换源，
 * 右上胶囊去掉不重复；弹层/保进度断言见 DetailManualSwitchRemovedTest。
 */
class DetailSwitchTest {
    @Test fun switchEntryOnSourceTagOnly() {
        val detail = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/SearchDetail.kt",
        ).readText()
        assertTrue(detail.contains("SourceSwitchChip(book.sourceName)"))
        // 全页只有一个换源入口图标（源名标签内），右上胶囊已删
        assertTrue(detail.split("contentDescription = \"换源\"").size == 2)
    }
}
