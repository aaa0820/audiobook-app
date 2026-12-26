package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.ui.chapterSheetInitialPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 点迷你进播放器先出字后出图、点播放等一下才响应（2026-12-25 录屏）防回归 */
class PlayerInstantTest {
    private fun src(path: String) = File("src/main/java/io/github/aaa0820/audiobook/$path").readText()

    @Test fun coverFirstFrameUsesCachedBaseLayer() {
        val player = src("ui/PlayerScreen.kt")
        assertTrue(player.contains("底层原图"))
        assertTrue(player.contains("crossfade(200)"))
        assertTrue(src("ui/AppRoot.kt").contains("预加载播放器大图"))
    }

    @Test fun playTapRespondsImmediatelyWithBuffering() {
        val vm = src("ui/AppViewModel.kt")
        assertTrue(vm.contains("playerBuffering"))
        assertTrue(vm.contains("STATE_BUFFERING"))
        assertTrue(vm.contains("点播立即响应"))
        assertTrue(!vm.contains("if (playerLoading) return"))
    }

    /** 缓冲过的集再点还转圈（2026-12-25）：免取址/不重装/转圈延迟三处防回归 */
    @Test fun cachedChapterPlaysWithoutResolveOrSpinnerFlash() {
        val vm = src("ui/AppViewModel.kt")
        val prefetch = src("player/Prefetch.kt")
        // 已完整缓冲免 resolveAudio（地址过期/重启也不等源）
        assertTrue(prefetch.contains("fun cachedAudio"))
        assertTrue(prefetch.contains("isFullyCached"))
        assertTrue(prefetch.contains("STATE_COMPLETED"))
        assertTrue(vm.contains("prefetchManager.cachedAudio(book.id, idx)"))
        // 同一集已装载直接 seek+resume，不重走 prepare
        assertTrue(vm.contains("mediaKeyLoaded == sameKey"))
        // 转圈延迟显示，界面不再被 playerLoading 立即点亮
        assertTrue(vm.contains("BUFFERING_SPINNER_DELAY_MS = 450L"))
        assertTrue(vm.contains("scheduleBufferingSpinner()"))
        assertTrue(!src("ui/PlayerScreen.kt").contains("playerLoading || vm.playerBuffering"))
        assertTrue(!src("ui/AppRoot.kt").contains("playerLoading || vm.playerBuffering"))
        // 起播门槛 0.35 秒（用户 2026-12-25 反馈播放慢再降）
        assertTrue(src("player/PlaybackService.kt").contains("setBufferDurationsMs(15_000, 50_000, 350, 800)"))
    }

    /** 播放器改回原样（2026-12-25 用户）：上半封面约屏高 50% + 下半取色深底，
     * 撤掉全屏封面+底部渐变；标题净化保留 */
    @Test fun playerLayoutRevertedToOriginal() {
        val player = src("ui/PlayerScreen.kt")
        assertTrue(player.contains("fillMaxHeight(0.50f)"))
        assertTrue(player.contains("Spacer(Modifier.weight(1f))"))
        assertTrue(!player.contains("bottomColor"))
        assertTrue(!player.contains("全屏封面"))
        // 标题净化不撤：第一行纯书名、第二行剥书名前缀的章节名
        assertTrue(player.contains("cleanBookTitle(book.title)"))
        assertTrue(player.contains("stripChapterBookPrefix("))
        // 书名+章节名两行居中（2026-12-25 用户「把字体放到中间」），只此两处
        assertEquals(2, player.split("textAlign = TextAlign.Center").size - 1)
        // 往下 14dp、字大、强调金色（同日「往下点，字大点，强调色」）：
        // 书名 28sp 浅金、章节 17sp 同色系稍浅
        assertTrue(player.contains("Spacer(Modifier.height(14.dp))"))
        assertTrue(player.contains("color = Palette.HomeGoldLight, fontSize = 28.sp"))
        assertTrue(player.contains("Palette.HomeGoldLight.copy(alpha = 0.78f), fontSize = 17.sp"))
    }

