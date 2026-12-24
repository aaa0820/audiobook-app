#!/usr/bin/env node
/*
 * yqp-harness.js — 元气 .yqp JS 源的地面联调工具（无第三方依赖，需 Node >= 18 + curl）。
 *
 * 用途：在接 QuickJS 绑定层之前，用与计划中绑定层相同的 ctx 垫片在桌面真跑源脚本，
 * 验证 search -> details -> resolveAudio 全链路，并把「源的问题 / 垫片缺失 / 站点问题」分清。
 * 垫片形态来自 2026-12-24 对官方多源包（11 源）+ 本地 6 包的静态审计，见同目录 README.md。
 *
 * 用法：
 *   node tools/yqp-harness.js <包.yqp> [关键词=三体] [--module <moduleId>] [--discover <categoryId>]
 *
 * 安全：文件名含 personal 的包拒绝执行（带个人密钥，只允许静态扫描）。
 * 输出：每步条数/标题；音频只报域名 + HTTP 探测状态，不打印完整带签名 URL。
 */
'use strict';
const fs = require('fs');
const zlib = require('zlib');
const crypto = require('crypto');
const vm = require('vm');
const { spawnSync } = require('child_process');

/* ---------------- .yqp (zip) 读取：最小中央目录解析 + inflate ---------------- */
function readZip(buf) {
  // 找 End Of Central Directory
  let eocd = -1;
  for (let i = buf.length - 22; i >= 0 && i > buf.length - 22 - 65536; i--) {
    if (buf.readUInt32LE(i) === 0x06054b50) { eocd = i; break; }
  }
  if (eocd < 0) throw new Error('不是有效的 zip/.yqp 文件');
  const count = buf.readUInt16LE(eocd + 10);
  let off = buf.readUInt32LE(eocd + 16);
  const entries = new Map();
  for (let n = 0; n < count; n++) {
    if (buf.readUInt32LE(off) !== 0x02014b50) throw new Error('zip 中央目录损坏');
    const method = buf.readUInt16LE(off + 10);
    const compSize = buf.readUInt32LE(off + 20);
    const nameLen = buf.readUInt16LE(off + 28);
    const extraLen = buf.readUInt16LE(off + 30);
    const commentLen = buf.readUInt16LE(off + 32);
    const localOff = buf.readUInt32LE(off + 42);
    const name = buf.toString('utf8', off + 46, off + 46 + nameLen);
    // 本地头定位数据
    const lNameLen = buf.readUInt16LE(localOff + 26);
    const lExtraLen = buf.readUInt16LE(localOff + 28);
    const dataStart = localOff + 30 + lNameLen + lExtraLen;
    const comp = buf.subarray(dataStart, dataStart + compSize);
    let data;
    if (method === 0) data = Buffer.from(comp);
    else if (method === 8) data = zlib.inflateRawSync(comp);
    else throw new Error('不支持的 zip 压缩方法 ' + method + '：' + name);
    entries.set(name, data);
    off += 46 + nameLen + extraLen + commentLen;
  }
  return entries;
}

