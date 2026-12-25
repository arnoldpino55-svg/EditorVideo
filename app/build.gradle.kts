plugins { id("com.android.application") }

android {
    namespace = "dev.arnold.editorvideo"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "dev.arnold.editorvideo"
        minSdk = 29
        targetSdk = 34
        versionCode = 4
        versionName = "1.1-estab-track"
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        jniLibs { pickFirsts += "**/libc++_shared.so" }
    }
    buildTypes {
        getByName("release") { isMinifyEnabled = false }
    }
}

dependencies {
    val media3 = "1.4.1"
    implementation("androidx.media3:media3-transformer:" + media3)
    implementation("androidx.media3:media3-effect:" + media3)
    implementation("androidx.media3:media3-common:" + media3)
    implementation("androidx.media3:media3-exoplayer:" + media3)
    implementation("androidx.media3:media3-ui:" + media3)
    implementation("org.opencv:opencv:4.10.0")

    // ML Kit: Traducción offline JP/EN -> ES, detección de idioma y OCR en pantalla (unbundled via Play Services)
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.mlkit:language-id:17.0.6")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition-japanese:16.0.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
