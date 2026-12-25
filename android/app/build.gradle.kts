import java.util.Properties

plugins { id("com.android.application") }

val signing = providers.environmentVariable("TEUMTEUM_SIGNING").orNull?.let(::file)?.takeIf { it.exists() }

android {
    namespace = "app.teumteum"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.teumteum"
        minSdk = 29
        targetSdk = 36
        versionCode = 8
        versionName = "1.1.1"
        buildConfigField("String", "TIPS_URL",
            "\"https://raw.githubusercontent.com/hyeonseokyun1105-stack/teumteum/main/data/tips.json\"")
    }
    buildFeatures { buildConfig = true }
    androidResources { localeFilters += "ko" }
    signingConfigs {
        if (signing != null) create("release") {
            val p = Properties().apply { signing.inputStream().use(::load) }
            storeFile = file(p.getProperty("storeFile"))
            storePassword = p.getProperty("password")
            keyAlias = p.getProperty("alias")
            keyPassword = p.getProperty("password")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // 저장소의 data/tips.json을 앱에 함께 넣어, 처음 켤 때 인터넷이 없어도 팁이 나오게 한다.
    sourceSets["main"].assets.srcDir("../../data")
    testOptions.unitTests.isIncludeAndroidResources = true
    testOptions.unitTests.all {
        it.maxHeapSize = "1400m"
        it.systemProperty("robolectric.graphicsMode", "NATIVE")
        it.systemProperty("shots", System.getenv("TEUMTEUM_SHOTS") ?: "")
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