    /** 第二套简洁播放页（2026-12-26 参考图）：经典默认保留，设置切换，功能全真 */
    @Test fun simplePlayerStyleSwitchableAndWired() {
        val player = src("ui/PlayerScreen.kt")
        val settings = src("data/SettingsStore.kt")
        val profile = src("ui/ProfileScreen.kt")
        val backup = src("data/Backup.kt")
        // 默认经典，简洁为第二套；选择持久化+进备份
        assertTrue(settings.contains("enum class PlayerStyle { Classic, Simple }"))
        assertTrue(settings.contains("val playerStyle: PlayerStyle = PlayerStyle.Classic"))
        assertTrue(settings.contains("stringPreferencesKey(\"player_style\")"))
        assertTrue(backup.contains("put(\"playerStyle\", s.playerStyle.name)"))
        // 设置-外观有切换入口
        assertTrue(profile.contains("SegmentedRow(\"播放页样式\")"))
        assertTrue(profile.contains("PlayerStyle.Simple -> \"简洁\""))
        // 简洁页照原图对齐：边距28、封面304dp圆角8、细轨2dp、字幕两行、背景大面积模糊渐变
        assertTrue(player.contains("SimplePlayerContent("))
        assertTrue(player.contains("padding(horizontal = 28.dp)"))
        // 2026-12-26 照原图对齐：整体下移（顶距30、弹性1.35/0.65），底部只留4dp+手势区
        assertTrue(player.contains("Spacer(Modifier.weight(1.35f))"))
        assertTrue(player.contains("Spacer(Modifier.weight(0.65f))"))
        assertTrue(player.contains("padding(top = 30.dp, bottom = 4.dp)"))
        assertTrue(player.contains("RoundedCornerShape(8.dp)"))
        assertTrue(player.contains("fontSize = 21.sp, fontWeight = FontWeight.Normal"))
        assertTrue(player.contains("Color.White.copy(alpha = 0.48f)"))
        assertTrue(player.contains("Brush.linearGradient("))
        assertTrue(player.contains("alpha = if (dark) 0.92f else 0.5f"))
        assertTrue(player.contains(".aspectRatio(1f)"))
        assertTrue(player.contains("trackHeight = 2.dp"))
        assertTrue(player.contains("vm.nextSubtitle"))
        assertTrue(player.contains(".blur(48.dp)"))
        // 底部五功能全真入口共用弹层，无弹幕/评论/订阅假入口
        assertTrue(player.contains("onPanel(Panel.Sleep)"))
        assertTrue(player.contains("onPanel(Panel.Speed)"))
        assertTrue(player.contains("onPanel(Panel.Chapters)"))
        assertTrue(player.contains("onPanel(Panel.Skip)"))
        assertTrue(!player.contains("发弹幕"))
        assertTrue(!player.contains("+订阅"))
        // 2026-12-26「把下面做小点」：下半缩小一档
        assertTrue(player.contains("fontSize = 15.sp, lineHeight = 21.sp"))
        assertTrue(player.contains("next, color = muted, fontSize = 13.sp"))
        // 2026-12-26 照原图放大图：进度细线2dp无拖动点（拖动保留）
        assertTrue(player.contains("thumbBaseSize = 0f"))
        assertTrue(player.contains("showThumb = false"))
        // 控键照放大图量：播放圆角宽三角字形26dp（图标27dp触控60dp）、上下集圆角竖线+三角字形19.2dp（图标20dp）、
        // 三键中心距约74dp即间距20dp（原40dp中心距94dp太宽）
        assertTrue(player.contains("SimplePlayIcon"))
        assertTrue(player.contains("SimpleSkipPrevIcon"))
        assertTrue(player.contains("SimpleSkipNextIcon"))
        assertTrue(player.contains("Modifier.size(27.dp)"))
        assertTrue(player.contains("touchSize = 48.dp, iconSize = 20.dp"))
        assertEquals(2, player.split("Spacer(Modifier.width(20.dp))").size - 1)
        // 底部五图标细线圆角自绘（同原图风格），小字保留
        assertTrue(player.contains("SimpleTimerIcon"))
        assertTrue(player.contains("SimpleSpeedIcon"))
        assertTrue(player.contains("SimpleListIcon"))
        assertTrue(player.contains("SimpleBookmarkIcon"))
        assertTrue(player.contains("SimpleSkipIntroIcon"))
        assertTrue(player.contains("strokeLineWidth = 1.8f"))
        assertTrue(player.contains("label, color = tint, fontSize = 10.sp"))
        // 浅色主题成立：浅底深字分支
        assertTrue(player.contains("lighten(baseColor, 0.84f)"))
        assertTrue(player.contains("if (dark) Color.White else Palette.Text"))
    }

