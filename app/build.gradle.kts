import java.time.Duration
import java.io.File
import java.util.Base64
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// 签名：CI 从 secrets 解出 release.p12 + keystore.properties（同 Yomari/精排做法）；
// 本地无 keystore.properties 时 release 不签名配置，debug 照常跑。
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}

android {
    namespace = "io.github.aaa0820.audiobook"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.aaa0820.audiobook"
        minSdk = 23
        targetSdk = 35
        // 静态版本占位；CI 按 run_number 递增覆盖（1.0.<run> / 1000000+run，同 Yomari）
        versionCode = 1000001
        versionName = "1.0.1"
        // 只打 arm64（用户手机即 arm64，包小、构建快）
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        if (keystorePropsFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePropsFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
    buildFeatures { compose = true }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Robolectric 运行时拉 android-all 走 repo1 直连，
                // 默认中央仓域名 CI 上偶发拉取失败整批红
                it.systemProperty(
                    "robolectric.dependency.repo.url",
                    "https://repo1.maven.org/maven2",
                )
                // 单测整批超时兜底：挂住时快速红并出注解，不占满 CI
                it.timeout.set(Duration.ofMinutes(10))
            }
        }
    }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
        // 封面超分 libcover_sr.so 原始 5.1MB，legacy packaging 让 .so 在
        // APK 内 deflate 压缩（约 2.5MB），安装时解出；控总包体积在约 7.5MB
        jniLibs { useLegacyPackaging = true }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // 播放：Media3 ExoPlayer + MediaSessionService（后台/锁屏/通知控制）
    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")

    // 网络与图片
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // 封面动态取色：Coil 位图 + 自研按面积权重取色（不用 Palette vibrant 优先，
    // 小面积高饱和印章会抢主色，2026-12-26 白封面取成红后改）

    // 本地存储：Room 存书架/进度/源，DataStore 存设置
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // 底栏磨砂：Haze 1.5.1（与 Compose BOM 2024.12 的 ui 1.7 对齐；2.x 需更高 compileSdk，
    // 升级 Compose 时再跟）。Android 12L(API 32)+ 真模糊，API 32 以下自动回退半透明 scrim，不崩。
    implementation("dev.chrisbanes.haze:haze:1.5.1")

    // 源 JS 引擎：QuickJS（Dokar3/quickjs-kt，维护中；第二阶段接沙箱运行时）
    implementation("io.github.dokar3:quickjs-kt-android:1.1.4")

    testImplementation("junit:junit:4.13.2")
    // 详情页渲染回归（点书闪退：负 padding）：Robolectric 真组合 DetailContent
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("org.json:json:20240303")
}

// 封面超分预编译二进制（libcover_sr.so 5.3MB + 模型 .bin 1.25MB）以 base64
// 文本入仓（快照推送不支持二进制、单次请求体上限约数 MB，.so 的 b64 切 4 片），
// 构建前拼接解码回 jniLibs/assets 生成物。生成物已加 .gitignore；
// 本地已有二进制时解码覆盖同内容，不报错。
val decodePrebuiltBinaries by tasks.registering {
    val base = layout.projectDirectory.asFile
    val pairs: List<Pair<List<File>, File>> = listOf(
        listOf("00", "01", "02", "03").map {
            File(base, "src/main/cpp/prebuilt/libcover_sr.so.b64.$it")
        } to File(base, "src/main/jniLibs/arm64-v8a/libcover_sr.so"),
        listOf(File(base, "src/main/cpp/prebuilt/realesr-animevideov3-x3.bin.b64")) to
            File(base, "src/main/assets/models/realesr-animevideov3-x3.bin"),
    )
    inputs.files(pairs.flatMap { it.first })
    outputs.files(pairs.map { it.second })
    doLast {
        pairs.forEach { (srcFiles, dstFile) ->
            if (srcFiles.all { it.exists() }) {
                dstFile.parentFile.mkdirs()
                val text = srcFiles.joinToString("") { it.readText() }
                val decoded = Base64.getMimeDecoder()
                    .decode(text.replace("\\s".toRegex(), ""))
                dstFile.writeBytes(decoded)
            }
        }
    }
}
tasks.configureEach {
    if (name != "decodePrebuiltBinaries" && (
            name == "preBuild" ||
                name.contains("JniLib") ||
                name.contains("NativeLib") ||
                name.contains("Assets") ||
                name.contains("UnitTest")
            )
    ) {
        dependsOn(decodePrebuiltBinaries)
    }
}
