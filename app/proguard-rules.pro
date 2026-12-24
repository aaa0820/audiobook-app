# QuickJS JNI 入口不要混淆
-keep class com.dokar.quickjs.** { *; }
# Media3 / OkHttp 自带 consumer rules，这里只留项目特有项
-keep class io.github.aaa0820.audiobook.source.** { *; }
