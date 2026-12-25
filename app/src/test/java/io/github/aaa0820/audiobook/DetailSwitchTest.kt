package io.github.aaa0820.audiobook

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 详情页手动换源入口已于 2026-12-25 按用户指令删除，
 * 原手动换源断言作废；自动换源保留的断言见 DetailManualSwitchRemovedTest。
 * 本文件保留占位覆盖远程旧版（快照推送不能删文件）。
 */
class DetailSwitchTest {
    @Test fun manualSwitchEntryRemoved() {
        val detail = File(
            "src/main/java/io/github/aaa0820/audiobook/ui/SearchDetail.kt",
        ).readText()
        assertTrue(!detail.contains("contentDescription = \"换源\""))
    }
}