/* ---------------- 包解析（与 App 内 YqpParser 同规则） ---------------- */
function parsePackage(pkgPath) {
  const entries = readZip(fs.readFileSync(pkgPath));
  const text = (name) => entries.has(name) ? entries.get(name).toString('utf8') : null;
  const manifests = [...entries.keys()].filter(
    (k) => k === 'yuanqi-plugin.json' || k.endsWith('/yuanqi-plugin.json'));
  if (!manifests.length) throw new Error('包里没有 yuanqi-plugin.json');
  const plugins = manifests.map((mp) => {
    const root = mp.slice(0, mp.length - 'yuanqi-plugin.json'.length);
    const manifest = JSON.parse(text(mp));
    const modules = (manifest.modules || []).map((rel) => {
      const modulePath = root + rel.replace(/^\.\//, '');
      const mod = JSON.parse(text(modulePath));
      let script = null;
      if (mod.runtime === 'javascript') {
        const moduleDir = modulePath.includes('/')
          ? modulePath.slice(0, modulePath.lastIndexOf('/') + 1) : '';
        const candidates = [root + String(mod.script).replace(/^\.\//, ''), moduleDir + mod.script];
        const found = candidates.find((c) => entries.has(c));
        if (!found) throw new Error('JS 模块脚本不存在：' + mod.script);
        script = text(found);
      }
      return { path: modulePath, module: mod, script };
    });
    return { root, manifest, modules };
  });
  return plugins;
}

/* ---------------- 同步 HTTP（curl 子进程；镜像 SyncHttpBridge 规则） ---------------- */
const cookieJar = new Map(); // host -> Map(name -> value)
function syncHttp(module, method, url, opts) {
  opts = opts || {};
  let resolved = url;
  if (!/^https?:\/\//i.test(resolved)) {
    if (!module.baseUrl) throw new Error('相对地址但模块没配 baseUrl：' + url);
    resolved = new URL(resolved, module.baseUrl).toString();
  }
  const u = new URL(resolved);
  if (u.protocol === 'http:' && !(module.allowedHttpHosts || []).includes(u.host)) {
    throw new Error('明文 HTTP 不在源白名单内：' + u.host);
  }
  if (opts.query) {
    for (const [k, v] of Object.entries(opts.query)) {
      if (v !== undefined && v !== null) u.searchParams.append(k, String(v));
    }
  }
  const headers = Object.assign({}, module.headers || {}, opts.headers || {});
  const jar = cookieJar.get(u.host);
  if (jar && jar.size && !headers.Cookie && !headers.cookie) {
    headers.Cookie = [...jar.entries()].map(([k, v]) => k + '=' + v).join('; ');
  }
  let body = null;
  if (opts.jsonBody !== undefined) {
    body = JSON.stringify(opts.jsonBody);
    if (!headers['Content-Type'] && !headers['content-type']) headers['Content-Type'] = 'application/json';
  } else if (opts.body !== undefined && opts.body !== null) {
    body = typeof opts.body === 'string' ? opts.body : JSON.stringify(opts.body);
  }
  const args = ['-sS', '-i', '-L', '--max-redirs', '5', '--max-time', '20', '-X', method.toUpperCase()];
  for (const [k, v] of Object.entries(headers)) args.push('-H', k + ': ' + v);
  if (body !== null) args.push('--data-binary', '@-');
  args.push(u.toString());
  const r = spawnSync('curl', args, { input: body === null ? undefined : body, maxBuffer: 32 * 1024 * 1024 });
  if (r.error) throw new Error('curl 执行失败：' + r.error.message);
  let raw = r.stdout.toString('utf8');
  // curl -i -L：每个重定向一段头，剥掉中间段，只留最后一段头 + body。
  for (;;) {
    const m = raw.match(/^HTTP\/[\d.]+\s+(\d+)[^\n]*\n/);
    if (!m) break;
    const code = parseInt(m[1], 10);
    const headEnd0 = raw.search(/\r\n\r\n|\n\n/);
    if (headEnd0 < 0) break;
    const rest = raw.slice(headEnd0).replace(/^\r\n\r\n|^\n\n/, '');
    // 中间段：3xx 重定向，或代理 CONNECT 隧道段（200 Connection Established）
    if (/^HTTP\//.test(rest) && (code >= 300 && code < 400 || /Connection Established/i.test(raw.slice(0, headEnd0)))) { raw = rest; continue; }
    break;
  }
  const headEnd = raw.search(/\r\n\r\n|\n\n/);
  const head = headEnd >= 0 ? raw.slice(0, headEnd) : raw;
  const respBody = headEnd >= 0 ? raw.slice(headEnd).replace(/^\r\n\r\n|^\n\n/, '') : '';
  const lines = head.split(/\r?\n/);
  const status = parseInt((lines[0].match(/HTTP\/[\d.]+\s+(\d+)/) || [])[1] || '0', 10);
  const respHeaders = {};
  for (const line of lines.slice(1)) {
    const idx = line.indexOf(':');
    if (idx > 0) {
      const k = line.slice(0, idx).trim().toLowerCase();
      const v = line.slice(idx + 1).trim();
      if (k === 'set-cookie') {
        const pair = v.split(';')[0];
        const eq = pair.indexOf('=');
        if (eq > 0) {
          if (!cookieJar.has(u.host)) cookieJar.set(u.host, new Map());
          cookieJar.get(u.host).set(pair.slice(0, eq).trim(), pair.slice(eq + 1).trim());
        }
      }
      respHeaders[k] = respHeaders[k] ? respHeaders[k] + ', ' + v : v;
    }
  }
  if (status === 0) throw new Error('HTTP 请求无响应（curl exit ' + r.status + '）：' + u.host);
  return {
    status,
    headers: respHeaders,
    body: respBody,
    finalUrl: u.toString(),
    json() { return JSON.parse(respBody); },
  };
}

/* ---------------- ctx.html.extract：选择器子集 ----------------
 * 审计实测形态：ctx.html.extract(html, selector[, attr]) -> 数组
 * （无 attr 取文本内容，有 attr 取属性值）。选择器子集：tag / .class / tag.class /
 * #id / 后代组合（空格），够官方包 qimao 的 '.s-tit a' 等用法。 */
function htmlExtract(html, selector, attr) {
  const parts = String(selector).trim().split(/\s+/);
  let scopes = [String(html)];
  for (const part of parts) {
    const m = part.match(/^([a-zA-Z][\w-]*)?(?:\.([\w-]+))?(?:#([\w-]+))?$/);
    if (!m) throw new Error('html.extract 不支持的选择器：' + part);
    const [, tag, cls, id] = m;
    const next = [];
    for (const scope of scopes) {
      const re = /<([a-zA-Z][\w-]*)((?:\s+[\w-]+(?:\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+))?)*)\s*\/?>/g;
      let mm;
      while ((mm = re.exec(scope)) !== null) {
        if (tag && mm[1].toLowerCase() !== tag.toLowerCase()) continue;
        const attrs = mm[2] || '';
        const getAttr = (name) => {
          const am = attrs.match(new RegExp(name + '\\s*=\\s*(?:"([^"]*)"|\'([^\']*)\'|([^\\s>]+))'));
          return am ? (am[1] ?? am[2] ?? am[3] ?? '') : null;
        };
        if (cls && !(getAttr('class') || '').split(/\s+/).includes(cls)) continue;
        if (id && getAttr('id') !== id) continue;
        // 取元素内部 HTML（同名嵌套粗略配平）
        const innerStart = re.lastIndex;
        let depth = 1, pos = innerStart, inner = '';
        const tagRe = new RegExp('<(/?)' + mm[1] + '(?:\\s[^>]*)?>', 'gi');
        tagRe.lastIndex = innerStart;
        let tm;
        while ((tm = tagRe.exec(scope)) !== null) {
          if (tm[1] === '/') { depth--; if (depth === 0) { inner = scope.slice(innerStart, tm.index); pos = tagRe.lastIndex; break; } }
          else if (!tm[0].endsWith('/>')) depth++;
        }
        if (depth !== 0) { inner = scope.slice(innerStart); pos = scope.length; }
        next.push({ attrs, getAttr, inner });
        re.lastIndex = Math.max(re.lastIndex, innerStart); // 允许嵌套同类元素继续扫
      }
    }
    scopes = next.map((el) => el.inner);
    if (part === parts[parts.length - 1]) {
      return next.map((el) => attr
        ? (el.getAttr(attr) || '')
        : el.inner.replace(/<[^>]+>/g, '').replace(/&nbsp;/g, ' ')
            .replace(/&amp;/g, '&').replace(/&lt;/g, '<').replace(/&gt;/g, '>')
            .replace(/&quot;/g, '"').replace(/&#39;/g, "'").trim());
    }
  }
  return [];
}

/* ---------------- ctx 垫片（与计划中 QuickJS 绑定同形态） ---------------- */
function makeCtx(module, fields) {
  const request = (options) => {
    if (!options || !options.url) throw new Error('ctx.request 缺 url');
    return syncHttp(module, options.method || 'GET', options.url, options);
  };
  return Object.assign({
    keyword: '', page: 1, categoryId: '', bookUrl: '', chapterUrl: '',
    book: { title: '', author: '', narrator: '', cover: '', description: '' },
  }, fields, {
    request,
    http: {
      get: (url, opts) => syncHttp(module, 'GET', url, opts || {}),
      post: (url, opts) => syncHttp(module, 'POST', url, opts || {}),
      request,
    },
    json: {
      parse: (text) => JSON.parse(text),
      stringify: (value) => JSON.stringify(value),
    },
    html: { extract: htmlExtract },
    md5: (text) => crypto.createHash('md5').update(String(text), 'utf8').digest('hex'),
    sha256: (text) => crypto.createHash('sha256').update(String(text), 'utf8').digest('hex'),
    base64: {
      encode: (text) => Buffer.from(String(text), 'utf8').toString('base64'),
      decode: (text) => Buffer.from(String(text), 'base64').toString('utf8'),
    },
    // 审计实测：ctx.aesEcbDecrypt(base64密文, key字符串)。按 AES-128-ECB/PKCS7、
    // key 取 UTF-8 字节实现（官方喜马拉雅用法）；未用官方脚本实测，绑定层接时需真机核对。
    aesEcbDecrypt: (cipherText, key) => {
      const keyBuf = Buffer.from(String(key), 'utf8');
      const algo = keyBuf.length <= 16 ? 'aes-128-ecb' : keyBuf.length <= 24 ? 'aes-192-ecb' : 'aes-256-ecb';
      const padded = Buffer.alloc(algo === 'aes-128-ecb' ? 16 : algo === 'aes-192-ecb' ? 24 : 32);
      keyBuf.copy(padded);
      const decipher = crypto.createDecipheriv(algo, padded, null);
      return Buffer.concat([
        decipher.update(Buffer.from(String(cipherText), 'base64')),
        decipher.final(),
      ]).toString('utf8');
    },
    // 审计中无脚本使用 ctx.des；Node/OpenSSL3 不支持单 DES，明确抛错不假装。
    des: () => { throw new Error('ctx.des 垫片未实现（审计无脚本使用，QuickJS 绑定层再定）'); },
  });
}

/* ---------------- 脚本加载：全局函数入口（无 module.exports） ---------------- */
function loadModule(parsed) {
  if (!parsed.script) throw new Error('声明式 JSON 模块不在本 harness 范围（走解释器）');
  const sandbox = { console };
  vm.createContext(sandbox);
  vm.runInContext(parsed.script, sandbox, { filename: parsed.path, timeout: 5000 });
  const entries = {};
  for (const name of ['discover', 'search', 'details', 'resolveAudio']) {
    if (typeof sandbox[name] === 'function') entries[name] = sandbox[name];
  }
  return entries;
}

/* ---------------- 音频探测：只报域名+状态 ---------------- */
function probeAudio(url, headers, useRange) {
  let host = '(invalid)';
  try { host = new URL(url).host; } catch (e) { return { host, status: 0, note: 'URL 无效' }; }
  const args = ['-sS', '--max-time', '20', '-w', '\n__PROBE__%{http_code} %{content_type} %{size_download}'];
  if (useRange !== false) args.push('-H', 'Range: bytes=0-1023');
  else args.push('-o', '/dev/null', '--max-filesize', '2000000'); // 无 Range 只探状态，不整文件下载
  for (const [k, v] of Object.entries(headers || {})) args.push('-H', k + ': ' + v);
  args.push(url);
  const r = spawnSync('curl', args, { maxBuffer: 4 * 1024 * 1024 });
  const out = (r.stdout || Buffer.alloc(0)).toString('utf8');
  const marker = out.lastIndexOf('\n__PROBE__');
  const bodyText = marker >= 0 ? out.slice(0, marker) : out;
  const [code, type, size] = (marker >= 0 ? out.slice(marker + 10) : '').trim().split(/\s+/);
  const status = parseInt(code || '0', 10);
  return {
    host, status, contentType: type || '', bytes: parseInt(size || '0', 10),
    // 非 2xx 时带回错误体摘要（不含 URL），方便分清站点拒绝原因
    errorBody: status >= 400 ? bodyText.slice(0, 300).replace(/\s+/g, ' ') : '',
  };
}

/* ---------------- 主流程 ---------------- */
function main() {
  const argv = process.argv.slice(2);
  const pkgPath = argv[0];
  if (!pkgPath) { console.error('用法: node yqp-harness.js <包.yqp> [关键词] [--module id] [--discover categoryId]'); process.exit(2); }
  if (/personal/i.test(pkgPath)) {
    console.error('拒绝执行 personal 包（带个人密钥，只允许静态扫描）：' + pkgPath);
    process.exit(2);
  }
  const keyword = argv[1] && !argv[1].startsWith('--') ? argv[1] : '三体';
  const optVal = (flag) => { const i = argv.indexOf(flag); return i >= 0 ? argv[i + 1] : null; };
  const plugins = parsePackage(pkgPath);
  const allModules = plugins.flatMap((p) => p.modules.map((m) => ({ plugin: p.manifest, ...m })));
  const wanted = optVal('--module');
  const target = wanted
    ? allModules.find((m) => m.module.id === wanted)
    : allModules.find((m) => m.script);
  if (!target) { console.error('没找到可跑的 JS 模块（--module ' + wanted + '）'); process.exit(2); }
  console.log('包: ' + pkgPath);
  console.log('插件: ' + target.plugin.name + ' v' + target.plugin.version +
    ' / 模块: ' + target.module.name + ' (' + target.module.id + ')' +
    ' / scriptTimeoutMs=' + (target.module.scriptTimeoutMs || 3000));
  const entries = loadModule(target);
  console.log('入口函数: ' + Object.keys(entries).join(', '));
  const mod = target.module;
  const run = (name, fields) => {
    const t0 = Date.now();
    const out = entries[name](makeCtx(mod, fields));
    console.log('[' + name + '] 耗时 ' + (Date.now() - t0) + 'ms');
    return out;
  };

  let firstBook = null;
  const discoverCat = optVal('--discover');
  if (discoverCat && entries.discover) {
    const items = run('discover', { categoryId: discoverCat, page: 1 });
    const list = Array.isArray(items) ? items : (items && items.items) || [];
    console.log('discover(' + discoverCat + ') 条数: ' + list.length);
    list.slice(0, 3).forEach((b, i) => console.log('  ' + (i + 1) + '. ' + b.title + ' | url=' + b.url));
    firstBook = list[0] || null;
  }
  if (entries.search) {
    const items = run('search', { keyword, page: 1 });
    const list = Array.isArray(items) ? items : (items && items.items) || [];
    console.log('search("' + keyword + '") 条数: ' + list.length);
    list.slice(0, 5).forEach((b, i) =>
      console.log('  ' + (i + 1) + '. ' + b.title + ' | 主播=' + (b.narrator || '-') +
        ' | url=' + b.url + ' urlAsIs=' + !!b.urlAsIs + ' | 封面=' + (b.cover ? '有' : '无')));
    if (!firstBook) firstBook = list[0] || null;
  }
  if (!firstBook) { console.error('search/discover 无结果，后续步骤跳过'); process.exit(1); }

  const detail = run('details', {
    bookUrl: firstBook.url,
    book: {
      title: firstBook.title || '', author: firstBook.author || '',
      narrator: firstBook.narrator || '', cover: firstBook.cover || '',
      description: firstBook.description || '',
    },
  });
  const chapters = (detail && detail.chapters) || [];
  console.log('details: ' + (detail && detail.title) + ' | 章节数: ' + chapters.length +
    ' | chapterOrder=' + ((detail && detail.chapterOrder) || '(默认)'));
  chapters.slice(0, 3).forEach((c, i) =>
    console.log('  章' + (i + 1) + '. ' + c.title + ' | url=' + c.url + ' | 时长=' + (c.duration || '-')));
  if (!chapters.length) { console.error('details 无章节，后续步骤跳过'); process.exit(1); }

  const chapterIdx = Math.min(chapters.length - 1, Math.max(0, parseInt(optVal('--chapter') || '0', 10) || 0));
  console.log('resolveAudio 目标章节: 第' + (chapterIdx + 1) + '章 ' + chapters[chapterIdx].title);
  const audio = run('resolveAudio', { chapterUrl: chapters[chapterIdx].url });
  const audioUrl = typeof audio === 'string' ? audio : audio && audio.url;
  const audioHeaders = (audio && audio.headers) || {};
  if (!audioUrl) { console.error('resolveAudio 没返回地址'); process.exit(1); }
  const probe = probeAudio(audioUrl, audioHeaders);
  console.log('resolveAudio: 域名=' + probe.host + ' | 探测 HTTP ' + probe.status +
    ' | content-type=' + probe.contentType + ' | Range 实收字节=' + probe.bytes +
    ' | 返回请求头=' + (Object.keys(audioHeaders).join(',') || '无'));
  // 对照探测：源返回头之外补浏览器 UA，区分「源少给头」与「地址本身失效」
  const probeUa = probeAudio(audioUrl, Object.assign(
    { 'User-Agent': 'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36' },
    audioHeaders));
  console.log('对照探测(+UA): HTTP ' + probeUa.status + ' | content-type=' + probeUa.contentType +
    ' | Range 实收字节=' + probeUa.bytes);
  if (probe.errorBody) console.log('探测错误体: ' + probe.errorBody);
  const probeNoRange = probeAudio(audioUrl, audioHeaders, false);
  console.log('对照探测(无Range): HTTP ' + probeNoRange.status + ' | content-type=' + probeNoRange.contentType +
    ' | 实收字节=' + probeNoRange.bytes);
  const ok = (probe.status === 200 || probe.status === 206) && probe.bytes > 0;
  console.log(ok ? '结论: 全链路通，音频可播（Range 探测成功）' : '结论: 音频探测未通过，见上状态');
  process.exit(ok ? 0 : 1);
}

module.exports = { readZip, parsePackage, makeCtx, htmlExtract, loadModule };
if (require.main !== module) { /* 被 require 时只导出垫片供自测 */ }
else try { main(); } catch (e) {
  console.error('失败: ' + (e && e.stack ? e.stack.split('\n').slice(0, 3).join('\n') : e));
  process.exit(1);
}
