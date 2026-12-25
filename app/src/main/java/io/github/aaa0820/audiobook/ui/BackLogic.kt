package io.github.aaa0820.audiobook.ui

/**
 * 返回逻辑（用户 2026-12-24 真机反馈后全查定版，系统返回键与界面
 * 返回按钮共用同一套，见 AppViewModel.goBack）：
 *  - 弹层/对话框打开时先关弹层（ModalBottomSheet/AlertDialog 自带
 *    返回处理，不进这里）
 *  - 播放器 -> 来处（详情进的回详情，迷你播放器进的回当时页面）
 *  - 详情 -> 来处列表（首页/书架/搜索/历史/成就，滚动位置保留）
 *  - 搜索 -> 首页
 *  - 插件/设置/等级 -> 来处底栏页（首页进的回首页，「我的」进的回「我的」）；成就 -> 等级
 *  - 编辑资料 -> 我的；书架/我的 -> 首页
 *  - 首页 -> null（双击退出，AppRoot 提示「再按一次退出」）
 */
object BackLogic {
    fun target(
        screen: Screen,
        tab: Screen,
        detailOrigin: Screen?,
        playerOrigin: Screen?,
    ): Screen? = when (screen) {
        Screen.Player -> playerOrigin?.takeIf { it != Screen.Player } ?: tab
        Screen.Detail -> detailOrigin?.takeIf { it != Screen.Detail } ?: tab
        Screen.Search, Screen.CategoryList -> Screen.Home
        Screen.SourceLogin -> Screen.Sources
        Screen.Achievement -> Screen.Level
        Screen.Sources, Screen.PlaybackSettings, Screen.Level ->
            tab.takeIf { it == Screen.Home || it == Screen.Shelf || it == Screen.Profile }
                ?: Screen.Home
        Screen.ProfileEdit -> Screen.Profile
        Screen.Shelf, Screen.Profile -> Screen.Home
        Screen.Home -> null
    }
}
