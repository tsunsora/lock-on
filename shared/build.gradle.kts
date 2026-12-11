import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("androidx.room")
}

val roomVersion = "2.8.4"
val appVersion = providers.gradleProperty("lockon.version").get()
val updateFeed = providers.gradleProperty("lockon.updateFeed").orElse("").get()

// Writes the app version into shared code so every screen and the sync hello can show it.
val generateBuildInfo by tasks.registering {
    val outDir = layout.buildDirectory.dir("generated/buildinfo/commonMain/kotlin")
    val version = appVersion
    val feed = updateFeed
    inputs.property("version", version)
    inputs.property("updateFeed", feed)
    outputs.dir(outDir)
    doLast {
        val file = outDir.get().file("app/lockon/BuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            listOf(
                "package app.lockon",
                "",
                "/** Generated from gradle.properties. */",
                "object BuildInfo {",
                "    const val VERSION = \"$version\"",
                "    const val UPDATE_FEED = \"$feed\"",
                "}",
                "",
            ).joinToString(System.lineSeparator()),
        )
    }
}
val ktorVersion = "3.3.3"
val composeVersion = "1.10.3"

kotlin {
    androidLibrary {
        namespace = "app.lockon.shared"
        compileSdk = 36
        minSdk = 26
        androidResources { enable = true }
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }
    jvm { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

    compilerOptions {
        optIn.addAll("kotlin.uuid.ExperimentalUuidApi", "kotlin.time.ExperimentalTime")
    }

    sourceSets {
        commonMain { kotlin.srcDir(generateBuildInfo) }
        commonMain.dependencies {
            implementation("org.jetbrains.compose.runtime:runtime:$composeVersion")
            implementation("org.jetbrains.compose.foundation:foundation:$composeVersion")
            implementation("org.jetbrains.compose.ui:ui:$composeVersion")
            implementation("org.jetbrains.compose.components:components-resources:$composeVersion")
            implementation("org.jetbrains.compose.material3:material3:1.9.0")
            // Material You colours (UX rule V3a): Material's tonal palettes and dynamic schemes, MaterialKolor's
            // Kotlin port of Material Color Utilities (MIT and Apache 2.0, licenses/MaterialKolor-MIT.txt).
            implementation("com.materialkolor:material-color-utilities:4.1.1")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
            api("androidx.room:room-runtime:$roomVersion")
            implementation("androidx.sqlite:sqlite-bundled:2.6.2")
            api("io.ktor:ktor-client-core:$ktorVersion")
            implementation("io.ktor:ktor-client-content-negotiation:$ktorVersion")
            implementation("io.ktor:ktor-serialization-kotlinx-json:$ktorVersion")
            // Streams app updates to disk.
            implementation("org.jetbrains.kotlinx:kotlinx-io-core:0.8.0")
            // Card artwork: loads printing artworkUrls with memory and disk caching.
            implementation("io.coil-kt.coil3:coil-compose:3.4.0")
            implementation("io.coil-kt.coil3:coil-network-ktor3:3.4.0")
        }
        // Plain HTTPS downloads (catalog updates) use the system trust store, unlike sync.
        // zxing draws the deck image's share QR code; both platforms already ship it for pairing.
        androidMain.dependencies {
            implementation("androidx.core:core:1.16.0")
            // Back closes the phone editor's More sheet before it leaves the screen.
            implementation("androidx.activity:activity-compose:1.12.4")
            implementation("io.ktor:ktor-client-okhttp:$ktorVersion")
            implementation("com.google.zxing:core:3.5.3")
        }
        jvmMain.dependencies {
            implementation("io.ktor:ktor-client-okhttp:$ktorVersion")
            implementation("com.google.zxing:core:3.5.3")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
        }
    }
}

dependencies {
    add("kspAndroid", "androidx.room:room-compiler:$roomVersion")
    add("kspJvm", "androidx.room:room-compiler:$roomVersion")
}

room { schemaDirectory("$projectDir/schemas") }

compose.resources {
    packageOfResClass = "app.lockon.resources"
    publicResClass = true
}
