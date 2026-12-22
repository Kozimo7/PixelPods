import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.pixelpods.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.pixelpods.app"
        minSdk = 35
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    androidResources {
        localeFilters += listOf("en")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            vcsInfo {
                include = false
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/**/LICENSE.txt",
                "/META-INF/*.version",
                "/kotlin/*.kotlin_builtins",
                "/kotlin/**/*.kotlin_builtins",
                "/DebugProbesKt.bin",
            )
        }
        jniLibs {
            excludes += "**/libandroidx.graphics.path.so"
        }
        dex {
            useLegacyPackaging = false
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.tooling.preview)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.hiddenapibypass)

    testImplementation(libs.junit)
}

abstract class VerifyMergedManifestTask : DefaultTask() {
    @get:InputFile
    abstract val mergedManifest: RegularFileProperty

    @TaskAction
    fun verify() {
        val text = mergedManifest.get().asFile.readText()
        val forbidden = listOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.READ_PHONE_STATE",
            "android.permission.CALL_PHONE",
            "android.permission.READ_CALL_LOG",
            "android.permission.WAKE_LOCK",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.SYSTEM_ALERT_WINDOW",
        )
        val foundForbidden = forbidden.filter { text.contains(it) }
        if (foundForbidden.isNotEmpty()) {
            throw GradleException("Merged release manifest contains forbidden permissions: $foundForbidden")
        }
        if (!text.contains("neverForLocation")) {
            throw GradleException("Merged release manifest must keep usesPermissionFlags=\"neverForLocation\" on BLUETOOTH_SCAN")
        }
        if (!text.contains("foregroundServiceType=\"connectedDevice\"")) {
            throw GradleException("Merged release manifest must declare foregroundServiceType=\"connectedDevice\"")
        }
    }
}

tasks.register<VerifyMergedManifestTask>("verifyReleaseManifestInvariants") {
    dependsOn("processReleaseMainManifest")
    mergedManifest.set(
        layout.buildDirectory.file("intermediates/merged_manifest/release/processReleaseMainManifest/AndroidManifest.xml"),
    )
}
