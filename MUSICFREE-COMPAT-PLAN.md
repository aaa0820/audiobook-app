# MusicFree 插件兼容方案（2026-12-24 已实施，未打包，排当前打包+vivo 批次之后；预览 screenshots/musicfree-plugin-manager-preview.png）

参考：maotoumao/MusicFree 源码 `src/types/plugin.d.ts`、`src/core/plugin/sandbox.ts`、`src/core/plugin/index.ts`、`src/pages/pluginManager/`；用户截图 `1000173559_3_0jpx.jpg`。
带密钥订阅链接只本机联调，不进仓库/记忆/本文。

## 订阅格式（真跑验证）
- `{ "plugins": [{ "name", "url", "version", "currentVersion"? }] }`，MusicFree 只认每项 `url`（.js 直链），其余字段仅展示。
- 用户订阅真跑：18 个插件全部下载成功（26–71KB），17 个 v2.0.2 + 1 个旧版；含音乐类与听书类（番茄/七猫/喜马/懒人/听友/书音/蜻蜓等），央视/百家/新闻联播按用户既有偏好默认不启用。
- 抽跑番茄听书、喜马拉雅（Node + axios 垫片）：`search(...,album)`、`getAlbumInfo`、`getMediaSource`、`getLyric`、`getRecommendPlaylistTags` 全通。番茄搜「三体」10 本、详情 42 章、取址成功；喜马搜「三体」20 本、详情 313 章、取址成功、歌词 rawLrc 809 字。

## 插件接口（PluginDefinition，全可选，platform 必填）
元信息：platform/version/appVersion/srcUrl/primaryKey/defaultSearchType/supportedSearchType/author/description/userVariables[{key,name,hint}]/hints。
方法：search(query,page,type=music|album|artist|playlist|lyric)→{isEnd,data}、getMediaSource(item,quality=low|standard|high|super)→{url,headers,userAgent,maxAge}、getMusicInfo、getLyric→{rawLrc,translation,lines}、getAlbumInfo(album,page)→{isEnd,albumItem,musicList}、getArtistWorks、getTopLists→[{title,data}]、getTopListDetail、getPlaylistInfo（旧名 getMusicSheetInfo）、importMusicItem、importPlaylist（旧名 importMusicSheet）、getRecommendPlaylistTags→{pinned,data[{title,data[{id,title}]}]}、getRecommendPlaylistsByTag(tag,page)、getMusicComments。
沙箱注入：require(axios/cheerio/crypto-js/dayjs/big-integer/qs/he/webdav/@react-native-cookies/cookies)、__musicfree_require、module/exports、console、env{userVariables,getUserVariables(),appVersion,os,lang,capabilities}、URL、process{platform,version,env}。插件为 async/Promise 模型。

## 映射到我们源模型（discover/search/details/resolveAudio/subtitles）
| 我们 | MusicFree | 说明 |
|---|---|---|
| search | search(kw,page,'album') 优先，supportedSearchType 无 album 时回退 music/playlist | album→Book；music 单曲→单章 Book（音乐类插件也能听） |
| details | getAlbumInfo(book,page) 分页拉全 musicList；playlist 走 getPlaylistInfo | musicList→Chapter[]，保留原始 item JSON 透传（id 之外字段如 trackId/book_id 插件取址要用） |
| resolveAudio | getMediaSource(track,'standard'→high→low 回退) | url+headers+userAgent；maxAge 接地址缓存 TTL |
| subtitles | getLyric(track) | rawLrc 解析 [mm:ss.xx]→SubtitleLine；lines 结构化优先 |
| discover | getRecommendPlaylistTags + getRecommendPlaylistsByTag / getTopLists+getTopListDetail | tag→分类页签，推荐歌单/榜单→分区 Book 列表；无推荐的插件首页只给搜索入口 |
| 设置项 | userVariables | 复用 x-rumi settings 表单，env.userVariables 注入，密钥类加密存不进备份 |
| 不接 | getArtistWorks/getMusicComments/import* | 听书用不上，能力标签不显示假入口；importMusicItem 后续可选 |

字段映射：Book.title←album.title、author←artist、coverUrl←artwork/cover/thumb_url、intro←description/intro/abstract、chapterCount←worksNum/chapter_count/tracks、paidState←isPaid；Chapter.title←track.title、durationSec←duration、url←原始 item JSON（urlAsIs）。

## 缺口（主要工作量）
1. **异步运行时**：现 QuickJS 源是同步模型、明确拒绝 Promise。MusicFree 插件全 async + axios。需给 QuickJS 加 Promise 微任务泵 + 宿主异步 http 桥（axios 垫片：get/post/request/create/defaults/interceptors 最小集），或同步 axios 垫片阻塞等待后 resolve——后者改动小，先走同步垫片，插件内 Promise.all 并发会串行化但能跑。
2. **require 库集**：万象插件只 require axios（adapter/core 为打包内部模块）；通用插件还可能要 cheerio/crypto-js/dayjs/qs/he/big-integer。先做 axios + crypto-js 常用子集（md5/sha/aes 已有宿主实现可垫），cheerio 用现有 HtmlEngine 垫 load/选择器子集，其余按需补、缺失报中文错不静默。
3. **原始 item 透传**：Book/Chapter 现只有 url 字符串，需存原始 JSON（bookUrl/chapter.url 放 JSON + urlAsIs 已可承载，书架/历史落盘要带上）。
4. **插件存储模型**：现 InstalledSource 强绑 .yqp manifest/module。需加 format 字段（yqp/musicfree），MusicFree 插件存 filesDir/musicfree/<platform>.js + Room 记录（platform/version/author/capabilities/userVariables/srcUrl/订阅来源），同 platform 覆盖更新。
5. **批量导入**：添加入口三选一——粘贴订阅链接（一键批量，逐个下载编译、成功/失败报数，失败不拖垮整批）、粘贴单个 .js 链接、本地 .js/.json 文件。订阅链接含密钥时只存本机加密区、不进备份/日志；同步订阅/更新插件走 srcUrl 或订阅重拉。
6. **能力标签**：编译时探测导出方法→标签（搜索/播放/歌词/推荐/专辑/歌单/榜单），旧名归一（getMusicSheetInfo→歌单等）。

## 插件管理页（照截图）
顶栏：返回 +「插件管理」+ 右上「+」添加 +「⋮」更多（更新插件/同步订阅/批量管理/订阅源管理）。
列表行：左侧序号、插件名大字、第二行「版本 · 作者」、第三行能力标签（· 分隔，超长截断）、右侧橙色开关、行尾 › 进详情（描述/设置项 userVariables/更新/删除/设为当前源）。
.yqp 源与 MusicFree 插件同列表混排，能力标签按各自真实能力显示；当前源高亮。
预览图：screenshots/musicfree-plugin-preview.png

## 排期
当前打包批次不打断；vivo 原子随身听批次之后实施。实施顺序：异步/axios 垫片+编译探测 → 订阅批量导入+存储 → search/details/resolveAudio/subtitles 映射 → discover 推荐分区 → 插件管理页换版 → 万象听书类插件逐个真跑（番茄/喜马/懒人/七猫/听友/书音/蜻蜓）。
