import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Ключ подписи лежит вне проекта: без него нельзя выпустить обновление установленного приложения.
val signing = Properties().apply {
    val file = rootDir.resolveSibling("deal-android-signing/keystore.properties")
    if (file.exists()) file.inputStream().use(::load)
}

// -PcoreInRelease: проверки ядра идут на сжатой сборке, как в готовом APK.
val coreInRelease = hasProperty("coreInRelease")

android {
    testBuildType = if (coreInRelease) "measure" else "debug"
    namespace = "com.dealands.connect"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.dealands.connect"
        minSdk = 23
        // Новее 35 не заявляем, пока приложение не проверено на Android 16 и 17.
        targetSdk = 35
        versionCode = 3
        versionName = "1.2"
        // Версию ядра сверяет CoreTest: запускать ядро ради одной строки на экране незачем.
        buildConfigField("String", "XRAY_VERSION", "\"26.12.22\"")
        buildConfigField("int", "CORE_API", "3")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // arm64 — современные телефоны, armeabi-v7a — старые. Процессоры x86 в телефонах больше не встречаются.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = rootDir.resolveSibling("deal-android-signing/" + signing.getProperty("file"))
            storePassword = signing.getProperty("password")
            keyAlias = signing.getProperty("alias")
            keyPassword = signing.getProperty("password")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
            buildConfigField("boolean", "SAMPLES", "false")
        }
        debug { buildConfigField("boolean", "SAMPLES", "true") }
        // Та же сжатая сборка, но с придуманной подпиской: на ней измеряем скорость и память.
        create("measure") {
            initWith(getByName("release"))
            applicationIdSuffix = ".measure"
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("boolean", "SAMPLES", "true")
            matchingFallbacks += "release"
            if (coreInRelease) { proguardFile("proguard-tests.pro"); testProguardFile("proguard-tests.pro") }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        // Ядро внутри APK сжато: файл втрое меньше.
        jniLibs.useLegacyPackaging = true
        resources.excludes += listOf("META-INF/*.version", "META-INF/*.kotlin_module", "kotlin/**", "DebugProbesKt.bin", "/META-INF/{AL2.0,LGPL2.1}")
    }
    dependenciesInfo { includeInApk = false }
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    implementation(files("libs/libXray.aar"))
    // Последняя ветка Compose, которая работает на Android 6: версии 1.13 нужен уже Android 7.
    implementation("androidx.compose.foundation:foundation:1.12.1")
    implementation("androidx.compose.animation:animation:1.12.1")
    implementation("androidx.activity:activity-compose:1.13.1")

    // Где у складного телефона сгиб и как он сейчас сложен.
    implementation("androidx.window:window:1.5.0")
    // QR-коды: показать и считать.
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
