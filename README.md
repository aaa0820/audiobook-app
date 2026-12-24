# 听书（占位名）

独立听书 App，只打安卓 arm64。软件不带内容，源由用户自己添加；
源格式兼容元气听书 `.yqp` 插件（官方多源包和自写插件都能直接导入）与
MusicFree 插件（订阅链接批量导入、单个 `.js` 链接、本地 `.js`/`.json` 文件；
订阅链接加密存本机、不进备份，央视/百家讲坛/新闻联播类插件新装默认不启用）。

## 架构

- **原生 Kotlin + Jetpack Compose**（Material3，单 Activity），简单干净：
  浅色底、白卡、细分割线，风格色只做小面积点缀，不堆卡片、无花哨渐变；毛玻璃只用在底栏（用户 2026-12-24 定），其他页不加。
- **播放**：Media3 ExoPlayer + `MediaSessionService`（`player/PlaybackService.kt`），
  后台播放、锁屏/通知栏控制、耳机按键、音频焦点、拔耳机暂停走官方；
  UI 经 `MediaController` 连接（`player/PlayerController.kt`），不直接持有播放器。
- **源运行时**：QuickJS（dokar3 quickjs-kt-android 1.1.4）跑 .yqp 的 JS 模块，
  同步入口 `discover / search / details / resolveAudio / subtitles`；
  单宿主函数 `__hostCall` + JS prelude 构造 ctx（keyword/page/categoryId/
  bookUrl/chapterUrl/book 回填、request/http.get|post|request 同步、
  json、html.extract、md5/sha256/base64、aesEcbDecrypt、des），
  `ctx.http.*` 走 `source/SyncHttpBridge.kt`（OkHttp 同步请求、白名单明文
  HTTP、Cookie 按域存），专用单线程串行、每次新建实例隔离、内存上限 64MB；
  入口预算 details 180s / 其余 90s（联调实测官方源 search 12.5–22.8s、
  details 多页抓章 6–94s，模块 scriptTimeoutMs 上限 10s 硬卡会误杀）。
  声明式 JSON 模块由 `source/DeclarativeInterpreter.kt` 解释（模板变量/
  json 点路径/html 选择器/audio steps+vars+rewrite），HTML 解析与选择器
  引擎在 `source/HtmlEngine.kt`（纯 Kotlin，无第三方依赖）。
- **导入解析**：`source/YqpParser.kt` 支持单插件包与多插件包（子目录布局），
  校验 format、模块引用、脚本存在与 512KB 上限；单元测试在
  `app/src/test/.../YqpParserTest.kt`，已用喜马拉雅非个人版与懒人个人版真包
  本机验证解析通过（个人包不进仓库）。
- **存储**：Room 存书架/进度/源（`data/AppDatabase.kt`，DB v4，3→4 正式迁移
  给 sources 加 format/capabilities/description/srcUrl，书架不丢；
  MusicFree 脚本存 filesDir/musicfree/<platform>.js，订阅链接只进
  SourceData 加密区），DataStore 存全部设置
  （`data/SettingsStore.kt`，改动即落盘、重启恢复）与假账号。
- **打包**：GitHub Actions（`.github/workflows/build.yml`），push main /
  手动触发，版本号按 run_number 递增（1.0.<run> / 1000000+run），只打 arm64，
  先跑单元测试再 assembleRelease，校验版本/架构/媒体前台服务权限/
  Manifest 组件与 dex 引用完整性后，固定签名就绪时滚动发布 Release
  「latest」（APK + version.json，App 内更新走固定直链）。
  签名密钥在仓库外（勿提交、勿外传，请备份），CI 经 secrets 注入；
  未设 secret 时只出 artifact 不发 Release，防 debug 签名首包与正式签名冲突。

## 界面（第二阶段已接真源，mock 退场）

