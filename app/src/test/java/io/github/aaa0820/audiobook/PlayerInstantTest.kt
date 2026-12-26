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
        assertTrue(vm.contains("prefetchManager.cachedAudio(book.id, idx, settings.audioQuality)"))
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
        // 简洁页照原图对齐：边距28、封面304dp圆角8、粗轨6dp大白拖动点、字幕两行、背景大面积模糊渐变
        assertTrue(player.contains("SimplePlayerContent("))
        assertTrue(player.contains("padding(horizontal = 28.dp)"))
        // 2026-12-26 真机封面顶约254dp远低原图185dp：弹性权重随屏高漂移，
        // 改封面顶距锚定屏高23.1%（185/800），多余高度放封面下方吸收
        assertTrue(player.contains("screenHeight * 0.231f - 104.dp"))
        assertTrue(player.contains("Spacer(Modifier.weight(1f))"))
        assertTrue(player.contains("padding(top = 30.dp, bottom = 16.dp)"))
        assertTrue(player.contains("RoundedCornerShape(8.dp)"))
        assertTrue(player.contains("fontSize = 21.sp, fontWeight = FontWeight.Normal"))
        assertTrue(player.contains("Color.White.copy(alpha = 0.48f)"))
        assertTrue(player.contains("Brush.linearGradient("))
        assertTrue(player.contains("alpha = 0.18f"))
        assertTrue(player.contains("SimpleGradientBackground(coverColors"))
        assertTrue(player.contains("dt / 14000f"))
        assertTrue(player.contains(".aspectRatio(1f)"))
        assertTrue(player.contains("trackHeight = 6.dp"))
        assertTrue(player.contains("vm.nextSubtitle"))
        assertTrue(player.contains(".blur(48.dp)"))
        // 简洁页底部五图标定时/倍速/目录/跳过头尾/…（2026-12-26 用户把定时移出来），
        // 无弹幕/评论/订阅假入口；经典页入口不动
        assertTrue(player.contains("onPanel(Panel.Sleep)"))
        assertTrue(player.contains("onPanel(Panel.Speed)"))
        assertTrue(player.contains("onPanel(Panel.Chapters)"))
        assertTrue(player.contains("onPanel(Panel.Skip)"))
        assertTrue(player.contains("onPanel(Panel.More)"))
        assertTrue(!player.contains("onPanel(Panel.AudioFx)"))
        // 音效/音质/加入书架仍收进更多弹层，点进各自原弹层，功能不丢；
        // 定时已移出底部，更多弹层不再重复定时入口
        assertTrue(player.contains("Panel.More ->"))
        assertTrue(player.contains(".clickable { panel = Panel.AudioFx }"))
        assertTrue(player.contains(".clickable { panel = Panel.Quality }"))
        assertTrue(!player.contains(".clickable { panel = Panel.Sleep }"))
        assertTrue(player.contains("AudioFxPresets.byId(vm.settings.audioFxPreset).name +"))
        assertTrue(player.contains("vm.toggleShelf(book)"))
        // panel = Panel.Skip 只剩经典页一处，更多弹层不再重复跳过头尾入口
        assertEquals(1, player.split("panel = Panel.Skip").size - 1)
        assertTrue(!player.contains("发弹幕"))
        assertTrue(!player.contains("+订阅"))
        // 2026-12-26「把下面做小点」：下半缩小一档
        assertTrue(player.contains("fontSize = 15.sp, lineHeight = 21.sp"))
        assertTrue(player.contains("next, color = muted, fontSize = 13.sp"))
        // 2026-12-26 进度条参考图：6dp粗圆角轨+16dp大白圆拖动点，拖动放大到20dp，经典页默认不变
        assertTrue(player.contains("thumbBaseSize = 16f"))
        assertTrue(player.contains("thumbDragGrow = 4f"))
        assertTrue(player.contains("thumbColor = Color.White"))
        assertTrue(player.contains("showThumb = true"))
        assertTrue(player.contains("thumbDragGrow: Float = 6f"))
        // 控键照放大图量：播放圆角宽三角字形26dp（图标27dp触控60dp）、上下集圆角竖线+三角字形19.2dp（图标20dp）、
        // 三键中心距原图实测约72dp即间距18dp；底部五图标列宽40dp、页边距28dp、行内无边距，
        // 中心48/114/180/246/312dp（照原图五图标66dp中心距）
        assertTrue(player.contains("SimplePlayIcon"))
        assertTrue(player.contains("SimpleSkipPrevIcon"))
        assertTrue(player.contains("SimpleSkipNextIcon"))
        assertTrue(player.contains("Modifier.size(32.dp)"))
        assertTrue(player.contains("touchSize = 48.dp, iconSize = 23.dp"))
        assertEquals(2, player.split("Spacer(Modifier.width(18.dp))").size - 1)
        // 底部五纯图标无小字：定时/倍速/目录/跳过头尾/…，定时/跳过开启态白+小点，
        // 跳过长按快速开关；音效图标只在更多弹层行里出现
        assertTrue(player.contains("SimpleTimerIcon, label = \"定时\""))
        assertTrue(player.contains("active = vm.player.sleepMinutes > 0 || vm.player.sleepEpisodes > 0,"))
        assertTrue(player.contains("SimpleSpeedIcon"))
        assertTrue(player.contains("SimpleListIcon"))
        assertTrue(player.contains("SimpleSkipIntroIcon"))
        assertTrue(player.contains("SimpleMoreIcon"))
        assertTrue(player.contains("active = skipOn, fg = fg,"))
        // 底部功能行不用金色（2026-12-26 用户「下面的金色去掉」）：
        // 经典选中纯白+加粗+小点，简洁徽标/小点白色，无金色 activeColor
        assertTrue(!player.contains("activeColor = Palette.HomeGoldLight"))
        assertTrue(player.contains("if (active) Color.White else Color.White.copy(alpha = 0.65f)"))
        assertTrue(player.contains("badge, color = fg, fontSize = 10.sp"))
        assertTrue(!player.contains("Modifier.fillMaxWidth().padding(horizontal = 33.dp)"))
        assertTrue(player.contains("Modifier.width(40.dp)"))
        assertTrue(player.contains("strokeLineWidth = 1.8f"))
        assertTrue(player.contains("Modifier.size(4.dp).clip(CircleShape).background(fg)"))
        // 克制动态取色（2026-12-26 用户点醒听书几百章不变、要耐看）：
        // 背景深neutral低饱和晕染，强调色只用进度，控键图标字幕白色
        assertTrue(player.contains("val animatedBg = dynamicBackgroundColor(baseColor)"))
        assertTrue(player.contains("val fg = Color.White"))
        assertTrue(player.contains("val accent = dynamicAccentColor(baseColor, animatedBg)"))
        assertTrue(player.contains("activeColor = accent"))
        assertTrue(player.contains("line, color = fg,"))
        assertTrue(player.contains("val tint = if (active) fg"))
        assertTrue(player.contains("spotColor = accent.copy(alpha = 0.18f)"))
        assertTrue(!player.contains("lighten(baseColor, 0.84f)"))
        // 切集动画照录屏量（2026-12-26 逐帧：切歌约400-500ms）：
        // 封面交叉淡化400ms、背景模糊+取色450ms、书名/章节/字幕淡入上移350ms、控键圆形涟漪
        assertTrue(player.contains("label = \"simpleCover\""))
        assertTrue(player.contains("animationSpec = tween(durationMillis = 400)"))
        assertTrue(player.contains("label = \"simpleBgCover\""))
        // 背景色450ms在取色层动画（baseColor），派生色同步过渡不双重动画
        assertEquals(1, player.split("tween(durationMillis = 450)").size - 1)
        assertTrue(src("ui/CoverColor.kt").contains("tween(durationMillis = 450)"))
        assertTrue(player.contains("SimpleAnimatedText(cleanBookTitle(book.title)"))
        assertTrue(player.contains("label = \"simpleChapterTitle\""))
        assertTrue(player.contains("label = \"simpleSubtitle\""))
        assertTrue(player.contains("slideInVertically(tween(durationMillis = 350))"))
        assertTrue(player.contains("bounded = false, radius = 24.dp"))
    }

    /** 目录弹层定位不到播放集（2026-12-25 真机播第12集弹层从第1集开始） */
    @Test fun playerImmersiveFullscreenBothStyles() {
        // 播放页沉浸全屏（2026-12-26）：两样式都隐藏系统栏、手势临时滑出、退出恢复；
        // 背景铺满含挖孔，内容只避挖孔不吃系统栏 inset（显隐不跳动）
        val root = src("ui/AppRoot.kt")
        val player = src("ui/PlayerScreen.kt")
        assertTrue(root.contains("val playerImmersive = vm.screen == Screen.Player"))
        assertTrue(root.contains("DisposableEffect(playerImmersive)"))
        assertTrue(root.contains("BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE"))
        assertTrue(root.contains("controller.hide(WindowInsetsCompat.Type.systemBars())"))
        assertTrue(root.contains("controller.show(WindowInsetsCompat.Type.systemBars())"))
        assertTrue(root.contains("LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES"))
        assertTrue(root.contains("LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT"))
        assertTrue(player.contains("windowInsetsPadding(WindowInsets.displayCutout)"))
        assertTrue(!player.contains("statusBarsPadding"))
        assertTrue(player.contains("setPlayerImmersive(it, hide = true)"))
        assertTrue(player.contains("Modifier.navigationBarsPadding().padding("))
    }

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
        assertTrue(prefetch.contains("peekResolved(bookId, index, ADDRESS_TTL_MS, quality)"))
        assertTrue(prefetch.contains("cachedAudio(bookId, index, quality) != null"))
        // 详情打开预取址（付费源省积分不预取）
        assertTrue(vm.contains("preResolveDetailChapter"))
        assertTrue(vm.contains("付费插件不预取"))
    }
}
