package io.github.aaa0820.audiobook.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * 源网页登录（x-rumi P2）：WebView 打开源声明的 login.url，
 * 用户在站点页面自行登录（宿主不接触密码），点「完成」后
 * ViewModel 从 CookieManager 按 cookieDomains 提取 Cookie 落盘回填。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SourceLoginScreen(vm: AppViewModel, padding: PaddingValues) {
    val source = vm.loginSourceKey?.let { vm.sourceByKey(it) }
    val login = source?.module?.login
    val context = LocalContext.current
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // 登录页只该访问网络：关文件/content 访问，防源声明或页面
            // 跳转到 file://、content:// 读本地文件
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            settings.allowUniversalAccessFromFileURLs = false
            settings.userAgentString =
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                    "Chrome/131.0.0.0 Mobile Safari/537.36"
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: android.webkit.WebResourceRequest,
                ): Boolean {
                    val scheme = request.url.scheme?.lowercase()
                    // 只放行 http/https；intent/file/javascript 等一律拦
                    return scheme != "http" && scheme != "https"
                }
            }
            webChromeClient = WebChromeClient()
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
            webView.stopLoading()
            webView.destroy()
        }
    }
    // 吃导航栏 inset：WebView 底部登录按钮不被手势条/三键导航遮住
    Column(
        Modifier.fillMaxSize().padding(padding).background(Palette.Bg)
            .navigationBarsPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(999.dp))
                    .clickable { vm.goBack() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    modifier = Modifier.size(21.dp),
                )
            }
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "登录${source?.name ?: ""}",
                    fontSize = 17.sp, fontWeight = FontWeight.Bold,
                )
                login?.description?.let {
                    Text(it, color = Palette.Muted, fontSize = 12.sp)
                }
            }
            login?.alternateUrl?.let { alternate ->
                Text(
                    "电脑版",
                    color = Palette.Muted, fontSize = 13.sp,
                    modifier = Modifier.clickable {
                        if (isWebLoginUrl(alternate)) webView.loadUrl(alternate)
                    }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
            Box(
                Modifier.clip(RoundedCornerShape(999.dp))
                    .background(Palette.Primary)
                    .clickable { vm.finishSourceLogin() }
                    .padding(horizontal = 20.dp, vertical = 9.dp),
            ) {
                Text(
                    "完成", color = Palette.OnPrimary,
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        vm.loginMessage?.let { msg ->
            Text(
                msg, color = Palette.PrimaryText, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
            )
        }
        if (login == null) {
            Text(
                "这个源没有声明登录",
                color = Palette.Muted, fontSize = 13.sp,
                modifier = Modifier.padding(18.dp),
            )
        } else {
            AndroidView(
                factory = {
                    // 源声明的登录地址只认 http/https，file/intent 等不加载
                    if (isWebLoginUrl(login.url)) webView.loadUrl(login.url)
                    webView
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(0.dp))
    }
}

/** 登录页只加载 http/https 地址（源声明的 login.url/alternateUrl 校验） */
internal fun isWebLoginUrl(url: String): Boolean {
    val clean = url.trim().lowercase()
    return clean.startsWith("https://") || clean.startsWith("http://")
}