底栏三入口（用户 2026-12-24 定）：首页 / 书架 / 我的，上方一条迷你播放器；记录统计、播放历史、插件都进「我的」。迷你播放器+底栏整块磨砂玻璃（Haze 1.5.1，与 Compose BOM 2024.12 对齐，2.x 需更高 compileSdk、升级 Compose 时再跟）：内容全屏延伸到底栏下方注册为 hazeSource，底栏 hazeEffect 背景模糊 24dp + 白色 72% 半透明底，滚动时封面/文字透出模糊，图标文字在模糊层之上、选中态仍风格色；Android 12L(API 32)+ 真模糊，API 32 以下（含 minSdk 23）自动回退 92% 半透明 scrim 不崩。各列表 contentPadding 底部留 132dp 防最后一项被压。
首页（照用户 2026-12-24 参考图：搜索胶囊——全 App 唯一搜索入口、无头像/免/加号，分类页签横滑推荐/小说/儿童/相声/评书/历史…选中下划线真过滤，大横幅轮播自动/滑动切换+指示点，分类宫格 4列x2行排行榜/都市/玄幻/历史/爆更/仙侠/悬疑/全部真筛选，热门推荐+查看全部、3 列方封面网格书名两行+播放量小字按 playsCount 真算格式化；不做领现金/会员/刷歌/定制专属条/喇叭公告条；迷你播放器保持条形——能看章节/进度，圆形钮收进底栏会挤入口且丢信息）、书架（继续收听 + 书架网格）、
我的（顶部假账号卡：头像带等级头像框、昵称可改（铅笔弹层改昵称+头像色）、
LV 等级称号徽章、成长值进度条，点进等级页；收听统计一行三栏
今日/累计/连续真算自历史；播放历史/插件/收听成就/设置各一个入口，
无重复入口。子页全屏带返回：播放历史列表点一条断点续播；插件管理页（照 MusicFree：顶栏 +/⋮、序号/版本·作者/能力标签/开关、
点行展开描述/设置项/设当前源/更新/删除，.yqp 与 MusicFree 混排；
「+」订阅链接/单个链接/本地文件三选一，「⋮」更新插件/同步订阅/
批量管理/订阅源管理）导入 .yqp 与 MusicFree 插件；设置页五组全真生效（用户 2026-12-24 定，
`ui/ProfileScreen.kt` PlaybackSettingsScreen，全部持久化 DataStore）：
播放（默认倍速、续播回退 关/3/5/10 秒——断点续听与暂停 5 秒以上再播时
真回退、跳片头手动秒数、定时结束淡出——最后 30 秒音量按剩余比例渐小
经 MediaController.setVolume、拔耳机暂停——服务层
setHandleAudioBecomingNoisy 按设置实时改 + UI 侧 becoming-noisy 广播同步
暂停状态、连蓝牙自动播放——AudioDeviceCallback 监听蓝牙耳机/音箱
接入自动续播，默认关）；下载缓存（预缓冲集数、仅 Wi-Fi 预缓冲、
仅 Wi-Fi 下载、缓存上限 200MB/500MB/1GB/2GB、清理缓存显示真实占用
点按真清归零）；外观（深色模式跟随系统/浅色/深色全 App 真切换——
ui/Theme.kt Palette 整套色板按模式切换+状态栏图标明暗跟随，播放器/
详情封面取色深底不受影响）；数据（备份导出/导入：书架/历史/全部设置/
账号等级 JSON 经系统文件选择器，data/Backup.kt 格式
audiobook-backup/v1，导入格式不对报错不半恢复，单测 BackupTest 往返）；
关于（检查更新真入口逻辑 data/UpdateCheck.kt：拉版本文件 JSON 真比
版本，仓库未建、更新源未配置时如实提示「更新源未配置」不假装最新，
第二阶段填 UPDATE_FEED_URL 接 Release；版本号读 PackageManager 真值、
源格式说明 .yqp + MusicFree））；
子页：搜索；详情（照用户参考图喜马拉雅风简单干净版：封面动态取色压深头图（ui/CoverColor.kt：有 coverUrl 时 Coil 位图 + AndroidX Palette 提取主色，mock 用每书 coverColor、不同书不同色；压深保白字对比，换书 600ms 平滑过渡；目录下划线/立即播放/正在播放点缀同跟封面色）、
左封面右书名+主播、标签胶囊、简介可展开、白底圆角上沿目录区只留「目录」、
连载状态+共N集+倒序切换、章节行日期/时长/下载状态、底部固定
加入书架/立即播放双按钮；不做会员条、月票、更多主播版本、分享、书评/找相似）；
播放器（照用户参考图音乐播放器风：封面动态取色压深全屏背景（同 CoverColor，有真实封面时另叠模糊封面+暗罩）、左上书名+主播、
中间大方封面、章节名+下一集、控键区精致化（2026-12-24 用户反馈控键不好看后重做）：
进度条 3dp 细轨圆角端（已播纯白/未播 28% 白）+12dp 白圆拖动点（拖动放大 16dp），
时间 12sp 等宽数字两端对齐（当前 72% 白、总时长 55% 白）；
中间播放键 72dp 白色实心大圆+深色图标（取当前封面背景色，背景已是取色压深，
白圆对比最干净、不再叠取色圆）+轻阴影，播放三角光学居中右移 2dp；
上一/下一集 56dp 触控区+34dp 白图标，与大圆同轴线、间距 38dp 留白足，禁用压 30% 白；
三键点按均缩放反馈（播放 0.94/跳集 0.9）+圆形波纹。
底部四图标章节/倍速/定时/更多等宽均分（章节与定时换位，用户 2026-12-24 定）（图标 24dp+小字 11sp；连播入口
2026-12-24 用户拍板去掉，播完默认顺序连播下一集+跳片头，无单集循环/播完停止模式，
播放设置里也没有自动连播开关），
开启态图标小字全白加粗+标签下 4dp 白圆点（四格预留圆点位不跳动），未开启压 55% 白，
定时开启另有右上黄点，点按缩放 0.92+圆角波纹）。播放器全部弹层（章节/倍速/定时/更多）统一封面动态取色（用户 2026-12-24 定）：
与背景同源派生（ui/CoverColor.kt rememberCoverBaseColor 已动画主色；背景压深 0.55、
弹层底压深 0.38 分层、开关/选中 chips/当前集高亮用主色压深 0.18 后提亮 0.28），
深底白字保对比、换书平滑过渡，不用固定白底蓝开关；未选中 chips/分隔线/拖拽柄
为白色低透明度。详情页与播放器页全屏，不带底栏和迷你播放器。
等级页（照用户参考图「我的等级」）：顶部返回+我的等级+规则（弹层写清成长值
算法与阈值表）；六边形称号徽章本地 Canvas 绘制（称号竖排圆标+人物剪影+水波，
底色随等级），横滑看相邻等级、左右露出、指示点；昵称、大字 LVx 称号（衬线）、
成长值进度条+已收听天数/成长值 x/y+明细（弹层逐项对账）；权益卡只做本地化妆
（头像框/昵称徽章/称号展示，未解锁带锁，不要月票/折扣/购买）；每日任务
（收听30分钟+10/听完一集+10/收听60分钟+15/加入书架一本+5）进度真算自今日
数据、完成打勾、奖励真加成长值且按天防重复领取，未完成按钮跳首页/书架。
等级体系科举称号 LV1-8 童生→秀才→举人→贡士→进士→探花→榜眼→状元，
阈值 0/200/500/1200/2500/5000/9000/15000；成长值 = 累计收听分钟
+ 累计收听天数×20 + 听完集数×5 + 每日任务奖励累计（data/Level.kt 纯逻辑+
单测 LevelTest）。假账号只存本机 DataStore（data/AccountStore.kt，昵称/头像色/
听完集数/今日计数/任务奖励，跨天归零），不联网不登录。mock 核对：累计
17940 秒=299 分钟、收听 6 天、种子听完 18 集、任务奖励 40 →
549 成长值 = LV3 举人，距 LV4 贡士（1200）还差 651，截图数字与此对齐。
收听成就页（照用户参考图，入口在「我的」和等级页底部）：顶部返回+收听成就+
分享图标；累计收听大字（4 小时 59 分钟，真算自历史）+昵称/等级/连续天数；
「我的书架」三列封面网格，书名一行省略、进度细条（口径=(书架已听集数+本集
进度)/总集数）、该书收听时长（历史 listenedSec，mock 6 本 43/59/45/40/25/0
分钟），点书进详情；底部红色「晒我的收听成就」与右上分享图标同功能：本地
Canvas 生成 900×1200 分享图存 cacheDir/share/，经 FileProvider+系统分享
发图+文案（数字同口径真算，生成失败退回纯文案），不要公开开关/喜马DNA。
图标全 App 统一 Material Icons **Rounded** 圆角风格（material-icons-extended，
含 core 集 PlayArrow/Home/Person 等 Rounded 变体，已下载 1.7.6 AAR 核对类存在）：
播放器收起=KeyboardArrowDown、上/下一集=SkipPrevious/SkipNext、播放暂停=
PlayArrow/Pause 真切换；底部四入口——章节=FormatListBulleted 列表（章节弹层当前集带 GraphicEq 正在播放标）、倍速=GraphicEq 波形、
定时=Timer 秒表（开启时图标右上角黄点+标签变倒计时）、
更多=MoreHoriz；弹层标题/下载/书架/已选对勾同为 Rounded。
其他页同批统一：底栏 Home/MenuBook/Person、「我的」菜单 History/Extension/
EmojiEvents/Settings、等级页 Face/MilitaryTech/EmojiEvents/Lock、成就页 IosShare、迷你播放器与书架继续
收听 PlayArrow/Pause、搜索 Search、详情 ArrowBack/KeyboardArrowUp/Down/
SwapVert/Schedule/Download(DownloadDone)/LibraryAdd(LibraryAddCheck)；
首页「查看全部 ›」「▷ 播放量」两个字形已换 ChevronRight/PlayArrow 图标，
全 App 无占位字形图标。
倍速、定时关闭、播完默认顺序连播下一集（听完计数照记）、
自动识别跳片头/片尾（见下）、章节下载状态、
加入书架、源导入解析均为真实状态/真代码；
音频本身第二阶段接源 `resolveAudio` 直链后真播。

