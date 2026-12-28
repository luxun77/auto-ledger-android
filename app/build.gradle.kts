import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.bookkeeping.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bookkeeping.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 28
        versionName = "1.27"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // OCR 库带了 4 个 ABI 的原生库，只保留手机真正用到的两种，APK 体积减半
        // 临时要在电脑模拟器上预览界面时，用 -PemuAbi=x86_64 构建；不加参数时正式包不变
        val emuAbi = (project.findProperty("emuAbi") as String?)?.trim().orEmpty()
        ndk {
            abiFilters += if (emuAbi.isEmpty()) listOf("arm64-v8a", "armeabi-v7a") else listOf(emuAbi)
        }
    }

    signingConfigs {
        // 正式签名：密钥文件路径和密码放在项目外的 release-key/keystore.properties（不进版本库）
        val keystorePropsFile = rootProject.file("../release-key/keystore.properties")
        val keystoreProps = Properties().apply {
            if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
        }
        create("release") {
            if (keystorePropsFile.exists()) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
            // 同时启用 v1/v2/v3 签名：个别国产手机的安装器只认旧式签名，兼容性更稳
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    lint {
        // 发布前的代码检查（lint）要联网下载组件，这台机器网络不通会卡住 20 分钟；关掉它不影响 App 本身
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true   // 启用 BuildConfig.DEBUG 用于日志门控
    }
}

dependencies {
    // Compose & 核心
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    // Lifecycle / ViewModel
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    // Navigation Compose
    implementation(libs.androidx.navigation.compose)

    // Coroutines
    implementation(libs.kotlinx.coroutines.android)

    // Room 数据库
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Hilt 依赖注入
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    // DataStore
    implementation(libs.androidx.datastore.preferences)

    // Vico 图表
    implementation(libs.vico.compose.m3)

    // 离线 OCR（Tesseract，不依赖 Google Play 服务，不需要网络）
    // v1.12 起把 AAR 直接放进 app/libs：构建不再依赖 JitPack（那个仓库只发布这一个库，
    // 上游一旦改动或删除就再也构建不出来），也顺带锁死了这份原生库的字节。
    // 文件来自 com.github.adaptech-cz.Tesseract4Android:tesseract4android:4.7.0（非 OpenMP 版）。
    implementation(files("libs/tesseract4android-4.7.0.aar"))

    // 测试
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
