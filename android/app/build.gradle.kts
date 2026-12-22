import java.io.File

/** Dòng đầu tiên không phải chú thích trong .secrets/gemini-key.txt (pattern của vbook). */
fun readSecretKey(): String {
    val f = File(rootProject.projectDir, ".secrets/gemini-key.txt")
    if (!f.exists()) return ""
    return f.readLines()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
        .orEmpty()
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    id("kotlin-kapt")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.jossephus.chuchu"
    compileSdk {
        version = release(36)
    }

    kapt {
        arguments {
            arg("room.schemaLocation", "$projectDir/schemas")
            arg("room.incremental", "true")
        }
    }

    defaultConfig {
        applicationId = "com.jossephus.chuchu"
        minSdk = 24
        targetSdk = 36

        // kohi versioning: keep in step with the delivered APK name
        // (kohi-v<major>.<minor>.<patch>.apk). CI truyền VERSION_* qua input
        // của build-debug-apk.yml; default dưới đây chỉ cho build tay, phải
        // được nâng cùng phiên bản phát hành (23/8: từng quên -> versionCode
        // tụt về 1.23.13 và máy từ chối cài vì downgrade).
        val major = (System.getenv("VERSION_MAJOR")?.toIntOrNull() ?: 1)
        val minor = (System.getenv("VERSION_MINOR")?.toIntOrNull() ?: 50)
        val patch = (System.getenv("VERSION_PATCH")?.toIntOrNull() ?: 0)
        // versionCode must never go backwards: Android refuses to install a
        // lower code over an existing build.
        // 21/10: base phải là major*100_000 + minor*1_000 + patch, rồi *1000.
        // Công thức cũ (major*10_000 + minor*100 + patch) thiếu một bậc: 1.62.129
        // thành 16.329.000, thấp hơn 1.62.111 (162.111.000) từng cài trên máy.
        val releaseBase = major * 100_000 + minor * 1_000 + patch
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: (releaseBase * 1_000)
        // VERSION_NAME rỗng (input CI bỏ trống) phải rơi về tên tự tính — getenv trả ""
        // chứ không phải null nên phải lọc isNotBlank, không thì versionName thành rỗng.
        versionName = System.getenv("VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "$major.$minor.$patch"

        System.getenv("ANDROID_ABI_FILTERS")
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.takeIf { it.isNotEmpty() }
            ?.let { filters ->
                ndk {
                    abiFilters += filters
                }
            }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Khoá Gemini nhét sẵn vào APK (như vbook, 27/9): đọc
        // .secrets/gemini-key.txt lúc build — thư mục đã gitignore nên khoá
        // KHÔNG vào git; CI ghi file này từ GitHub secret GEMINI_KEY. Không có
        // file thì rỗng, app vẫn dán tay được trong Settings.
        buildConfigField(
            "String",
            "GEMINI_KEY",
            "\"${readSecretKey().replace("\\", "\\\\").replace("\"", "\\\"")}\"",
        )
    }

    signingConfigs {
        create("release") {
            val keystoreFile = file("key.jks")
            val keystorePassword = System.getenv("KEYSTORE_PASSWORD")
            val keyAliasEnv = System.getenv("KEY_ALIAS")
            val keyPasswordEnv = System.getenv("KEY_PASSWORD")

            if (keystorePassword != null && keyAliasEnv != null && keyPasswordEnv != null && keystoreFile.exists()) {
                storeFile = keystoreFile
                storePassword = keystorePassword
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
            } else {
                // Personal-fork fallback: no release secrets on CI, so sign
                // release builds with the committed fixed debug keystore —
                // same signature as the debug builds, so either installs
                // over the other.
                storeFile = file("debug.keystore")
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        debug {
            // Fixed debug keystore committed to the repo: CI runners are
            // ephemeral and would otherwise mint a fresh auto-generated
            // debug key per run, making every sideloaded build a
            // signature-mismatch reinstall. Standard Android debug
            // credentials — this key signs nothing distributable.
            signingConfig = signingConfigs.create("fixedDebug") {
                storeFile = file("debug.keystore")
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
    // Robolectric cần tài nguyên Android thật (theme, string, drawable) để dựng
    // môi trường — thiếu cờ này thì mọi test render UI đều ném ResourcesNotFound.
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // 27/10: heap mặc định 512MB không đủ cho test render toàn màn (UiAuditRender
            // chụp bitmap ~2000px) — GC quay vòng và test treo. 1,5G vẫn trong ngân sách
            // RAM chung của máy (xem /home/a/CLAUDE.md).
            all { it.maxHeapSize = "1536m" }
        }
    }
}

dependencies {
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    kapt(libs.room.compiler)
    implementation(libs.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.biometric:biometric:1.2.0-alpha05")
    implementation("androidx.fragment:fragment-ktx:1.8.2")
    // FCM: wakeup khi process chết; notification/bubble vẫn do kohi dựng.
    implementation("com.google.firebase:firebase-messaging:24.1.2")
    testImplementation(libs.junit)
    // org.json cua Android chi la stub trong unit test (moi ham nem
    // "not mocked"). Them ban that de test parser hang doi chay duoc tren JVM.
    testImplementation("org.json:json:20240303")
    // 26/10: render UI THẬT ra PNG trong unit test, không cần máy. Prototype HTML
    // không trả lời được "Compose sẽ vẽ cái này thành gì" — chỉ Compose mới biết.
    // Robolectric dựng môi trường Android trên JVM, ui-test-junit4 cho phép
    // captureToImage(), rồi ghi PNG vào build/reports/ui/.
    testImplementation("org.robolectric:robolectric:4.17")
    // Robolectric 4.17 keo bcprov 1.85 nhung may offline chi co 1.86 — ep len ban
    // co san thay vi bo test render (khong co mang de tai 1.85).
    testImplementation("org.bouncycastle:bcprov-jdk18on:1.86")
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation(libs.androidx.junit)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material.icons.core)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
