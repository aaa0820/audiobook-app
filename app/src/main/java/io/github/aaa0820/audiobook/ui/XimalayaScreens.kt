package io.github.aaa0820.audiobook.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import io.github.aaa0820.audiobook.data.XimalayaFavorite
import io.github.aaa0820.audiobook.data.XimalayaSubscription
import io.github.aaa0820.audiobook.data.fmtTime

/**
 * 登录卡片居中缩放注入脚本（v1.0.127 真机：桌面 UA + 整页缩放没生效，
 * 页面按桌面宽布局溢出，二维码在屏外）。不依赖页面 class 名：
 * 按「扫码登录」文案找最小元素，向上找登录卡片，固定居中并按屏宽缩放，
 * 卡片内方形二维码图放大到可扫尺寸；找不到卡片时整页缩放兜底。
 * 幂等：已适配且在屏内只补二维码尺寸，页面异步渲染/二维码刷新后反复注入校正。
 */
internal const val XIMALAYA_LOGIN_FIT_JS = """
(function(){try{
var W=window.innerWidth;
function txt(e){return e.innerText||e.textContent||'';}
function fitQr(card){
  var els=card.querySelectorAll('canvas,img,svg');
  for(var i=0;i<els.length;i++){var r=els[i].getBoundingClientRect();
    if(r.width>=50&&r.height>=50&&r.width/r.height>0.75&&r.width/r.height<1.33){
      els[i].style.setProperty('width','220px','important');
      els[i].style.setProperty('height','220px','important');
      els[i].style.setProperty('max-width','72vw','important');
    }}
}
// v1.0.129 真机：卡片居中了但二维码在卡片右列，右半被裁识别不到。
// 直接定位二维码元素本身居中，不再只居中卡片。
var qr=null,qrArea=0;
var qels=document.querySelectorAll('canvas,img,svg');
for(var qi=0;qi<qels.length;qi++){var qrct=qels[qi].getBoundingClientRect();
  if(qrct.width>=80&&qrct.height>=80&&qrct.width/qrct.height>0.8&&qrct.width/qrct.height<1.25){
    var qa=qrct.width*qrct.height;
    if(qa>qrArea){qr=qels[qi];qrArea=qa;}}}
if(qr){
  var qanc=qr.parentElement;
  while(qanc&&qanc!==document.documentElement){
    qanc.style.setProperty('transform','none','important');
    qanc.style.setProperty('filter','none','important');
    qanc.style.setProperty('overflow','visible','important');
    qanc=qanc.parentElement;}
  document.documentElement.style.setProperty('overflow','hidden','important');
  document.body.style.setProperty('background','#ffffff','important');
  document.body.style.setProperty('overflow','hidden','important');
  var size=Math.min(260,W-48);
  qr.style.setProperty('position','fixed','important');
  qr.style.setProperty('box-sizing','border-box','important');
  qr.style.setProperty('width',size+'px','important');
  qr.style.setProperty('height',size+'px','important');
  qr.style.setProperty('max-width','none','important');
  qr.style.setProperty('margin','0','important');
  qr.style.setProperty('padding','12px','important');
  qr.style.setProperty('background','#ffffff','important');
  qr.style.setProperty('z-index','99999','important');
  qr.style.setProperty('transform','none','important');
  var wantLeft=(W-size)/2,wantTop=70;
  qr.style.setProperty('left',wantLeft+'px','important');
  qr.style.setProperty('top',wantTop+'px','important');
  // 祖先若是 fixed 的包含块，实测位置会偏移，按实测差值二次校正
  var mr=qr.getBoundingClientRect();
  qr.style.setProperty('left',(wantLeft+(wantLeft-mr.left))+'px','important');
  qr.style.setProperty('top',(wantTop+(wantTop-mr.top))+'px','important');
  qr.dataset.rumiQr=String(W);
  return 'qr';
}
var seed=null,seedArea=1e18;
var all=document.querySelectorAll('div,section,main,form,p,span');
for(var i=0;i<all.length;i++){var t=txt(all[i]);
  if(t.indexOf('扫码登录')>=0&&t.length<300){
    var r=all[i].getBoundingClientRect(),a=r.width*r.height;
    if(a>0&&a<seedArea){seed=all[i];seedArea=a;}}}
if(!seed){
  var sw=document.documentElement.scrollWidth;
  if(sw>W+8){document.body.style.setProperty('transform-origin','0 0','important');
    document.body.style.setProperty('transform','scale('+(W/sw)+')','important');}
  return 'page';}
var card=seed,node=seed.parentElement;
while(node&&node!==document.body){
  var nr=node.getBoundingClientRect();
  if(nr.width>=260&&nr.width<=680&&nr.height>=280&&nr.height<=980)card=node;
  if(nr.width>900)break;
  node=node.parentElement;}
var cr=card.getBoundingClientRect();
if(card.dataset.rumiFit===String(W)&&cr.left>=-2&&cr.right<=W+2&&cr.top>=-2){
  fitQr(card);return 'ok';}
var anc=card.parentElement;
while(anc&&anc!==document.documentElement){
  anc.style.setProperty('transform','none','important');
  anc.style.setProperty('filter','none','important');
  anc.style.setProperty('overflow','visible','important');
  anc=anc.parentElement;}
document.documentElement.style.setProperty('overflow','hidden','important');
document.body.style.setProperty('background','#ffffff','important');
document.body.style.setProperty('overflow','hidden','important');
var cw=card.offsetWidth||cr.width||360;
var s=Math.min(1,(W-20)/cw);
card.style.setProperty('position','fixed','important');
card.style.setProperty('left','50%','important');
card.style.setProperty('top','10px','important');
card.style.setProperty('margin','0','important');
card.style.setProperty('z-index','99999','important');
card.style.setProperty('background','#ffffff','important');
card.style.setProperty('transform-origin','top center','important');
card.style.setProperty('transform','translateX(-50%) scale('+s+')','important');
card.dataset.rumiFit=String(W);
fitQr(card);
return 'card';
}catch(e){return 'err';}})()
"""