    /** 目录弹层定位不到播放集（2026-12-25 真机播第12集弹层从第1集开始） */
    @Test fun chapterSheetOpensCenteredOnCurrentChapter() {
        // 第12集（下标11）：首个可见第9集（下标8）滚过38dp，当前集居中
        assertEquals(8 to 38, chapterSheetInitialPosition(11))
        assertEquals(0 to 0, chapterSheetInitialPosition(0))
        assertEquals(0 to 0, chapterSheetInitialPosition(2))
        assertEquals(0 to 0, chapterSheetInitialPosition(-1))
        val player = src("ui/PlayerScreen.kt")
        assertTrue(player.contains("rememberLazyListState("))
        assertTrue(player.contains("initialFirstVisibleItemIndex = initialIndex"))
        assertTrue(player.contains("indexOfFirst"))
        // 当前集高亮底色，不只靠字色
        assertTrue(player.contains("sheetAccent.copy(alpha = 0.20f)"))
    }
}

/** 播放慢优化（2026-12-25）：后台任务不堵单线程 JS 取址队列 */
class PlaybackSpeedTest {
    private fun src(path: String) = File("src/main/java/io/github/aaa0820/audiobook/$path").readText()

    @Test fun backgroundJobsYieldToPlayResolve() {
        val vm = src("ui/AppViewModel.kt")
        val prefetch = src("player/Prefetch.kt")
        // 点集先取消排队中的预取/字幕/跳片头分析
        assertTrue(vm.contains("prefetchManager.cancelSchedule()"))
        assertTrue(vm.contains("subtitleJob?.cancel()"))
        assertTrue(vm.contains("skipJob?.cancel()"))
        // 字幕/分析/预取都延迟启动，先让起播走
        assertTrue(vm.contains("SUBTITLE_DELAY_MS = 4_000L"))
        assertTrue(vm.contains("SKIP_ANALYSIS_DELAY_MS = 6_000L"))
        assertTrue(prefetch.contains("PREFETCH_START_DELAY_MS = 3_000L"))
        // 预下载只并行 1 集，不抢当前集带宽
        assertTrue(prefetch.contains("maxParallelDownloads = 1"))
        // 播放与预下载共用 OkHttp 连接池，不重复 TLS 握手
        assertTrue(prefetch.contains("sharedUpstreamClient"))
    }

    @Test fun resolvedAddressReusedForAllSources() {
        val vm = src("ui/AppViewModel.kt")
        val prefetch = src("player/Prefetch.kt")
        // 免费源地址也复用（10 分钟），不再每回重新走源取址
        assertTrue(vm.contains("已解析地址复用"))
        // 预取跳过已缓冲/地址未过期的集
        assertTrue(prefetch.contains("peekResolved(bookId, index, ADDRESS_TTL_MS)"))
        assertTrue(prefetch.contains("cachedAudio(bookId, index) != null"))
        // 详情打开预取址（付费源省积分不预取）
        assertTrue(vm.contains("preResolveDetailChapter"))
        assertTrue(vm.contains("付费插件不预取"))
    }
}
