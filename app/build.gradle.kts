import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.mobulum.evchargers"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.mobulum.evchargers"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "1.0.2"

        buildConfigField("String", "APP_VERSION", "\"1.0.2\"")
        buildConfigField("String", "DEFAULT_MANIFEST_URL", "\"https://chargers.mobulum.com/mobile/manifest.json\"")
        buildConfigField("String", "DEFAULT_LIVE_STATUS_URL", "\"https://api.chargers.mobulum.com\"")
        buildConfigField("String", "DEFAULT_MAP_STYLE_URL", "\"https://tiles.openfreemap.org/styles/liberty\"")
    }

    val keystorePropsFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties().apply {
        if (keystorePropsFile.exists()) {
            keystorePropsFile.inputStream().use { load(it) }
        }
    }
    val hasKeystoreProps = keystorePropsFile.exists() &&
        !keystoreProps.getProperty("storeFile").isNullOrBlank() &&
        !keystoreProps.getProperty("storePassword").isNullOrBlank() &&
        !keystoreProps.getProperty("keyAlias").isNullOrBlank() &&
        !keystoreProps.getProperty("keyPassword").isNullOrBlank()

    signingConfigs {
        create("release") {
            if (hasKeystoreProps) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasKeystoreProps) {
                signingConfig = signingConfigs.getByName("release")
            }
            manifestPlaceholders["appName"] = "@string/app_name"
        }
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["appName"] = "EV Chargers (Debug)"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)

    implementation(libs.maplibre.android.sdk)

    implementation(libs.androidx.car.app)
    implementation(libs.androidx.car.app.projected)

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.org.json)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.androidx.car.app.testing)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.robolectric)
}