/**
 * 喜马拉雅官方登录页：扫码在官方页面里完成，
 * 宿主不接触手机号/验证码/密码，点「完成」提取 Cookie 校验落盘。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun XimalayaLoginScreen(vm: AppViewModel, padding: PaddingValues) {
    val context = LocalContext.current
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // 官方页是桌面扫码登录页（无短信表单），必须整页缩放适配，
            // 否则横幅溢出、二维码被裁到屏外（v1.0.126 真机）
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.userAgentString =
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                    "Chrome/131.0.0.0 Safari/537.36"
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    // 整页缩放被桌面布局顶掉，注入 JS 把登录卡片居中缩放
                    view.evaluateJavascript(XIMALAYA_LOGIN_FIT_JS, null)
                }
            }
            webChromeClient = WebChromeClient()
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        }
    }
    LaunchedEffect(Unit) {
        // 扫码成功自动校验，不用手动点完成
        while (true) {
            kotlinx.coroutines.delay(2000)
            // 卡片/二维码异步渲染、过期刷新都会换 DOM，反复注入校正（幂等）
            webView.evaluateJavascript(XIMALAYA_LOGIN_FIT_JS, null)
            val c = CookieManager.getInstance()
                .getCookie("https://www.ximalaya.com/").orEmpty()
            if (c.contains("1&_token=") && !vm.ximalayaBusy) {
                vm.finishXimalayaLogin()
                break
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
            webView.stopLoading()
            webView.destroy()
        }
    }
    Column(Modifier.fillMaxSize().padding(padding).background(Palette.Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape)
                    .clickable { vm.goBack() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = Palette.Text,
                    modifier = Modifier.size(21.dp),
                )
            }
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "登录喜马拉雅",
                    fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Palette.Text,
                )
                Text(
                    "用喜马拉雅App扫码登录（可截图后从相册扫），登录态只存本机",
                    color = Palette.Muted, fontSize = 12.sp,
                )
            }
            Box(
                Modifier.clip(RoundedCornerShape(999.dp))
                    .background(Palette.Primary)
                    .clickable(enabled = !vm.ximalayaBusy) { vm.finishXimalayaLogin() }
                    .padding(horizontal = 20.dp, vertical = 9.dp),
            ) {
                Text(
                    if (vm.ximalayaBusy) "校验中" else "完成",
                    color = Palette.OnPrimary,
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        vm.ximalayaMessage?.let { msg ->
            Text(
                msg, color = Palette.Primary, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
            )
        }
        AndroidView(
            factory = {
                webView.loadUrl("https://passport.ximalaya.com/page/web/login")
                webView
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * 「我的」页喜马账号卡（照 XMPro 参考图：头像昵称UID + 关注/粉丝/订阅/收藏四计数）。
 * 未登录显示登录入口；订阅/收藏计数点进列表，关注/粉丝只展示。
 */
