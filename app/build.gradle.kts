plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val aetherJniLibs = layout.buildDirectory.dir("generated/aether/jniLibs")
val includeAetherNative = providers.gradleProperty("includeAetherNative")
    .map(String::toBoolean)
    .orElse(true)
val buildAetherNative by tasks.registering(Exec::class) {
    inputs.dir(rootProject.file("engine/aether-android"))
    inputs.dir(rootProject.file("third_party/aether-upstream"))
    outputs.file(aetherJniLibs.map { it.file("arm64-v8a/libdevcop_aether_android.so") })
    onlyIf { includeAetherNative.get() }
    workingDir(rootProject.projectDir)
    commandLine(
        rootProject.file("engine/scripts/build-aether-android.sh").absolutePath,
        aetherJniLibs.get().asFile.absolutePath,
    )
}
tasks.configureEach {
    if (name.startsWith("merge") &&
        (name.endsWith("NativeLibs") || name.endsWith("JniLibFolders"))
    ) {
        dependsOn(buildAetherNative)
    }
}

android {
    sourceSets.getByName("main").jniLibs.srcDir(aetherJniLibs)

    namespace = "app.devcop.app"
    compileSdk = 35

    defaultConfig {
        ndk { abiFilters += "arm64-v8a" }
        // Stable application ID confirmed by the owner; Kotlin namespace remains app.devcop.app.
        applicationId = "app.devcopvpn.app"
        minSdk = 26
        targetSdk = 35
        versionCode = (findProperty("releaseVersionCode") as String?)?.toInt() ?: 1
        versionName = (findProperty("releaseVersionName") as String?) ?: "0.1.0"
    }

    signingConfigs {
        // Release signing is wired in CI from secrets; never commit keystores.
        create("release") {
            val ksPath = System.getenv("SIGNING_KEYSTORE_PATH")
            val ksPass = System.getenv("SIGNING_KEYSTORE_PASSWORD")
            val alias = System.getenv("SIGNING_KEY_ALIAS")
            val keyPass = System.getenv("SIGNING_KEY_PASSWORD")
            if (ksPath != null && ksPass != null && alias != null && keyPass != null) {
                storeFile = file(ksPath)
                storePassword = ksPass
                keyAlias = alias
                keyPassword = keyPass
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseCfg = signingConfigs.getByName("release")
            // Only sign when the CI environment provided a keystore.
            if (System.getenv("SIGNING_KEYSTORE_PATH") != null) {
                signingConfig = releaseCfg
            }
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
        // Keep CI signal high-signal; revisit before public release.
        abortOnError = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/DEPENDENCIES"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
}