`screenshots/` 为界面预览图（本机无 Android SDK，按 Compose 布局同尺寸
412×915 镜像渲染，图标按 Material Rounded 形态矢量绘制）：home.png /
shelf.png / mine.png（我的：账号卡+统计+四入口）/ level.png（等级页）/
achievement.png（收听成就）/ settings.png（设置页五组首屏）/ detail.png / player.png / player-more.png
（播放器「更多」弹层，含自动跳片头片尾状态）；真机/CI 渲染图在打包阶段补。

## 自动识别跳片头/片尾

原理：同一本书相邻几集的片头/片尾通常是同一段音频，正文每集不同。
后台取相邻最多 3 集开头各前 180 秒、结尾各后 180 秒
（`player/MediaCodecPcmExtractor.kt`：MediaExtractor+MediaCodec 解码直链、
透传 headers、下混单声道抽稀到约 8kHz、90 秒超时兜底，失败返回 null
不影响播放），切 100ms 帧提指纹（能量/过零率/低频占比/高频占比，
`player/SkipDetection.kt` 纯算法无 Android 依赖），逐帧相似度比对找
共同段：共同前缀结束点=片头时长、共同后缀开始点=片尾起点；
±1 秒对齐搜索容忍结尾 seek 误差，边界附近共同静音帧吸附修正
（片头结束常有停顿）。识别结果按书缓存 Room `skip_cache` 表
（`data/AppDatabase.kt`，DB version 2）；置信度 <0.80、共同段 <3 秒
或 >175 秒、样本 <2 集时不自动跳，回退手动秒数。
编排在 `player/SkipAnalyzer.kt`（IO 线程，不卡播放）；
`AppViewModel.ensureSkipAnalysis()` 在播放时后台触发，
章节音频地址由第二阶段源 `resolveAudio` 经 `chapterAudioProvider` 注入
（未注入时不分析不报错）；原型当前书预置 mock 识别结果
（片头 32 秒/片尾 18 秒）演示弹层状态，接源后由真分析+缓存覆盖。
播放器「更多」弹层：顶部显示「片头 00:32 · 片尾 00:18（自动识别）」，
跳片头/跳片尾各有自动识别开关+手动秒数 chips（选手动即关自动，
一键改回手动）；到片尾起点自动下一集、进新集跳过片头，
跳过时播放器页底部轻提示「已跳过片头/片尾 …」带撤销
（撤销回片头开头/上一集片尾继续听且本集不再自动跳片尾），5 秒自消。
限制：每集片头不同（逐集报幕集数/章节名）、无共同段、直链不支持
Range/seek（结尾抽不到时只识别片头）、片头超过 180 秒窗口时识别不到，
均回退手动秒数，不乱跳。合成波形单测 `SkipDetectionTest`：
3 集共享 32 秒片头/18 秒片尾+不同正文+噪声增益，边界命中 32/18 秒，
无共同段与整窗全共同时返回 null；本机无 JDK 已用同公式 Python 镜像
跑通同组用例，CI 跑 Kotlin 单测为准。

