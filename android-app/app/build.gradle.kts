plugins {
    id("com.android.application")
}

// Signing comes from GitHub secrets (see .github/workflows/android-app.yml); a local build without them is unsigned.
val keystoreFile = System.getenv("WIKI_KEYSTORE_FILE")

android {
    namespace = "dev.servergear.wiki"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.servergear.wiki"
        minSdk = 24
        targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = System.getenv("WIKI_VERSION_NAME") ?: "1.0"
    }

    signingConfigs {
        if (keystoreFile != null) {
            create("release") {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("WIKI_KEYSTORE_PASSWORD")
                keyAlias = "wiki"
                keyPassword = System.getenv("WIKI_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystoreFile != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
