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
 *  - 编辑资料 -> 我的；订阅/书架/我的 -> 首页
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
        // 详情来处是播放页时兜底绝不回播放页：栈退空后详情↔播放来处互指会无限互跳
        // （2026-12-28 录屏：详情目录与播放页反复来回、退不出去）；正常栈路径仍可回播放页
        Screen.Detail -> detailOrigin?.takeIf { it != Screen.Detail && it != Screen.Player } ?: tab
        Screen.Search -> Screen.Home
        Screen.SourceLogin -> Screen.Sources
        Screen.Achievement -> Screen.Level
        Screen.Sources, Screen.PlaybackSettings, Screen.Level ->
            tab.takeIf {
                it == Screen.Home || it == Screen.Subscribe ||
                    it == Screen.Shelf || it == Screen.Profile
            } ?: Screen.Home
        Screen.ProfileEdit -> Screen.Profile
        Screen.DiagLog -> Screen.Profile
        Screen.XimalayaLogin, Screen.XimalayaList ->
            if (tab == Screen.Subscribe) Screen.Subscribe else Screen.Profile
        Screen.XimalayaAuthor -> Screen.Detail
        Screen.Subscribe, Screen.Shelf, Screen.Profile -> Screen.Home
        Screen.Home -> null
    }
}
