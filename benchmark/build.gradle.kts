plugins {
    id("com.android.test")
    id("org.jetbrains.kotlin.android")
}

// S-1（ROADMAP 支线）：Macrobenchmark module——用 BaselineProfileRule 在真机采集方法级
// Baseline Profile，替换手工维护的 baseline-prof.txt。产物在
// benchmark/build/outputs/connected_android_test_additional_output/**/baseline-prof.txt，
// 由脚本合并进 app/src/main/baseline-prof.txt 后随 release 构建生效（profileinstaller 安装）。

android {
    namespace = "io.github.roc9579.biliflow.benchmark"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // 与 app 的 release 变体对应：对 R8 混淆后的生产构建采集（profile 规则与线上代码一一对应）
    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true

    buildTypes {
        // benchmark 用 release（app 的 release 不可 debuggable，Macrobenchmark 强制要求）
        create("benchmark") {
            isDebuggable = false
            // 测试 APK 也要签名才能装机（isDebuggable=false 时 AGP 不再自动用 debug 密钥）
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
}

dependencies {
    implementation("androidx.benchmark:benchmark-macro-junit4:1.4.1")
    implementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.test:runner:1.6.2")
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
