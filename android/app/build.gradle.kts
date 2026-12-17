import java.util.Properties

plugins {
    id("com.android.application")
    // Kotlin est intégré à AGP 9 ; seul le compilateur Compose est ajouté.
    id("org.jetbrains.kotlin.plugin.compose")
}

// Signature release : keystore.properties (local) ou variables d'environnement (CI).
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    keystoreProps.getProperty(key) ?: System.getenv(env)

android {
    namespace = "com.nothing.browse"
    // GeckoView 161 exige l'API 37.2 (AAR metadata).
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.nothing.browse"
        minSdk = 26
        targetSdk = 36
        // En CI : versionCode = numéro de build, versionName = 1.0.<numéro> (voir build.yml).
        versionCode = (System.getenv("NB_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("NB_VERSION_NAME") ?: "1.0.0-dev"
        buildConfigField("String", "GITHUB_REPO", "\"nabeiroriviereadriano-design/Nothing-Browse\"")
        // Téléphones récents uniquement : divise la taille de l'APK par ~3.
        // (-Pabis=x86_64 pour les tests sur émulateur en CI)
        val abis = (project.findProperty("abis") as String?)?.split(",") ?: listOf("arm64-v8a")
        ndk { abiFilters += abis }
    }

    signingConfigs {
        create("dev") {
            storeFile = file("signing/dev.keystore")
            storePassword = "nothingbrowse"
            keyAlias = "nothingbrowse"
            keyPassword = "nothingbrowse"
        }
        create("release") {
            val store = signingValue("storeFile", "NB_KEYSTORE")
            if (store != null) {
                storeFile = file(store)
                storePassword = signingValue("storePassword", "NB_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "NB_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "NB_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8 désactivé : GeckoView et yt-dlp chargent des classes par réflexion/JNI.
            isMinifyEnabled = false
            isShrinkResources = false
            // Sans clé personnelle : clé de développement fixe du dépôt, pour que chaque
            // version s'installe par-dessus la précédente (même signature).
            signingConfig = if (signingValue("storeFile", "NB_KEYSTORE") != null)
                signingConfigs.getByName("release") else signingConfigs.getByName("dev")
        }
        debug {
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("dev")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    packaging {
        // Python, ffmpeg et QuickJS (yt-dlp) sont exécutés depuis nativeLibraryDir :
        // les .so doivent être extraits à l'installation.
        jniLibs { useLegacyPackaging = true }
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/*.kotlin_module",
            )
        }
    }
}

dependencies {
    // Moteur web : GeckoView (Firefox 161), extensions WebExtension incluses.
    implementation("org.mozilla.geckoview:geckoview:161.0.20261130185826")

    // yt-dlp + Python + QuickJS + ffmpeg embarqués.
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")

    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    // Espace secret : empreinte digitale (BiometricPrompt exige une FragmentActivity).
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.9.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Lecteur de la galerie : sous-titres, vitesse de lecture, reprise.
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
}
