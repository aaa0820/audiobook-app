package io.github.aaa0820.audiobook.ui

/**
 * 返回兜底表（系统返回键与界面返回按钮共用，见 AppViewModel.goBack）：
 * 现行实现先弹真实来处栈（backStack，页面切换时压栈），栈里有来处就
 * 回来处、滚动位置保留；本表只在栈空时兜底，下面的「->」都是兜底口径：
 *  - 弹层/对话框打开时先关弹层（ModalBottomSheet/AlertDialog 自带
 *    返回处理，不进这里）
 *  - 播放器 -> 来处（playerOrigin，详情进的回详情、迷你条进的回当时页），
 *    无来处回当前底栏页
 *  - 详情 -> 来处列表（detailOrigin：首页/书架/搜索等），来处是详情/播放页
 *    时不回（防详情↔播放互指死循环），无来处回当前底栏页
 *  - 搜索 -> 兜底回首页（从订阅/书架/我的点底栏搜索钮进的，栈里有来处，
 *    先弹栈回该底栏页；只有栈空才走这里回首页）
 *  - 插件 -> 来处底栏页（tab：首页进的回首页，「我的」进的回「我的」）；
 *    源登录 -> 插件；诊断日志 -> 我的
 *  - 喜马登录/收藏 -> 订阅（tab 在订阅时）或我的；作者页 -> 详情
 *  - 订阅/书架/我的 -> 首页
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
        Screen.Sources ->
            tab.takeIf {
                it == Screen.Home || it == Screen.Subscribe ||
                    it == Screen.Shelf || it == Screen.Profile
            } ?: Screen.Home
        Screen.DiagLog -> Screen.Profile
        Screen.XimalayaLogin, Screen.XimalayaList ->
            if (tab == Screen.Subscribe) Screen.Subscribe else Screen.Profile
        Screen.XimalayaAuthor -> Screen.Detail
        Screen.Subscribe, Screen.Shelf, Screen.Profile -> Screen.Home
        Screen.Home -> null
    }
}
