import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "app.privatediary.shared"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        androidMain.dependencies {
            // lazysodium-android khai báo JNA dạng .jar (không có .so cho Android): bỏ nó và dùng JNA dạng .aar.
            implementation(libs.lazysodium.android.get().toString()) {
                exclude(group = "net.java.dev.jna", module = "jna")
            }
            implementation("${libs.jna.get()}@aar")
            implementation(libs.noise.java)
        }
        jvmMain.dependencies {
            implementation(libs.lazysodium.java)
            implementation(libs.jna)
            implementation(libs.noise.java)
        }
    }
}

