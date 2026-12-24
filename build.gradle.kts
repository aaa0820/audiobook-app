// 顶层构建文件：插件版本在此统一声明，app 模块只 apply。
// 版本线参考精排阅读器（AGP 8.7.2 / compileSdk 35）与 Yomari CI。
plugins {
    id("com.android.application") version "8.7.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
    id("com.google.devtools.ksp") version "2.0.21-1.0.28" apply false
}