## 预缓冲后面几集

听当前集时后台预取后面几集（用户 2026-12-24 定，`player/Prefetch.kt`）：
播放/跳集/自动进新集/改设置时调度，先经源 `resolveAudio`（第二阶段注入的
`chapterAudioProvider`，未注入时不做事）拿直链+请求头，再用 Media3
`DownloadManager` 把音频预下载进 `SimpleCache`（cacheDir/prefetch-cache），
下一集播放经 `CacheDataSource` 按 customCacheKey=bookId:chapterIndex 命中
缓存秒开不断流；请求头按 URL 注册表经 OkHttp 拦截器注入，预下载与播放
共用上游工厂。直链可能过期：预取地址带时间戳，临播超过 10 分钟重新
resolveAudio 校验刷新（`PrefetchManager.freshAudio`），已进缓存的音频
不依赖直链。设置入口在「我的 → 设置 → 下载缓存」：预缓冲集数 关/1/3/5（默认 3）、
仅 Wi-Fi 预缓冲（默认开，流量下只预取地址不下音频、不偷跑流量，关掉
流量下也下载）、缓存上限 200MB/500MB/1GB/2GB（默认 500MB）、
清理缓存（显示 SimpleCache 真实占用，点按取消下载+逐 key 删文件，
清后占用归零），均持久化 DataStore。章节列表（详情目录）已缓冲集标
「已缓冲」、缓冲中标百分比、流量下只拿地址标「已预取地址」；换书/跳集/
关预缓冲取消无关未完成预取（removeDownload），已完成的留缓存；
缓存上限由自实现 MutableLruEvictor 按最近使用 LRU 清理最旧的
（Media3 自带 LeastRecentlyUsedCacheEvictor 上限写死、改设置不生效，
故同口径自实现可调上限，调小立即修剪超出部分）。
DownloadManager 直接使用（无 DownloadService），进程存活期间下载，
并行上限 2。

