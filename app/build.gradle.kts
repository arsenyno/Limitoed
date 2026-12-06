plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.pixelclawd.overlay"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.pixelclawd.overlay"
        minSdk = 26
        targetSdk = 34
        versionCode = 9
        versionName = "0.5.1"
    }

    sourceSets {
        getByName("main") {
            assets.srcDirs("src/main/assets", "../../sprites", "../../anims", "../../phrases")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

tasks.register<Copy>("syncAppLogo") {
    val logoFile = file("../../sprites/logo/logo.png")
    if (logoFile.exists()) {
        from(logoFile)
        into("src/main/res/drawable")
        rename { "app_logo.png" }
    }
}

tasks.register<Copy>("syncAppSettingsIcon") {
    val icoFile = file("../../sprites/logo/settingsico.png")
    if (icoFile.exists()) {
        from(icoFile)
        into("src/main/res/drawable")
        rename { "settings_ico.png" }
    }
}

afterEvaluate {
    tasks.findByName("preBuild")?.dependsOn("syncAppLogo", "syncAppSettingsIcon")
}
dependencies {
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
}
