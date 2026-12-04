import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.security.MessageDigest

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
            // Phase 5c (SPEC 2.2): UI, Markdown preview, password strength, Windows integration through JNA.
            implementation(libs.compose.mp.material3)
            implementation(libs.markdown.renderer)
            implementation(libs.markdown.renderer.m3)
            implementation(libs.zxcvbn)
            implementation(libs.jna)
            implementation(libs.jnaPlatform)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.compose.mp.ui.test.junit4)
            implementation(libs.junit)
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

// ---------------------------------------------------------------------------------------------------------------
// Packaging (SPEC 5.6, 9.2, 9.3)
// ---------------------------------------------------------------------------------------------------------------

/**
 * JVM flags of the packaged app only (SPEC 9.2: no crash or memory dump that could hold diary text; no other process
 * attaching to read the heap). `gradlew run` keeps the normal JVM diagnostics for development.
 */
val packagedJvmArgs = listOf(
    "-XX:+DisableAttachMechanism", // no jcmd/jstack/agents attaching to read RAM
    "-XX:-HeapDumpOnOutOfMemoryError", // no heap dump file
    "-XX:+SuppressFatalErrorMessage", // a crash aborts at once: no hs_err file
    "-XX:ErrorFile=NUL", // and should one be written, it goes nowhere
    "-XX:-CreateCoredumpOnCrash", // no core dump / minidump
    "-XX:-UsePerfData", // no hsperfdata file in %TEMP% (also hides the process from jps/jcmd)
)

compose.desktop {
    application {
        mainClass = "app.privatediary.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            // SPEC 5.6, 11.1: "Nhật Ký" was tried first; WiX 3 refuses it (LGHT0311: "ậ" is not in the MSI code page
            // 1252), so the installer, the shortcut and the .exe use the fallback "NhatKy". The window title stays
            // "Nhật Ký". Every string WiX sees stays ASCII.
            packageName = "NhatKy"
            packageVersion = "0.5.3"
            description = "NhatKy - desktop outbox of the Nhat Ky diary"
            vendor = "PrivateDiary"
            // A JDK with jpackage and jmods (the Android Studio JBR has neither): -PpackagingJdk=<dir>.
            providers.gradleProperty("packagingJdk").orNull?.let { javaHome = it }
            modules("java.desktop", "java.naming", "jdk.unsupported", "jdk.zipfs")
            windows {
                iconFile.set(project.file("icon.ico"))
                menuGroup = "NhatKy"
                shortcut = true
                perUserInstall = true
                dirChooser = false
                // Fixed so a new .msi replaces the installed version.
                upgradeUuid = "9b72567a-fdb9-4d78-8c37-fc15e078c509"
            }
        }
    }
}

afterEvaluate {
    tasks.withType<AbstractJPackageTask>().configureEach { launcherJvmArgs.addAll(packagedJvmArgs) }
}

/** SPEC 9.2: fails the build if the packaged launcher config misses any of [packagedJvmArgs]. */
val verifyPackagedJvmOptions = tasks.register("verifyPackagedJvmOptions") {
    group = "verification"
    description = "Checks the packaged app's .cfg for the SPEC 9.2 JVM flags."
    val appDir = layout.buildDirectory.dir("compose/binaries/main/app")
    inputs.dir(appDir)
    doLast {
        // The launcher config is <app>/app/<name>.cfg (runtime/lib/jvm.cfg belongs to the JRE, not the launcher).
        val cfgs = appDir.get().asFile.walkTopDown()
            .filter { it.isFile && it.extension == "cfg" && it.parentFile.name == "app" }.toList()
        if (cfgs.isEmpty()) throw GradleException("No packaged .cfg found under ${appDir.get().asFile}")
        for (cfg in cfgs) {
            val options = cfg.readLines(Charsets.UTF_8).filter { it.startsWith("java-options=") }
                .map { it.removePrefix("java-options=") }
            val missing = packagedJvmArgs.filterNot { it in options }
            if (missing.isNotEmpty()) throw GradleException("${cfg.name} lacks JVM options: $missing")
        }
    }
}

tasks.matching { it.name == "createDistributable" }.configureEach { finalizedBy(verifyPackagedJvmOptions) }
tasks.matching { it.name == "packageMsi" }.configureEach { dependsOn(verifyPackagedJvmOptions) }

/**
 * SPEC 9.3: packageMsi downloads the WiX 3.11.2 binaries (outside verification-metadata.xml). This checks the zip
 * against the SHA-256 recorded in SPEC 9.3 before it is unpacked; a mismatch deletes it and fails the build.
 */
val wixSha256 = "2c1888d5d1dba377fc7fa14444cf556963747ff9a0a289a3599cf09da03b9e2e"
val wixZip: File = gradle.gradleUserHomeDir.resolve("compose-jb/wix311.zip")
val verifyWixDownload = tasks.register("verifyWixDownload") {
    group = "verification"
    description = "Checks the SHA-256 of the WiX download before it is used."
    dependsOn(rootProject.tasks.matching { it.name == "downloadWix" })
    doLast {
        if (!wixZip.isFile) throw GradleException("WiX download not found at $wixZip")
        val digest = MessageDigest.getInstance("SHA-256") // file checksum of a build tool, not a password
        wixZip.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != wixSha256) {
            wixZip.delete()
            throw GradleException("WiX download SHA-256 mismatch: $actual (expected $wixSha256); file deleted")
        }
    }
}
rootProject.tasks.matching { it.name == "unzipWix" }.configureEach { dependsOn(verifyWixDownload) }