## 第二阶段状态（2026-12-24）

1. ✅ QuickJS eval + ctx 绑定层、声明式 JSON 模块解释器（见上「源运行时」）。
2. ✅ UI 接真源：插件导入落盘 filesDir/sources/ + Room sources 表（同 id
   覆盖更新、启停/删除/当前源持久化）；首页 discover 分类/搜索/详情章节/
   播放 resolveAudio 直链+headers 接 Media3；书架/历史/进度 Room 落盘
   （history 按书+天一行，DB v3）；预缓冲/跳片头 chapterAudioProvider
   注入真地址，skip_cache 读写 Room；mock 数据退场，无源空状态引导导入；
   假账号种子清零（新装 LV1 起步）。
3. ✅ 本机联调（2026-12-24，官方 11 源 + 喜马拉雅非个人版 + 懒人个人版）：
   通 5（博看/云图/哔哩/听书网/喜马非个人，音频 Range 探测 206）、
   部分通 3（书音FM 搜索非法请求为源/WAF 问题；官方喜马拉雅播放网关
   522 为源方问题；懒人个人版多数书目已下架、未下架书全链路 206）、
   不通 5（七猫 API 已变、听友域名迁移、番茄网关需宿主注入播放凭证
   TOKEN_REQUIRED、念音/有听站点出口拦截待真机验——后两类不能判源坏）。
   ctx 垫片无新增缺失。个人包只本机测、不进仓库。
4. 建仓库 aaa0820/audiobook-app（公开，MIT）+ CI secrets 注入签名 +
   Release 滚动发布 + App 内更新接 version.json（见「打包」）。
5. 待真机验：出声、后台/锁屏/耳机按键、磨砂模糊、封面取色、预缓冲秒开、
   跳片头识别、念音/有听在用户网络是否可达。
6. App 定名与图标仍占位「听书」，不挡打包。

参考：Voice（PaulWoitaschek/Voice，GPL-3.0）只借架构与交互思路，不搬代码。