@Composable
fun XimalayaAccountCard(vm: AppViewModel) {
    val account = vm.ximalayaAccount
    LaunchedEffect(account.loggedIn) {
        if (account.loggedIn) vm.refreshXimalayaAccount()
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.HomeOutline, RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) {
        if (!account.loggedIn) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .background(Palette.HomeGoldSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "喜", color = Palette.HomeGoldText,
                        fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "喜马拉雅", fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold, color = Palette.Text,
                    )
                    Text(
                        "登录后同步订阅与收藏", fontSize = 12.sp, color = Palette.Muted,
                    )
                }
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(Palette.Primary)
                        .clickable { vm.screen = Screen.XimalayaLogin }
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                ) {
                    Text(
                        "登录", color = Palette.OnPrimary,
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp).clip(CircleShape)
                    .background(Palette.HomeGoldSoft),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    account.nickname.take(1).ifEmpty { "喜" },
                    color = Palette.HomeGoldText,
                    fontSize = 20.sp, fontWeight = FontWeight.Bold,
                )
                if (account.avatarUrl.isNotEmpty()) {
                    AsyncImage(
                        model = account.avatarUrl,
                        contentDescription = "喜马头像",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        account.nickname.ifEmpty { "喜马用户" },
                        fontSize = 17.sp, fontWeight = FontWeight.Bold,
                        color = Palette.Text, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Palette.HomeGoldSoft)
                            .border(1.dp, Palette.HomeGoldLight, RoundedCornerShape(999.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            "喜马账号", color = Palette.HomeGoldText,
                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text("UID ${account.uid}", fontSize = 12.sp, color = Palette.Muted)
            }
            Text(
                "退出", fontSize = 13.sp, color = Palette.Muted,
                modifier = Modifier.clip(RoundedCornerShape(999.dp))
                    .clickable { vm.logoutXimalaya() }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth()) {
            XimalayaCount(account.followingCount, "关注", Modifier.weight(1f), null)
            XimalayaCount(account.fansCount, "粉丝", Modifier.weight(1f), null)
            XimalayaCount(account.subscriptionCount, "订阅", Modifier.weight(1f)) {
                vm.openXimalayaList(0)
            }
            XimalayaCount(account.favoriteCount, "收藏", Modifier.weight(1f)) {
                vm.openXimalayaList(1)
            }
        }
    }
}

@Composable
private fun XimalayaCount(count: Int, label: String, modifier: Modifier, onClick: (() -> Unit)?) {
    Column(
        modifier.then(
            if (onClick != null) {
                Modifier.clip(RoundedCornerShape(12.dp)).clickable { onClick() }
                    .padding(vertical = 4.dp)
            } else {
                Modifier.padding(vertical = 4.dp)
            },
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "$count", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Palette.Text,
        )
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 12.sp, color = Palette.Muted)
    }
}

