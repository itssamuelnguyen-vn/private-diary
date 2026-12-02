import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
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
        }
    }
}

compose.desktop {
    application {
        mainClass = "app.privatediary.desktop.MainKt"
        // Đóng gói .msi/.exe là việc của Giai đoạn 5 (SPEC 5.6).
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
