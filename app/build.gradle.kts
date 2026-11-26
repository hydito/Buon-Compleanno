plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "it.auguri.buoncompleanno"
    compileSdk = 35

    defaultConfig {
        applicationId = "it.auguri.buoncompleanno"
        minSdk = 24
        targetSdk = 35
        versionCode = 2
        versionName = "1.1"

        manifestPlaceholders["admobAppId"] = providers.gradleProperty("ADMOB_APP_ID").get()
        resValue("string", "admob_banner_id", providers.gradleProperty("ADMOB_BANNER_ID").get())
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Firma con la chiave di debug così l'APK di release è installabile subito.
            signingConfig = signingConfigs.getByName("debug")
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

dependencies {
    implementation("com.google.android.gms:play-services-ads:25.5.0")
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")
    testImplementation("junit:junit:4.13.2")
}

android.testOptions.unitTests.isIncludeAndroidResources = true
dependencies {
    testImplementation("org.robolectric:robolectric:4.14.1")
}
tasks.withType<Test>().configureEach {
    systemProperty("renderDir", layout.buildDirectory.dir("render").get().asFile.absolutePath)
    maxHeapSize = "2g"
}
configurations.configureEach {
    resolutionStrategy.force("org.robolectric:nativeruntime-dist-compat:1.0.15")
}
