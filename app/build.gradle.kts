import java.util.Properties

plugins {
    id("com.android.application")
}

val museGadgetSdkVersion = "v0.5.0"

// 自宅LANのアドレス等、公開したくない設定値は local.properties（gitignore済み）に置き、
// BuildConfig 経由でアプリへ渡す。例: hems.baseUrl=http://192.168.x.x:5000
val localProps = Properties()
val localPropsFile = rootProject.file("local.properties")
if (localPropsFile.exists()) {
    localPropsFile.inputStream().use { localProps.load(it) }
}
val hemsBaseUrl = localProps.getProperty("hems.baseUrl") ?: "http://192.168.1.1:5000"
// Gemini Live試作用。無料枠のキーだけを入れる（課金プロジェクトのキーは入れない）
val geminiApiKey = localProps.getProperty("gemini.apiKey") ?: ""
// REGZAテレビ操作用。PIN登録で発行された認証情報を local.properties に置く
val regzaHost = localProps.getProperty("regza.host") ?: ""
val regzaUsername = localProps.getProperty("regza.username") ?: ""
val regzaPassword = localProps.getProperty("regza.password") ?: ""

android {
    namespace = "jp.nuits.echomuse"
    compileSdk = 35

    defaultConfig {
        applicationId = "jp.nuits.echomuse"
        minSdk = 30
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "MUSE_GADGET_SDK_VERSION", "\"$museGadgetSdkVersion\"")
        buildConfigField("String", "HEMS_BASE_URL", "\"$hemsBaseUrl\"")
        buildConfigField("String", "GEMINI_API_KEY", "\"$geminiApiKey\"")
        buildConfigField("String", "REGZA_HOST", "\"$regzaHost\"")
        buildConfigField("String", "REGZA_USERNAME", "\"$regzaUsername\"")
        buildConfigField("String", "REGZA_PASSWORD", "\"$regzaPassword\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.github.nuitsjp.muse-gadget-android:media-rtc:$museGadgetSdkVersion")
    implementation("com.github.nuitsjp.muse-gadget-android:wakeword:$museGadgetSdkVersion")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
