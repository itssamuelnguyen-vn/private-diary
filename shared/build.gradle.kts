import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    // "jvmShared" group (src/jvmSharedMain, src/jvmSharedTest), shared by android and jvm: both are JVM targets, so it
    // may use java.io/java.nio and java.text.Normalizer (atomic keyfile writes, NFC password normalization).
    // libsodium calls stay in androidMain/jvmMain because lazysodium-android and lazysodium-java are separate artifacts.
    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("jvmShared") {
                withCompilations {
                    it.platformType == KotlinPlatformType.jvm || it.platformType == KotlinPlatformType.androidJvm
                }
            }
        }
    }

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
            // lazysodium-android declares JNA as a .jar (no .so for Android): exclude it and use the JNA .aar instead.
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

// Backup streaming proof (phase 4a): BackupMemoryTest runs alone with a 128 MiB heap; the normal jvmTest skips it.
tasks.named<Test>("jvmTest") {
    // Java 25 warns about native access (JNA, libsodium, Robolectric) unless the test JVM allows it.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    filter { excludeTestsMatching("*BackupMemoryTest") }
    // Golden file regeneration, only on purpose: gradlew :shared:jvmTest -PregenerateGolden --tests *BackupGoldenTest*
    if (project.hasProperty("regenerateGolden")) {
        systemProperty("backup.golden.out", file("src/jvmTest/resources/fixtures/backup-v1.pdbak").absolutePath)
    }
    // Transfer package golden files (phase 5a), only on purpose:
    // gradlew :shared:jvmTest -PregeneratePackageGolden --tests *PackageGoldenTest*
    if (project.hasProperty("regeneratePackageGolden")) {
        systemProperty("pdpkg.golden.dir", file("src/jvmTest/resources/fixtures").absolutePath)
    }
    // Attachment file (SPEC 6.4) and KEK copy (SPEC 7.3) golden files (phase 4b-1), only on purpose:
    // gradlew :shared:jvmTest -PregenerateCryptoGolden --tests *AttachmentGoldenTest* --tests *KekCopyGoldenTest*
    if (project.hasProperty("regenerateCryptoGolden")) {
        systemProperty("crypto.golden.dir", file("src/jvmTest/resources/fixtures").absolutePath)
    }
}

val jvmBackupMemoryTest = tasks.register<Test>("jvmBackupMemoryTest") {
    description = "Backup with 300 MB of attachments under a 128 MiB heap (streaming, SPEC 7.1)."
    group = "verification"
    val jvmTest = tasks.named<Test>("jvmTest").get()
    testClassesDirs = jvmTest.testClassesDirs
    classpath = jvmTest.classpath
    maxHeapSize = "128m"
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    filter { includeTestsMatching("*BackupMemoryTest") }
}

tasks.named("check") { dependsOn(jvmBackupMemoryTest) }
