# QuickJS JNI 入口不要混淆
-keep class com.dokar.quickjs.** { *; }
# Media3 / OkHttp 自带 consumer rules，这里只留项目特有项
-keep class io.github.aaa0820.audiobook.source.** { *; }
# 封面超分 JNI 入口不要混淆（native 方法名按类名绑定）
-keep class io.github.aaa0820.audiobook.ui.CoverSuperRes { *; }
