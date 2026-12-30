plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "studio.room211.diktat"
    compileSdk = 34

    defaultConfig {
        applicationId = "studio.room211.diktat"
        minSdk = 26
        targetSdk = 34
        versionCode = 137
        versionName = "1.125"
    }

    buildTypes {
        release {
            // Bez ovoga Material biblioteka nadme APK sa 0.8 na 6.4 MB.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Potpisuje se debug kljucem: aplikacija se ionako samo sideload-uje.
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

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    testImplementation("junit:junit:4.13.2")
    // Prava org.json implementacija: u JVM testovima je `android.jar`
    // samo prazan kalup koji vraca podrazumevane vrednosti, pa bi svaki
    // test nad JSON odgovorom tiho prolazio na praznom.
    testImplementation("org.json:json:20240303")
    // Okvir se u testu zaista rasporedi i nacrta (PilulaIzgledTest), bez telefona.
    testImplementation("org.robolectric:robolectric:4.13")
}
