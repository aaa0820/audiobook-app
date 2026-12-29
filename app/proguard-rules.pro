# QuickJS JNI 入口不要混淆
-keep class com.dokar.quickjs.** { *; }
# Media3 / OkHttp 自带 consumer rules，这里只留项目特有项。
# source 包无反射/按名序列化，原 -keep source.** 过宽（整包不混淆
# 不裁剪）；只 keepnames 两个入口类名供 CI dex 引用完整性检查，
# 其余类正常混淆裁剪。
-keepnames class io.github.aaa0820.audiobook.source.QuickJsSourceEngine
-keepnames class io.github.aaa0820.audiobook.source.DeclarativeInterpreter
# 封面超分 JNI 入口不要混淆（native 方法名按类名绑定）
-keep class io.github.aaa0820.audiobook.ui.CoverSuperRes { *; }