/** 订阅/收藏列表：点书进详情播放，长按/按钮取消订阅或收藏，触底加载更多 */
@Composable
fun XimalayaListScreen(vm: AppViewModel, padding: PaddingValues) {
    var confirmSub by remember { mutableStateOf<XimalayaSubscription?>(null) }
    var confirmFav by remember { mutableStateOf<XimalayaFavorite?>(null) }
    Column(Modifier.fillMaxSize().padding(padding).background(Palette.HomeBg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape)
                    .clickable { vm.goBack() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = Palette.Text,
                    modifier = Modifier.size(21.dp),
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                "喜马拉雅", fontSize = 18.sp,
                fontWeight = FontWeight.Bold, color = Palette.Text,
            )
            Spacer(Modifier.weight(1f))
            if (vm.ximalayaBusy) {
                CircularProgressIndicator(
                    Modifier.size(18.dp), color = Palette.Primary, strokeWidth = 2.dp,
                )
            }
        }
        Row(
            Modifier.padding(horizontal = 15.dp),
        ) {
            listOf("订阅", "收藏").forEachIndexed { index, label ->
                val active = vm.ximalayaListTab == index
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(if (active) Palette.HomeGoldSoft else Palette.Surface)
                        .border(
                            1.dp,
                            if (active) Palette.HomeGoldLight else Palette.HomeOutline,
                            RoundedCornerShape(999.dp),
                        )
                        .clickable {
                            if (!active) {
                                vm.ximalayaListTab = index
                                vm.loadXimalayaList(reset = true)
                            }
                        }
                        .padding(horizontal = 22.dp, vertical = 8.dp),
                ) {
                    Text(
                        label, fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) Palette.HomeGoldText else Palette.Muted,
                    )
                }
                Spacer(Modifier.width(10.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        if (vm.ximalayaListTab == 0) {
            if (vm.ximalayaSubscriptions.isEmpty() && !vm.ximalayaBusy) {
                XimalayaEmpty("还没有订阅")
            }
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 15.dp, end = 15.dp, bottom = UiTokens.BottomContentPadding,
                ),
            ) {
                items(vm.ximalayaSubscriptions, key = { it.albumId }) { sub ->
                    XimalayaRow(
                        coverUrl = sub.coverUrl,
                        title = sub.title,
                        subtitle = listOf(sub.narrator, sub.latestTrackTitle)
                            .filter { it.isNotBlank() }.joinToString(" · "),
                        badge = if (sub.unreadNum > 0) "${sub.unreadNum} 未听" else "",
                        actionLabel = "取消订阅",
                        onClick = {
                            vm.openXimalayaAlbum(
                                sub.albumId, sub.title, sub.narrator, sub.coverUrl, sub.intro,
                            )
                        },
                        onAction = { confirmSub = sub },
                    )
                    Spacer(Modifier.height(10.dp))
                }
                if (vm.ximalayaSubsHasMore) {
                    item { XimalayaLoadMore(vm) }
                }
            }
        } else {
            if (vm.ximalayaFavorites.isEmpty() && !vm.ximalayaBusy) {
                XimalayaEmpty("还没有收藏")
            }
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 15.dp, end = 15.dp, bottom = UiTokens.BottomContentPadding,
                ),
            ) {
                items(vm.ximalayaFavorites, key = { it.trackId }) { fav ->
                    XimalayaRow(
                        coverUrl = fav.coverUrl,
                        title = fav.title,
                        subtitle = listOf(
                            fav.albumTitle,
                            if (fav.durationSec > 0) fmtTime(fav.durationSec) else "",
                            if (fav.paid) "付费" else "",
                        ).filter { it.isNotBlank() }.joinToString(" · "),
                        badge = "",
                        actionLabel = "取消收藏",
                        onClick = {
                            vm.openXimalayaAlbum(
                                fav.albumId, fav.albumTitle.ifEmpty { fav.title },
                                fav.narrator, fav.coverUrl, "",
                            )
                        },
                        onAction = { confirmFav = fav },
                    )
                    Spacer(Modifier.height(10.dp))
                }
                if (vm.ximalayaFavsHasMore) {
                    item { XimalayaLoadMore(vm) }
                }
            }
        }
    }
    confirmSub?.let { sub ->
        XimalayaConfirm(
            text = "取消订阅《${sub.title}》？",
            onDismiss = { confirmSub = null },
            onConfirm = {
                confirmSub = null
                vm.unsubscribeXimalaya(sub)
            },
        )
    }
    confirmFav?.let { fav ->
        XimalayaConfirm(
            text = "取消收藏《${fav.title}》？",
            onDismiss = { confirmFav = null },
            onConfirm = {
                confirmFav = null
                vm.unfavoriteXimalaya(fav)
            },
        )
    }
}

@Composable
private fun XimalayaEmpty(text: String) {
    Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
        Text(text, fontSize = 14.sp, color = Palette.Muted)
    }
}

@Composable
private fun XimalayaLoadMore(vm: AppViewModel) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.HomeOutline, RoundedCornerShape(16.dp))
            .clickable(enabled = !vm.ximalayaBusy) { vm.loadXimalayaList(reset = false) }
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (vm.ximalayaBusy) "加载中…" else "加载更多",
            fontSize = 14.sp, color = Palette.HomeGoldText,
        )
    }
}

