package io.github.aaa0820.audiobook.data

/**
 * 插件顺序（插件管理页长按拖动排序，2026-12-24 用户反馈书源不能移动）：
 * 顺序落 Room sources.sortOrder，sources 列表即唯一顺序来源，
 * 聚合搜索左栏/结果组、自动换源候选、当前源回退都按此序跟随。
 */
object SourceOrder {

    /** 把 from 处元素移到 to 处（拖动跨过相邻行时逐格调用），越界原样返回 */
    fun <T> moved(list: List<T>, from: Int, to: Int): List<T> {
        if (from !in list.indices || to !in list.indices || from == to) return list
        val out = list.toMutableList()
        out.add(to, out.removeAt(from))
        return out
    }

    /**
     * 按目标 key 顺序重排现有 key：目标里没有的（拖动期间新装的）按原相对序缀在后面，
     * 目标里多出的（已删的）忽略。落盘时按结果下标写 sortOrder。
     */
    fun applyOrder(currentKeys: List<String>, orderedKeys: List<String>): List<String> {
        val current = currentKeys.toSet()
        val head = orderedKeys.filter { it in current }.distinct()
        val tail = currentKeys.filter { it !in head.toSet() }
        return head + tail
    }
}
