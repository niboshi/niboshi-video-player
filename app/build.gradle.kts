import com.android.build.api.artifact.SingleArtifact

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.localplayer"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "app.localplayer.prototype"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"
        // Pixel 9 Pro は arm64-v8a。エミュレーターで試すときは -Pabi=x86_64 を付ける。
        ndk { abiFilters += providers.gradleProperty("abi").getOrElse("arm64-v8a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // 配布しないので、adb で入れる PC のデバッグ用の鍵で署名する。
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures { compose = true }
    // APK を小さくするため .so を圧縮する。
    packaging { jniLibs { useLegacyPackaging = true } }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")

    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-ui:1.11.2")
    implementation("org.videolan.android:libvlc-all:3.7.6")

    testImplementation("junit:junit:4.13.2")
}

/** 完成したマニフェストに通信の権限があれば、ビルドを失敗させる。 */
abstract class CheckNoNetwork : DefaultTask() {
    @get:InputFile abstract val manifest: RegularFileProperty
    @get:OutputFile abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val banned = listOf("INTERNET", "ACCESS_LOCAL_NETWORK", "NEARBY_WIFI_DEVICES", "CHANGE_NETWORK_STATE")
        val permissions = Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"")
            .findAll(manifest.get().asFile.readText()).map { it.groupValues[1] }.toList()
        val found = permissions.filter { it.substringAfterLast('.') in banned }
        if (found.isNotEmpty()) throw GradleException("通信の権限が含まれています: $found")
        report.get().asFile.writeText(permissions.joinToString("\n"))
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val check = tasks.register<CheckNoNetwork>("checkNoNetwork$name") {
            manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            report.set(layout.buildDirectory.file("reports/permissions-${variant.name}.txt"))
        }
        tasks.matching { it.name == "package$name" }.configureEach { dependsOn(check) }
    }
}
