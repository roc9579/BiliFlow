import java.util.Properties

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "io.github.roc9579.biliflow"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.roc9579.biliflow"
        minSdk = 26
        targetSdk = 36
        versionCode = 65
        versionName = "0.36.0"
    }

    // 发布签名密钥优先从 local.properties 读取（本机开发构建与 CI 同签名，该文件不入库）；
    // GitHub Actions 从仓库 Secrets 写入环境变量（BILIFLOW_KEYSTORE_*）注入，密钥不入库。
    // 两者都未配置时行为不变（release 保持未签名，debug 用默认调试签名）。
    signingConfigs {
        create("release") {
            val localProps = Properties().apply {
                val f = rootProject.file("local.properties")
                if (f.exists()) f.inputStream().use { load(it) }
            }
            val keystorePath = localProps.getProperty("biliflow.storeFile")
                ?: System.getenv("BILIFLOW_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank() && file(keystorePath).exists()) {
                val storePass = localProps.getProperty("biliflow.storePassword")
                    ?: System.getenv("BILIFLOW_KEYSTORE_PASSWORD")
                storeFile = file(keystorePath)
                storePassword = storePass
                keyAlias = localProps.getProperty("biliflow.keyAlias")
                    ?: System.getenv("BILIFLOW_KEY_ALIAS")
                keyPassword = localProps.getProperty("biliflow.keyPassword")
                    ?: System.getenv("BILIFLOW_KEY_PASSWORD") ?: storePass
            }
        }
    }

    buildTypes {
        release {
            // P1-7：R8 代码压缩 + 资源压缩，减少首屏 DEX 加载 / 解释执行与 APK 体积
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val localProps = Properties().apply {
                val f = rootProject.file("local.properties")
                if (f.exists()) f.inputStream().use { load(it) }
            }
            val keystorePath = localProps.getProperty("biliflow.storeFile")
                ?: System.getenv("BILIFLOW_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank() && file(keystorePath).exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        // S-1：Macrobenchmark 采集变体——与 release 完全相同（R8 / 签名 / 资源压缩），
        // 供 :benchmark connectedBenchmarkAndroidTest 安装生产配置的 app 采集 Baseline Profile
        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    buildFeatures {
        compose = true
        // 关于页直接读取 BuildConfig.VERSION_NAME，避免软件内显示版本与 versionName 漂移
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.16.0")
    // P1-7：发布安装时应用 Baseline Profile（首屏 / 首滑 AOT 编译，避免首次动画靠 JIT）
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    // 播放器 CDN 数据源走 OkHttp：与 API 客户端共享连接池，预连接（DNS+TCP+TLS）可被播放器复用
    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // 仅用于把官方扫码登录下发的 URL 编码成本地二维码，不联网、不传输任何内容
    implementation("com.google.zxing:core:3.5.3")
    implementation("io.coil-kt.coil3:coil-compose:3.1.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.1.0")
    implementation("io.insert-koin:koin-androidx-compose:4.1.1")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    testImplementation("junit:junit:4.13.2")
    implementation("dev.chrisbanes.haze:haze:1.6.4")
    implementation("com.airbnb.android:lottie-compose:6.6.10")
}
