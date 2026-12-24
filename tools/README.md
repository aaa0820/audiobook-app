# tools — 源运行时地面验证

## yqp-harness.js

无第三方依赖（Node >= 18 + curl），用与计划中 QuickJS 绑定层相同的 ctx 垫片
在桌面真跑 .yqp 的 JS 源脚本，验证 `discover/search -> details -> resolveAudio`
全链路。接绑定层之前先在这里把「源的问题 / 垫片缺失 / 站点问题」分清，
不要打包到真机上试。

```bash
node tools/yqp-harness.js <包.yqp> [关键词=三体] [--module <moduleId>] \
     [--discover <categoryId>] [--chapter <章节下标，默认0>]
```

- 文件名含 `personal` 的包拒绝执行（带个人密钥，只允许静态扫描）。
- 音频只报域名 + HTTP 探测状态（Range 0-1023，另有 +UA / 无 Range 对照），
  不打印完整带签名 URL；非 2xx 时打印错误体摘要帮定位。
- 垫片可被 require 做自测：`const h = require('./tools/yqp-harness.js')`
  导出 `readZip / parsePackage / makeCtx / htmlExtract / loadModule`。

## ctx 垫片形态（2026-12-24 静态审计定版）

审计样本：官方多源包 `yuanqits-2026.11.26.yqp`（11 源：6 个 JS 模块 +
5 个声明式模块）+ 本地 6 个 .yqp + 3 个源码目录，共 15 份 JS 脚本。
实际用到的成员（括号内为使用脚本数）：

| 成员 | 形态 | 备注 |
|---|---|---|
| `ctx.keyword/page/categoryId/bookUrl/chapterUrl` | 字段 | page 为数字 |
| `ctx.book` | `{title,author,narrator,cover,description}` | **details 时宿主回填搜索结果书目**；官方 5/6 脚本用，喜马拉雅不判空，宿主必须保证存在（至少空字段对象） |
| `ctx.request(options)` | `{url,method,query,headers,jsonBody}` | 官方 6/6 用；`jsonBody` 为对象、宿主序列化并补 Content-Type |
| `ctx.http.get(url, opts)` | `opts={headers,query}` | 本地自写源用；`http.post/request` 无脚本使用，保留兼容 |
| 响应对象 | `.status/.body/.finalUrl` | `.json()`、`.headers` 无脚本使用（垫片仍提供） |
| `ctx.json.parse(text)` | | `stringify` 无脚本使用，保留 |
| `ctx.html.extract(html, selector[, attr])` | 返回数组 | 无 attr 取文本、有 attr 取属性；选择器子集 tag/.class/tag.class/#id/后代。**不是 `html.parse`** |
| `ctx.md5(text)` | hex 小写 | qimao、shuyinfm 签名用 |
| `ctx.aesEcbDecrypt(cipher, key)` | | 官方喜马拉雅用；按 AES-ECB/PKCS7、key=UTF-8 字节、密文 base64 实现，**未用官方脚本实测**，绑定层接时真机核对 |
| `ctx.sha256/base64/des` | | 15 份脚本均未使用，保留兼容；des 垫片明确抛错 |

入口与返回形态：脚本是全局函数 `discover/search/details/resolveAudio(ctx)`，
无 `module.exports`，QuickJS eval 后按名取函数。search/discover 返回数组
`[{title,url,urlAsIs,author,narrator,cover,description}]`；details 返回
`{title,author,narrator,cover,description,chapterOrder,chapters:[{title,url,urlAsIs,duration}]}`；
resolveAudio 返回 `{url, headers?}`（也兼容纯字符串）。

模块 JSON 实测：17 个模块均无 `allowedHttpHosts` 字段（明文 HTTP 白名单
实际为空，官方包内也无 `http://` 地址）；JS 模块 `scriptTimeoutMs` 均为
10000；`login` 仅官方 bilibili/ximalaya 有，字段含
url/alternateUrl/checkUrl/checkJsonPath/checkJsonValue/nicknameJsonPath/
cookieDomains/required/description，现解析器只取 url。
声明式模块（官方 5/11）：`search/details={request,json|html}`、
`audio={steps?,url,headers,rewrite?}`、`discover={categories,json|html}`。

## 已验证记录

2026-12-24，`yuanqi-ximalaya-v1.0.1.yqp`（非个人版）本机真跑：

- discover(hot)：30 条，821ms
- search("三体")：20 条，约 1.4s
- details（第一条）：313 章，4.5–6.8s（多页抓章节；超时预算要注意，
  模块给了 10000ms，不要按默认 3000 卡）
- resolveAudio（第 1/2 章）：返回 vod.xmcdn.com 地址 + Referer 头；
  音频 Range 探测在本机后台被出口策略拦截（403 policy_denied，
  非源/站点问题），可播性待真机或用户网络验证。
- 垫片自测：md5/sha256/base64 向量、aesEcbDecrypt 加解密往返、
  html.extract 文本/href/src 三种形态、personal 包拒绝执行，均通过。
