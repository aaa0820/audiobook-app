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
    testOptions { unitTests { isIncludeAndroidResources = true } }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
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
    // 封面动态取色：详情/播放器背景随封面主色（Coil 位图 + Palette）
    implementation("androidx.palette:palette-ktx:1.0.0")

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
