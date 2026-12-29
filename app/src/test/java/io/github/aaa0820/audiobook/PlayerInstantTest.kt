package io.github.aaa0820.audiobook

import io.github.aaa0820.audiobook.player.partialCacheCoversStart
import io.github.aaa0820.audiobook.ui.chapterSheetHeightDp
import io.github.aaa0820.audiobook.ui.chapterSheetInitialPosition
import io.github.aaa0820.audiobook.ui.playerHeightTier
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

    /** 部分缓冲+地址落盘（2026-12-27「缓冲过了每次点进去还要缓冲」） */
    @Test fun partialCacheAndDiskResolvedSkipResolve() {
        val vm = src("ui/AppViewModel.kt")
        val prefetch = src("player/Prefetch.kt")
        // 地址落盘：重启不丢，旧地址+缓存区间直接起播
        assertTrue(prefetch.contains("resolved-audio.json"))
        assertTrue(prefetch.contains("ensureResolvedLoaded"))
        assertTrue(prefetch.contains("fun partiallyCachedAudio"))
        assertTrue(vm.contains("prefetchManager.partiallyCachedAudio("))
        // 旧地址过期出错：只失效地址保留音频缓存重试一次
        assertTrue(prefetch.contains("keepAudioCache"))
        assertTrue(vm.contains("errorRetryKey"))
        // 纯函数：10MB/600秒，落点 300 秒≈5MB 处
        val spans = listOf(0L to 6_000_000L)
        assertTrue(partialCacheCoversStart(10_000_000L, 600, 300, spans))
        // 落点在缓存外不免取址
        assertTrue(!partialCacheCoversStart(10_000_000L, 600, 500, spans))
        // 落点后余量不足 64KB 不免取址（播几秒就断不如先取址）：
        // 359.7 秒≈5.995MB，距区间尾 6MB 只剩约 5KB
        assertTrue(!partialCacheCoversStart(10_000_000L, 600, 359, listOf(0L to 5_995_000L)))
        // 低码率源攒满缓冲约 200KB 余量：64KB 门槛下免取址秒播
        assertTrue(partialCacheCoversStart(10_000_000L, 600, 348, spans))
        // 时长未知只认 0 秒落点
        assertTrue(partialCacheCoversStart(-1L, 0, 0, spans))
        assertTrue(!partialCacheCoversStart(-1L, 0, 60, spans))
        // 无缓存区间不免取址
        assertTrue(!partialCacheCoversStart(10_000_000L, 600, 0, emptyList()))
    }

    /** 播放器改回原样（2026-12-25 用户）：上半封面约屏高 50% + 下半取色深底，
     * 撤掉全屏封面+底部渐变；标题净化保留 */
    @Test fun playerLayoutRevertedToOriginal() {
        val player = src("ui/PlayerScreen.kt")
        assertTrue(player.contains("fillMaxHeight(classicCoverFraction)"))
        assertTrue(player.contains("minOf(\n                0.50f,"))
        assertTrue(player.contains("Spacer(Modifier.weight(1f))"))
        assertTrue(!player.contains("bottomColor"))
        assertTrue(!player.contains("全屏封面"))
        // 标题净化不撤：第一行纯书名、第二行剥书名前缀的章节名
        assertTrue(player.contains("cleanBookTitle(book.title)"))
        assertTrue(player.contains("stripChapterBookPrefix("))
        // 书名+章节名两行居中（2026-12-25 用户「把字体放到中间」）
        assertEquals(2, player.split("textAlign = TextAlign.Center").size - 1)
        // 文稿+字幕已去掉（2026-12-26 用户）：无入口/全屏层/字幕行
        assertTrue(!player.contains("showTranscript"))
        assertTrue(!player.contains("currentSubtitle"))
        // 往下 14dp、字大、强调灰色（同日「往下点，字大点，强调色」）：
        // 书名 28sp 浅灰、章节 17sp 同色系稍浅
        assertTrue(player.contains("2 -> 4.dp; 1 -> 8.dp; else -> 14.dp"))
        assertTrue(player.contains("color = playerAccent(), fontSize = classicTitleSp.sp"))
        assertTrue(player.contains("2 -> 20; 1 -> 24; else -> 28"))
        assertTrue(player.contains("fontSize = classicChapterSp.sp"))
        assertTrue(player.contains("2 -> 14; 1 -> 15; else -> 17"))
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
        // 简洁页照原图对齐：边距28、封面304dp圆角8、粗轨6dp大白拖动点、背景大面积模糊渐变
        assertTrue(player.contains("SimplePlayerContent("))
        assertTrue(player.contains("padding(horizontal = 28.dp)"))
        // 2026-12-26 真机封面顶约254dp远低原图185dp：弹性权重随屏高漂移，
        // 改封面顶距锚定屏高23.1%（185/800），多余高度放封面下方吸收
        assertTrue(player.contains("screenHeight * 0.231f - 104.dp"))
        assertTrue(player.contains("Spacer(Modifier.weight(1f))"))
        assertTrue(player.contains("2 -> 12.dp; 1 -> 20.dp; else -> 30.dp"))
        assertTrue(player.contains("2 -> 8.dp; 1 -> 12.dp; else -> 16.dp"))
        assertTrue(player.contains("RoundedCornerShape(8.dp)"))
        assertTrue(player.contains("fontSize = simpleTitleSp.sp"))
        assertTrue(player.contains("2 -> 18; 1 -> 20; else -> 21"))
        assertTrue(player.contains("playerFg(0.65f)"))
        assertTrue(player.contains("Brush.linearGradient("))
        assertTrue(player.contains("alpha = 0.18f"))
        assertTrue(player.contains("SimpleGradientBackground(coverColors"))
        assertTrue(player.contains("dt / 14000f"))
        assertTrue(player.contains(".aspectRatio(1f)"))
        assertTrue(player.contains("trackHeight = 6.dp"))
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
        // 2026-12-26 进度条参考图：6dp粗圆角轨+16dp大白圆拖动点，拖动放大到20dp，经典页默认不变
        assertTrue(player.contains("thumbBaseSize = 16f"))
        assertTrue(player.contains("thumbDragGrow = 4f"))
        assertTrue(player.contains("thumbColor = playerFg()"))
        assertTrue(player.contains("showThumb = true"))
        assertTrue(player.contains("thumbDragGrow: Float = 6f"))
        // 控键照放大图量：播放圆角宽三角字形26dp（图标27dp触控60dp）、上下集圆角竖线+三角字形19.2dp（图标20dp）、
        // 三键中心距原图实测约72dp即间距18dp；底部五图标列宽40dp、页边距28dp、行内无边距，
        // 中心48/114/180/246/312dp（照原图五图标66dp中心距）
        assertTrue(player.contains("SimplePlayIcon"))
        assertTrue(player.contains("SimpleSkipPrevIcon"))
        assertTrue(player.contains("SimpleSkipNextIcon"))
        assertTrue(player.contains("Modifier.size(32.dp)"))
        assertTrue(player.contains("2 -> 40.dp; 1 -> 44.dp; else -> 48.dp"))
        assertTrue(player.contains("2 -> 20.dp; 1 -> 22.dp; else -> 23.dp"))
        assertEquals(2, player.split("Spacer(Modifier.width(18.dp))").size - 1)
        // 底部五纯图标无小字：定时/倍速/目录/跳过头尾/…，定时/跳过开启态只靠图标变白、无小点，
        // 跳过长按快速开关；音效图标只在更多弹层行里出现
        assertTrue(player.contains("SimpleTimerIcon, label = \"定时\""))
        assertTrue(player.contains("active = vm.player.sleepMinutes > 0 || vm.player.sleepEpisodes > 0,"))
        assertTrue(player.contains("SimpleSpeedIcon"))
        assertTrue(player.contains("SimpleListIcon"))
        assertTrue(player.contains("SimpleSkipIntroIcon"))
        assertTrue(player.contains("SimpleMoreIcon"))
        assertTrue(player.contains("active = skipOn, fg = fg,"))
        // 底部功能行不用金色（2026-12-26 用户「下面的金色去掉」）：
        // 经典选中前景满色+加粗（非纯白白字、纯白深字，走 playerFg），未选中 65%，
        // 简洁徽标同前景色，两页均无开启态小点，无灰色 activeColor
        assertTrue(!player.contains("activeColor = Palette.AccentLight"))
        assertTrue(player.contains("if (active) playerFg() else playerFg(0.65f)"))
        assertTrue(player.contains("badge, color = fg, fontSize = 10.sp"))
        assertTrue(!player.contains("Modifier.fillMaxWidth().padding(horizontal = 33.dp)"))
        assertTrue(player.contains("Modifier.width(40.dp)"))
        assertTrue(player.contains("strokeLineWidth = 1.8f"))
        assertTrue(!player.contains("Modifier.size(4.dp).clip(CircleShape).background(fg)"))
        assertTrue(!player.contains("Modifier.size(4.dp).clip(CircleShape).background(Color.White)"))
        // 克制动态取色（2026-12-26 用户点醒听书几百章不变、要耐看）：
        // 背景深neutral低饱和晕染，强调色只用进度，控键图标走 playerFg
        // （非纯白白字、纯白深字）；纯白主题关动态取色：白底+深灰强调
        assertTrue(player.contains("val animatedBg = if (pureWhite) Color.White else dynamicBackgroundColor(baseColor)"))
        assertTrue(player.contains("val fg = playerFg()"))
        assertTrue(player.contains("val accent = if (pureWhite) playerAccent() else dynamicAccentColor(baseColor, animatedBg)"))
        assertTrue(player.contains("activeColor = accent"))
        assertTrue(player.contains("val tint = if (active) fg"))
        assertTrue(player.contains("spotColor = accent.copy(alpha = 0.18f)"))
        assertTrue(!player.contains("lighten(baseColor, 0.84f)"))
        // 切集动画照录屏量（2026-12-26 逐帧：切歌约400-500ms）：
        // 封面交叉淡化400ms、背景模糊+取色450ms、书名/章节淡入上移350ms、控键圆形涟漪
        assertTrue(player.contains("label = \"simpleCover\""))
        assertTrue(player.contains("animationSpec = tween(durationMillis = 400)"))
        assertTrue(player.contains("label = \"simpleBgCover\""))
        // 背景色450ms在取色层动画（baseColor），派生色同步过渡不双重动画
        assertEquals(1, player.split("tween(durationMillis = 450)").size - 1)
        assertTrue(src("ui/CoverColor.kt").contains("tween(durationMillis = 450)"))
        assertTrue(player.contains("SimpleAnimatedText(cleanBookTitle(book.title)"))
        assertTrue(player.contains("label = \"simpleChapterTitle\""))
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
        // 点集先取消排队中的预取/跳片头分析
        assertTrue(vm.contains("prefetchManager.cancelSchedule()"))
        assertTrue(vm.contains("skipJob?.cancel()"))
        // 分析/预取都延迟启动，先让起播走
        assertTrue(vm.contains("SKIP_ANALYSIS_DELAY_MS = 6_000L"))
        assertTrue(prefetch.contains("PREFETCH_START_DELAY_MS = 3_000L"))
        // 预下载只并行 1 集，不抢当前集带宽
        assertTrue(prefetch.contains("maxParallelDownloads = 1"))
        // 播放与预下载共用 OkHttp 连接池，不重复 TLS 握手
        assertTrue(prefetch.contains("sharedUpstreamClient"))
    }

    /**
     * 封面借搜抢起播队列（2026-12-26）：进播放页立即逐源搜，正在执行的
     * Low 搜索打不断、点集 High 取址排它后面。缓存命中立即应用，未命中
     * 延迟到起播后；点集取消借搜且登记同步清、起播后能重触发。
     */
    @Test fun coverEnhanceYieldsToPlaybackStart() {
        val vm = src("ui/AppViewModel.kt")
        // 延迟排在预取/跳片头之后，单源搜索超时从 20s 收紧
        assertTrue(vm.contains("COVER_ENHANCE_DELAY_MS = 10_000L"))
        assertTrue(vm.contains("COVER_BORROW_SEARCH_TIMEOUT_MS = 10_000L"))
        assertTrue(vm.contains("withTimeoutOrNull(COVER_BORROW_SEARCH_TIMEOUT_MS)"))
        assertTrue(!vm.contains("withTimeoutOrNull(20_000)"))
        // 缓存命中在延迟之前返回（立即应用），未命中等起播完再延迟
        val runCover = vm.substringAfter("private suspend fun runCoverEnhance")
            .substringBefore("private fun applyEnhancedCover")
        assertTrue(runCover.indexOf("applyEnhancedCover(cached)") <
            runCover.indexOf("delay(COVER_ENHANCE_DELAY_MS)"))
        // 等起播有界（2 分钟放弃本轮释放登记），不再无限 while delay
        assertTrue(runCover.contains("while (playerLoading) {"))
        assertTrue(runCover.contains("waitedMs >= 120_000L"))
        // 点集/上下集/startChapter 入口都取消借搜，起播后补触发
        assertTrue(vm.contains("cancelCoverEnhanceForPlayback()"))
        assertTrue(vm.split("cancelCoverEnhanceForPlayback()").size - 1 >= 4)
        assertTrue(vm.contains("ensureCoverEnhanced(book)"))
        // 取消同步摘登记可重触发，旧 job finally 只清自己那条
        assertTrue(vm.contains("coverEnhanceJobs.clear()"))
        assertTrue(vm.contains("coverEnhanceJobs[book.coverKey] === self"))
        assertTrue(!vm.contains("coverEnhanceInFlight"))
        // 取消不被 runCatching 吞：借搜每源前 ensureActive、CE 重抛，
        // 取消后不写 7 天负缓存
        val borrow = vm.substringAfter("private suspend fun borrowCover")
            .substringBefore("private fun superResCover")
        assertTrue(borrow.contains("currentCoroutineContext().ensureActive()"))
        assertTrue(borrow.contains("catch (e: kotlinx.coroutines.CancellationException)"))
        assertTrue(!borrow.contains("runCatching {"))
    }

    /** 预取取址 Low 只一处 + 取消不吞；点集地址缓存快路径在磁盘查之前 */
    @Test fun prefetchLowOnceAndStartChapterFastPath() {
        val vm = src("ui/AppViewModel.kt")
        val prefetch = src("player/Prefetch.kt")
        assertTrue(prefetch.contains("withContext(JsPriority.Low) { provider(bookId, index) }"))
        assertEquals(1, prefetch.split("JsPriority.Low").size - 1)
        assertTrue(vm.contains("provider = chapterAudioProvider"))
        // schedule 取消后不逐集继续取址/加下载
        val schedule = prefetch.substringAfter("fun schedule(")
            .substringBefore("fun cancelSchedule()")
        assertTrue(schedule.contains("currentCoroutineContext().ensureActive()"))
        assertTrue(schedule.contains("catch (e: kotlinx.coroutines.CancellationException)"))
        assertTrue(!schedule.contains("runCatching { provider"))
        // startChapter 顺序：内存地址缓存 -> 全缓冲磁盘查 -> High 取址
        // -> play() -> 落盘/分析/预取/封面（全在 play 之后）
        val start = vm.substringAfter("private suspend fun startChapter")
            .substringBefore("private fun scheduleFailureRetry")
        val peek = start.indexOf("prefetchManager.peekResolved(")
        val cached = start.indexOf("prefetchManager.cachedAudio(")
        val fresh = start.indexOf("prefetchManager.freshAudio(")
        val play = start.indexOf("controller.play(")
        assertTrue(peek in 0 until cached)
        assertTrue(cached < fresh)
        assertTrue(fresh < play)
        assertTrue(play < start.indexOf("flushProgress(markPlayed = true)"))
        assertTrue(play < start.indexOf("ensureSkipAnalysis()"))
        assertTrue(play < start.indexOf("schedulePrefetch()"))
        assertTrue(play < start.indexOf("ensureCoverEnhanced(book)"))
        // 跳片头分析延迟+Low（预取延迟在 Prefetch 内，上面已断言）
        assertTrue(vm.contains("delay(SKIP_ANALYSIS_DELAY_MS)"))
        assertTrue(vm.contains("withContext(JsPriority.Low) { chapterAudioProvider(book.id, idx) }"))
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

    /** 横屏/小屏播放页溢出（2026-12-29 架构修复 D）：两样式按
     * 高度分档缩小保持一屏，目录弹层高 min(380, 可用高85%)，
     * 诊断日志逐行 LazyColumn 不再整文件单个 Text */
    @Test fun compactHeightLayoutChapterSheetAndDiagLogLines() {
        // 分档边界：横屏约360dp=2档，小屏竖屏=1档，正常=0档
        assertEquals(2, playerHeightTier(360f))
        assertEquals(2, playerHeightTier(479f))
        assertEquals(1, playerHeightTier(480f))
        assertEquals(1, playerHeightTier(699f))
        assertEquals(0, playerHeightTier(700f))
        assertEquals(0, playerHeightTier(800f))
        // 目录高：横屏按可用高85%收，正常封顶380
        assertEquals(306f, chapterSheetHeightDp(360f), 0.01f)
        assertEquals(380f, chapterSheetHeightDp(800f), 0.01f)
        val player = src("ui/PlayerScreen.kt")
        // 经典封面占比/简洁封面边长都按档收，目录两处同高
        assertTrue(player.contains("maxHeight.value - 260f"))
        assertTrue(player.contains("maxHeight.value - 330f"))
        assertTrue(player.contains("simpleCoverSize"))
        assertTrue(player.contains("maxHeight - 238.dp"))
        assertEquals(
            2, player.split("Modifier.height(chapterSheetHeight)").size - 1,
        )
        assertTrue(!player.contains("Modifier.height(380.dp)"))
        // 诊断日志逐行渲染，复制/导出/清空/刷新保留
        val profile = src("ui/ProfileScreen.kt")
        assertTrue(profile.contains("itemsIndexed("))
        assertTrue(profile.contains("text.lines().reversed()"))
        assertTrue(!profile.contains("joinToString"))
        for (label in listOf("复制全部", "导出", "清空", "刷新")) {
            assertTrue(profile.contains(label))
        }
    }
}
