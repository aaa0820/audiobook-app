package io.github.aaa0820.audiobook.source

/**
 * 启动源恢复的防崩顺序（v1.0.78 闪退教训：找回用户变量在源列表赋值之前
 * 且无兜底，一个插件的异常就杀进程、源列表永远为空）：
 * 1) 逐源恢复，单源失败只退占位源，不拖死全部；
 * 2) 先把恢复结果赋给界面源列表，再跑找回迁移；
 * 3) 找回迁移整体兜底，失败只丢这一次迁移，绝不拖死源列表/进程。
 * 纯逻辑抽出供升级路径单测（已装带变量插件且 key 未填时启动不崩）。
 */
internal fun <E, T> restoreEachSafely(
    entities: List<E>,
    restore: (E) -> T,
    placeholder: (E) -> T,
): List<T> = entities.map { entity ->
    runCatching { restore(entity) }.getOrElse { placeholder(entity) }
}

internal fun <T> assignSourcesThenRecover(
    restored: List<T>,
    assign: (List<T>) -> Unit,
    recover: (List<T>) -> Unit,
) {
    assign(restored)
    runCatching { recover(restored) }
}
