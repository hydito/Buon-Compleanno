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
        versionCode = 1
        versionName = "1.0"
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