@Composable
private fun XimalayaRow(
    coverUrl: String,
    title: String,
    subtitle: String,
    badge: String,
    actionLabel: String,
    onClick: () -> Unit,
    onAction: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(Palette.Surface)
            .border(1.dp, Palette.HomeOutline, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))
                .background(Palette.HomeGoldSoft),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                title.take(1).ifEmpty { "喜" },
                color = Palette.HomeGoldText,
                fontSize = 18.sp, fontWeight = FontWeight.Bold,
            )
            if (coverUrl.isNotEmpty()) {
                AsyncImage(
                    model = coverUrl,
                    contentDescription = title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    color = Palette.Text, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (badge.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Palette.HomeGoldSoft)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(badge, fontSize = 11.sp, color = Palette.HomeGoldText)
                    }
                }
            }
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    subtitle, fontSize = 12.sp, color = Palette.Muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            actionLabel, fontSize = 12.sp, color = Palette.Muted,
            modifier = Modifier.clip(RoundedCornerShape(999.dp))
                .border(1.dp, Palette.HomeOutline, RoundedCornerShape(999.dp))
                .clickable { onAction() }
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun XimalayaConfirm(text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                .background(Palette.Surface)
                .padding(20.dp),
        ) {
            Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Palette.Text)
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.weight(1f))
                Text(
                    "再想想", fontSize = 14.sp, color = Palette.Muted,
                    modifier = Modifier.clip(RoundedCornerShape(999.dp))
                        .clickable { onDismiss() }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(999.dp))
                        .background(Palette.Primary)
                        .clickable { onConfirm() }
                        .padding(horizontal = 20.dp, vertical = 9.dp),
                ) {
                    Text(
                        "确定", color = Palette.OnPrimary,
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

/**
 * 作者（主播）页（2026-12-28 参考图）：头像/昵称/UID + 关注/粉丝/专辑
 * 三计数卡 + 专辑列表（封面/书名/集数·简介），点专辑进详情播放。
 * 接口不给个人简介，没有真数据不编造，故不显示简介行。
 */
@Composable
fun XimalayaAuthorScreen(vm: AppViewModel, padding: PaddingValues) {
    val author = vm.ximalayaAuthor
    Column(Modifier.fillMaxSize().padding(padding).background(Palette.HomeBg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(CircleShape).clickable { vm.goBack() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = Palette.Text,
                    modifier = Modifier.size(21.dp),
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                author?.nickname?.ifEmpty { "作者" } ?: "作者",
                fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.Text,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            vm.ximalayaAuthorLoading -> Box(
                Modifier.fillMaxSize(), contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = Palette.Primary, strokeWidth = 2.dp)
            }
            author == null -> XimalayaEmpty(vm.ximalayaAuthorError ?: "作者页拉取失败")
            else -> LazyColumn(
                contentPadding = PaddingValues(
                    start = 15.dp, end = 15.dp, bottom = UiTokens.BottomContentPadding,
                ),
            ) {
                item {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                            .background(Palette.Surface).padding(18.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (author.avatarUrl.isNotEmpty()) {
                                AsyncImage(
                                    model = author.avatarUrl,
                                    contentDescription = author.nickname,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(72.dp).clip(CircleShape),
                                )
                            } else {
                                Box(
                                    Modifier.size(72.dp).clip(CircleShape)
                                        .background(Palette.HomeGoldSoft),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        author.nickname.take(1).ifEmpty { "喜" },
                                        fontSize = 26.sp, fontWeight = FontWeight.Bold,
                                        color = Palette.HomeGoldText,
                                    )
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text(
                                    author.nickname.ifEmpty { "喜马拉雅主播" },
                                    fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                    color = Palette.Text, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "UID ${author.uid}",
                                    fontSize = 13.sp, color = Palette.Muted,
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(Palette.Surface2).padding(vertical = 14.dp),
                        ) {
                            AuthorCount(
                                io.github.aaa0820.audiobook.data.fmtXimalayaCount(
                                    author.followingCount,
                                ),
                                "关注", Modifier.weight(1f),
                            )
                            AuthorCount(
                                io.github.aaa0820.audiobook.data.fmtXimalayaCount(
                                    author.fansCount,
                                ),
                                "粉丝", Modifier.weight(1f),
                            )
                            AuthorCount(
                                io.github.aaa0820.audiobook.data.fmtXimalayaCount(
                                    author.albumCount,
                                ),
                                "专辑", Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.width(4.dp).height(16.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Palette.HomeGold),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "专辑", fontSize = 17.sp, fontWeight = FontWeight.Bold,
                            color = Palette.Text,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "共 ${author.albumCount} 张",
                            fontSize = 13.sp, color = Palette.Muted,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    if (author.albums.isEmpty()) XimalayaEmpty("还没有专辑")
                }
                items(author.albums, key = { it.albumId }) { album ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(Palette.Surface)
                            .clickable { vm.openAuthorAlbum(album) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AsyncImage(
                            model = album.coverUrl.ifEmpty { null },
                            contentDescription = album.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(64.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Palette.Surface2),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                album.title, fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold, color = Palette.Text,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                                lineHeight = 21.sp,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                listOf(
                                    if (album.chapterCount > 0) {
                                        "${album.chapterCount} 集"
                                    } else "",
                                    album.intro,
                                ).filter { it.isNotBlank() }.joinToString(" · "),
                                fontSize = 12.sp, color = Palette.Muted,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }
}

@Composable
private fun AuthorCount(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Palette.Text,
            maxLines = 1, softWrap = false,
        )
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 12.sp, color = Palette.Muted)
    }
}
