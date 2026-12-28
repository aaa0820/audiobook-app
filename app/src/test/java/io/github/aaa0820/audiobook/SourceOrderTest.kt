package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.data.SourceOrder
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * 插件拖动排序（2026-12-24 用户反馈书源不能移动排序）：
 * 移动数学、目标序应用（含拖动期间新装/已删兜底）、
 * DB v5->v6 sortOrder 迁移与落盘入口源码扫描防回归。
 */
class SourceOrderTest {

    @Test
    fun movedSwapsAcrossNeighbours() {
        val keys = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "a", "c", "d"), SourceOrder.moved(keys, 0, 1))
        assertEquals(listOf("a", "c", "d", "b"), SourceOrder.moved(keys, 1, 3))
        assertEquals(listOf("d", "a", "b", "c"), SourceOrder.moved(keys, 3, 0))
        assertEquals(keys, SourceOrder.moved(keys, 2, 2))
        assertEquals(keys, SourceOrder.moved(keys, -1, 2))
        assertEquals(keys, SourceOrder.moved(keys, 0, 9))
    }

    @Test
    fun applyOrderKeepsNewAndDropsDeleted() {
        // 拖动期间新装 e（不在目标序里）缀在后面不丢；已删 x 忽略
        assertEquals(
            listOf("c", "a", "b", "e"),
            SourceOrder.applyOrder(
                currentKeys = listOf("a", "b", "c", "e"),
                orderedKeys = listOf("c", "x", "a", "b"),
            ),
        )
        assertEquals(
            listOf("a", "b"),
            SourceOrder.applyOrder(listOf("a", "b"), listOf("a", "a", "b")),
        )
    }

    @Test
    fun sortOrderPersistedAndMigrationRegistered() {
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val db = File(root, "data/AppDatabase.kt").readText()
        assert(db.contains("version = 7")) { "DB 应升 v7" }
        assert(db.contains("MIGRATION_5_6")) { "缺 5->6 迁移" }
        assert(db.contains("addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)")) {
            "迁移未注册，升级会走破坏重建丢书架"
        }
        assert(db.contains("ORDER BY sortOrder ASC, installedAt ASC")) {
            "源列表应按 sortOrder 读，聚合搜索才跟随"
        }
        val vm = File(root, "ui/AppViewModel.kt").readText()
        assert(vm.contains("fun reorderSources")) { "缺排序落盘入口" }
        assert(vm.contains("setSortOrder")) { "排序未写 Room" }
        val plugin = File(root, "ui/PluginScreen.kt").readText()
        assert(plugin.contains("detectDragGesturesAfterLongPress")) {
            "插件行应支持长按拖动"
        }
        assert(plugin.contains("reorderSources")) { "拖完应落盘" }
        assert(!plugin.contains("放到前面")) { "放到前面按钮已删" }
    }

    @Test
    fun dragOffsetReadInDrawPhaseOnly() {
        // 拖动不顺滑防回归：偏移只在 graphicsLayer 绘制阶段读，
        // 手指移动不重组整表；被拖行无位置动画、边缘滚动帧同步
        val root = File("src/main/java/io/github/aaa0820/audiobook")
        val plugin = File(root, "ui/PluginScreen.kt").readText()
        assert(plugin.contains("dragOffsetState?.floatValue")) {
            "拖动偏移应在 graphicsLayer 里读 State"
        }
        assert(!plugin.contains("dragOffsetY = if (draggingKey")) {
            "偏移不能以 Float 传参（每帧全表重组）"
        }
        assert(
            plugin.contains("placementSpec = if (draggingKey == null ||") &&
                plugin.contains("draggingKey == source.key"),
        ) {
            "被拖行应关位置动画跟手，平时整表也不做位置动画"
        }
        assert(plugin.contains("withFrameNanos")) { "边缘滚动应帧同步" }
        assert(!plugin.contains("delay(16)")) { "边缘滚动不能定速步进" }
    }
}
