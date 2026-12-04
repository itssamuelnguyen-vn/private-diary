import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    sourceSets {
        jvmMain.dependencies {
            implementation(project(":shared"))
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
            // desktop_keyfile.json and the outbox index/draft JSON (SPEC 2.2: kotlinx.serialization on both apps).
            implementation(libs.kotlinx.serialization.json)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

// Desktop golden files (phase 5b), only on purpose:
// gradlew :desktopApp:jvmTest -PregenerateDesktopGolden --tests *DesktopGoldenTest*
tasks.named<Test>("jvmTest") {
    if (project.hasProperty("regenerateDesktopGolden")) {
        systemProperty("desktop.golden.dir", file("src/jvmTest/resources/fixtures").absolutePath)
    }
}

compose.desktop {
    application {
        mainClass = "app.privatediary.desktop.MainKt"
        // .msi/.exe packaging belongs to Phase 5 (SPEC 5.6).
        // Only the display name and icon are set here (no targetFormats yet). Phase 5 tries the accented name
        // with jpackage/WiX and falls back to "NhatKy" if it fails.
        nativeDistributions {
            packageName = "Nhật Ký"
            windows {
                iconFile.set(project.file("icon.ico"))
            }
        }
    }
}
