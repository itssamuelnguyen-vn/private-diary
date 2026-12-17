import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import java.security.MessageDigest
import java.time.Duration
import java.util.Properties
import java.util.zip.ZipFile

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
    // Java 25 warns about native access (JNA, libsodium, Robolectric) unless the test JVM allows it.
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    // Bounded, so the heaps of CI fit the runner's RAM (see the androidApp unit tests).
    maxHeapSize = "1g"
    // A stuck test fails the run instead of waiting for CI's 45-minute job timeout (CI hang of 2026-12-06); the
    // whole desktop suite takes a few minutes.
    timeout.set(Duration.ofMinutes(25))
    // On CI, name each test as it starts, so a hang shows which test it was.
    if (System.getenv("CI") != null) {
        testLogging {
            events("started", "failed", "skipped")
            exceptionFormat = TestExceptionFormat.FULL
        }
    }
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
/**
 * Prefix of the development-only system properties (e.g. `privatediary.dev.allowCapture`, which lets screenshots see
 * the windows). Only the `run` task may set them; the launcher of a packaged app never carries one (SPEC 9.2), checked
 * by [verifyPortableLauncher], [verifyMsiJvmOptions] and install.ps1.
 */
val devPropertyPrefix = "privatediary.dev."

val packagedJvmArgs = listOf(
    "-XX:+DisableAttachMechanism", // no jcmd/jstack/agents attaching to read RAM
    "-XX:-HeapDumpOnOutOfMemoryError", // no heap dump file
    "-XX:+SuppressFatalErrorMessage", // a crash aborts at once: no hs_err file
    "-XX:ErrorFile=NUL", // and should one be written, it goes nowhere
    "-XX:-CreateCoredumpOnCrash", // no core dump / minidump
    "-XX:-UsePerfData", // no hsperfdata file in %TEMP% (also hides the process from jps/jcmd)
)

/**
 * The key an option overrides: `-Dname` for `-Dname=value`, `-XX:Name` for `-XX:+Name`, `-XX:-Name` and `-XX:Name=value`.
 * The JVM keeps the last value of a key, so a launcher check compares that last value (review of PR #128, M1).
 */
fun optionKey(option: String): String = when {
    option.startsWith("-XX:+") || option.startsWith("-XX:-") -> "-XX:" + option.drop(5)
    option.startsWith("-XX:") -> option.substringBefore('=')
    option.startsWith("-D") -> option.substringBefore('=')
    else -> option
}

/** The options of [expected] whose last value in [options] is not exactly theirs (missing ones included). */
fun notInEffect(options: List<String>, expected: List<String>): List<String> {
    val last = HashMap<String, String>()
    for (option in options) last[optionKey(option)] = option
    return expected.filter { last[optionKey(it)] != it }
}

/** Version of the desktop app: the portable folder name, the install folder name, and the MSI version. */
val appVersion = "1.0.0"

compose.desktop {
    application {
        mainClass = "app.privatediary.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            // SPEC 5.6, 11.1: "Nhật Ký" was tried first; WiX 3 refuses it (LGHT0311: "ậ" is not in the MSI code page
            // 1252), so the installer, the shortcut and the .exe use the fallback "NhatKy". The window title stays
            // "Nhật Ký". Every string WiX sees stays ASCII.
            packageName = "NhatKy"
            packageVersion = appVersion
            description = "NhatKy - desktop outbox of the Nhat Ky diary"
            vendor = "PrivateDiary"
            // A JDK with jpackage and jlink (the Android Studio JBR has neither): -PpackagingJdk=<dir>.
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

// Development run only (SPEC 9.2, DevCapture in the app): `gradlew :desktopApp:run` marks the process as a development
// run and passes the developer's opt-in that lets screenshots see the windows:
//   gradlew.bat :desktopApp:run -Dprivatediary.dev.allowCapture=true
// No other task sets them, and the packaged launchers refuse them ([devPropertyPrefix]).
tasks.withType<JavaExec>().matching { it.name == "run" }.configureEach {
    systemProperty("${devPropertyPrefix}run", "true")
    val allowCapture = providers.systemProperty("${devPropertyPrefix}allowCapture")
        .orElse(providers.gradleProperty("${devPropertyPrefix}allowCapture"))
    allowCapture.orNull?.let { systemProperty("${devPropertyPrefix}allowCapture", it) }
}

/**
 * MSI only (not part of the default build, SPEC 5.6): fails packageMsi if the jpackage launcher config misses any of
 * [packagedJvmArgs]. The default distribution is the portable folder, checked by verifyPortableLauncher.
 */
val verifyMsiJvmOptions = tasks.register("verifyMsiJvmOptions") {
    group = "verification"
    description = "Checks the jpackage .cfg for the SPEC 9.2 JVM flags (MSI only)."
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
            val missing = notInEffect(options, packagedJvmArgs)
            if (missing.isNotEmpty()) throw GradleException("${cfg.name} lacks JVM options (or overrides them): $missing")
            val dev = options.filter { devPropertyPrefix in it }
            if (dev.isNotEmpty()) throw GradleException("${cfg.name} carries development flags: $dev")
        }
    }
}

tasks.matching { it.name == "packageMsi" }.configureEach { dependsOn(verifyMsiJvmOptions) }
verifyMsiJvmOptions.configure { dependsOn("createDistributable") }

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

// ---------------------------------------------------------------------------------------------------------------
// Portable distribution: the default (SPEC 5.6, owner decision 2026-12-04)
// ---------------------------------------------------------------------------------------------------------------
// Smart App Control blocks every unsigned binary jpackage makes (the MSI custom-action DLL, the NhatKy.exe launcher).
// The portable folder ships none: a JRE linked with jlink that keeps the Eclipse-signed javaw.exe, the app jars and
// natives from createDistributable, and install/uninstall scripts. The Start Menu shortcut runs javaw.exe with
// [packagedJvmArgs] (SPEC 9.2). `tool/build_portable.ps1` builds it.

val portableModules = listOf("java.desktop", "java.naming", "jdk.unsupported", "jdk.zipfs")
val portableName = "NhatKy-$appVersion"
val portableDir = layout.buildDirectory.dir("portable/$portableName")
val portableRuntimeDir = layout.buildDirectory.dir("portable/runtime")

/** JRE for the portable app: the packaging JDK's modules, keeping its signed launchers (java.exe, javaw.exe). */
val portableRuntime = tasks.register<Exec>("portableRuntime") {
    group = "distribution"
    description = "Links the JRE of the portable app (keeps the signed javaw.exe)."
    val jdk = providers.gradleProperty("packagingJdk")
    val out = portableRuntimeDir.get().asFile
    inputs.property("modules", portableModules)
    inputs.property("jdk", jdk.orElse(""))
    outputs.dir(out)
    doFirst {
        if (!jdk.isPresent) throw GradleException("Give the packaging JDK: -PpackagingJdk=<dir> (SPEC 5.6)")
        delete(out)
    }
    executable = jdk.map { "$it/bin/jlink" }.getOrElse("jlink")
    args(
        "--add-modules", portableModules.joinToString(","),
        "--strip-debug", "--no-header-files", "--no-man-pages",
        "--output", out.absolutePath,
    )
}

/**
 * The native libraries of the portable app, by file name in app/: the jar that brings each one, and its path in there.
 * Skiko's comes out of createDistributable. They are loaded from app/ ([packagedLibraryArgs]) instead of being unpacked
 * into %TEMP% at every start (SPEC 5.6).
 */
val packagedLibraries = mapOf(
    "libsodium.dll" to ("lazysodium-java-" to "windows64/libsodium.dll"),
    "jnidispatch.dll" to ("jna-5" to "com/sun/jna/win32-x86-64/jnidispatch.dll"),
)

/** Where the app finds its libraries: one fixed folder, never unpacked, never searched for in the system. */
val packagedLibraryArgs = listOf(
    "-Dskiko.library.path=\$APPDIR",
    "-Djna.boot.library.path=\$APPDIR",
    "-Djna.nounpack=true",
    "-Dprivatediary.sodium.library=\$APPDIR\\libsodium.dll",
)

fun jarOf(prefix: String): File = configurations["jvmRuntimeClasspath"].files.single { it.name.startsWith(prefix) }

/** The portable folder: runtime/, app/ (jars, native libraries), icon, launcher options, install and uninstall scripts. */
val assemblePortable = tasks.register<Sync>("assemblePortable") {
    group = "distribution"
    description = "Assembles the portable desktop app folder."
    dependsOn("createDistributable", portableRuntime)
    into(portableDir)
    from(portableRuntimeDir) { into("runtime") }
    from(layout.buildDirectory.dir("compose/binaries/main/app/NhatKy/app")) {
        into("app")
        exclude("*.cfg", ".jpackage.xml")
    }
    for ((file, origin) in packagedLibraries) {
        val (jar, path) = origin
        from({ zipTree(jarOf(jar)) }) {
            include(path)
            eachFile { relativePath = RelativePath(true, "app", file) }
            includeEmptyDirs = false
        }
    }
    from("icon.ico") { rename { "NhatKy.ico" } }
    from("packaging")
    doLast {
        val dir = portableDir.get().asFile
        dir.resolve("version.txt").writeText(appVersion)
        val options = packagedJvmArgs + "-Dcompose.application.configure.swing.globals=true" + packagedLibraryArgs
        dir.resolve("jvm-options.txt").writeText(
            "# JVM options of the Start Menu shortcut (SPEC 9.2). \$APPDIR = <install>\\<version>\\app\n" +
                options.joinToString("\n") + "\n",
        )
    }
}

/**
 * SPEC 9.2: the launcher of the portable app is the Start Menu shortcut, so this checks what the shortcut will run:
 * the arguments install.ps1 builds (its -PrintArguments mode) hold every flag of [packagedJvmArgs] and no development
 * flag ([devPropertyPrefix]); the target is the JRE's javaw.exe with a valid Authenticode signature; no other .exe
 * ships (no unsigned launcher); and app/ holds exactly the native libraries the arguments name, as in their jars.
 */
val verifyPortableLauncher = tasks.register("verifyPortableLauncher") {
    group = "verification"
    description = "Checks the shortcut arguments and the signed javaw.exe of the portable app."
    dependsOn(assemblePortable)
    doLast {
        val dir = portableDir.get().asFile
        fun powershell(command: String): String {
            val process = ProcessBuilder("powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", command)
                .redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
            if (process.waitFor() != 0) throw GradleException("PowerShell failed: $output")
            return output
        }
        val options = dir.resolve("jvm-options.txt").readText(Charsets.UTF_8)
        if (devPropertyPrefix in options) throw GradleException("jvm-options.txt carries a development flag: $options")
        // install.ps1 also refuses them, so a development flag fails here even if the check above missed it.
        val arguments = powershell(
            "& '${dir.resolve("install.ps1")}' -PrintArguments -InstallRoot 'C:\\NhatKyVerify'",
        )
        if (devPropertyPrefix in arguments) throw GradleException("Shortcut arguments carry a development flag: $arguments")
        val appDir = "C:\\NhatKyVerify\\$appVersion\\app"
        val expected = packagedJvmArgs + packagedLibraryArgs.map { it.replace("\$APPDIR", appDir) }
        val missing = expected.filterNot { it in arguments }
        if (missing.isNotEmpty()) throw GradleException("Shortcut arguments lack JVM options: $missing")
        val libraries = dir.resolve("app").walkTopDown().filter { it.extension.equals("dll", true) }.toList()
        val names = libraries.map { it.relativeTo(dir.resolve("app")).path }.toSet()
        if (names != packagedLibraries.keys + "skiko-windows-x64.dll") throw GradleException("Native libraries: $names")
        for ((file, origin) in packagedLibraries) {
            val (jar, path) = origin
            val original = ZipFile(jarOf(jar)).use { zip -> zip.getInputStream(zip.getEntry(path)).readBytes() }
            if (!dir.resolve("app/$file").readBytes().contentEquals(original)) throw GradleException("$file differs")
        }
        if ("app.privatediary.desktop.MainKt" !in arguments) throw GradleException("No main class in: $arguments")
        val javaw = dir.resolve("runtime/bin/javaw.exe")
        if (!javaw.isFile) throw GradleException("No runtime/bin/javaw.exe")
        val status = powershell("(Get-AuthenticodeSignature -LiteralPath '$javaw').Status").trim()
        if (status != "Valid") throw GradleException("javaw.exe signature: $status")
        val extraExe = dir.walkTopDown()
            .filter { it.isFile && it.extension.equals("exe", true) && it.parentFile != javaw.parentFile }.toList()
        if (extraExe.isNotEmpty()) throw GradleException("Unexpected executables: $extraExe")
    }
}

/** The zip to hand over: build/portable/NhatKy-<version>.zip, one top folder NhatKy-<version>/. */
tasks.register<Zip>("portableZip") {
    group = "distribution"
    description = "Builds the portable desktop app zip (default distribution, SPEC 5.6)."
    dependsOn(verifyPortableLauncher)
    archiveFileName.set("$portableName.zip")
    destinationDirectory.set(layout.buildDirectory.dir("portable"))
    from(portableDir) { into(portableName) }
}

/**
 * SPEC 5.6 (verification with Smart App Control on): runs the app's own end-to-end and Windows tests on the JRE and
 * the native libraries of an installed portable copy (-PinstalledApp=<install root>\<version>), with the shortcut's
 * JVM flags, so every binary the installed app loads goes through Windows code integrity. -PinstalledPid=<pid> also
 * checks the capture exclusion of that running app's windows. Not part of `check`.
 */
tasks.register<JavaExec>("smokeTestInstalledApp") {
    group = "verification"
    description = "Runs end-to-end and Windows tests on an installed portable copy's JRE."
    val installed = providers.gradleProperty("installedApp")
    val tests = kotlin.jvm().compilations.getByName("test")
    dependsOn("jvmTestClasses")
    onlyIf { installed.isPresent }
    executable(installed.map { "$it/runtime/bin/java.exe" }.getOrElse("java"))
    classpath = files({ installed.orNull?.let { dir -> fileTree("$dir/app") { include("*.jar") } } ?: emptyList<File>() }) +
        tests.output.allOutputs + checkNotNull(tests.runtimeDependencyFiles)
    mainClass.set("org.junit.runner.JUnitCore")
    jvmArgs(packagedJvmArgs)
    jvmArgs(
        installed.map { dir -> packagedLibraryArgs.map { it.replace("\$APPDIR", "$dir\\app") } }.getOrElse(emptyList()),
    )
    providers.gradleProperty("installedPid").orNull?.let { systemProperty("installed.pid", it) }
    args(
        "app.privatediary.desktop.ui.AppFlowTest",
        "app.privatediary.desktop.ui.ExportFlowTest",
        "app.privatediary.desktop.ui.StartupFlowTest",
        "app.privatediary.desktop.ui.SecureClipboardTest",
        "app.privatediary.desktop.ui.UnexpectedErrorsTest",
        "app.privatediary.desktop.ui.main.AttachmentsViewModelTest",
        "app.privatediary.desktop.outbox.ImageNormalizerTest",
        "app.privatediary.desktop.security.windows.WindowsDpapiTest",
        "app.privatediary.desktop.security.windows.WindowsDisplayAffinityTest",
        "app.privatediary.desktop.security.windows.WindowsClipboardTest",
        "app.privatediary.desktop.security.windows.WindowsSystemEventSourceTest",
        "app.privatediary.desktop.security.windows.WindowsFileOpsTest",
        "app.privatediary.desktop.security.windows.InstalledAppWindowTest",
        "app.privatediary.desktop.security.windows.WindowsFileDialogTest",
        "app.privatediary.desktop.security.windows.WindowsThemeTest",
    )
}


// ---------------------------------------------------------------------------------------------------------------
// MSIX for the Microsoft Store (SPEC 5.6, 7c; docs/design/desktop-store.md)
// ---------------------------------------------------------------------------------------------------------------
// The Store signs the package (no certificate here). The package runs the jpackage launcher NhatKy.exe, whose .cfg
// carries [packagedJvmArgs] (added to every jpackage launcher above) and, added here, the library flags of the
// portable app: the native libraries load from app/ only. CI packs the folder with makeappx (.github/workflows/msix.yml);
// the laptop has no Windows SDK (owner, 2026-12-17).

/** MSIX versions have four parts; the Store wants the last one to be 0. */
val msixVersion = "$appVersion.0"

/** Unsigned test identity (Windows 11 only, Add-AppxPackage -AllowUnsigned): the OID marks the publisher as unsigned. */
val msixTestIdentity = mapOf(
    "name" to "NhatKy.Test",
    "publisher" to "CN=NhatKyTest, OID.2.25.311729368913984317654407730594956997722=1",
    "publisherDisplayName" to "NhatKy (test)",
    "displayName" to "Nhật Ký",
)

/** Optional in identity.properties: the name Partner Center reserved, when it is not "Nhật Ký" (docs/store/listing.md). */
val msixOptionalKeys = setOf("displayName")

/** Options the MSIX launcher adds to the jpackage .cfg, after [packagedJvmArgs]. */
val msixExtraJvmArgs = listOf("-Dcompose.application.configure.swing.globals=true") + packagedLibraryArgs

val msixStore = providers.gradleProperty("msixStore").map { it == "true" }.orElse(false)
val msixIdentityFile = layout.projectDirectory.file("msix/identity.properties")
val msixManifestDir = layout.buildDirectory.dir("msix/manifest")
val msixDir = layout.buildDirectory.dir("msix/NhatKy")

/** AppxManifest.xml with the identity: Partner Center's with -PmsixStore=true, else the unsigned test one. */
val msixManifest = tasks.register("msixManifest") {
    group = "distribution"
    description = "Fills in the MSIX manifest (identity and version)."
    val template = layout.projectDirectory.file("msix/AppxManifest.xml")
    inputs.file(template)
    inputs.file(msixIdentityFile)
    inputs.property("store", msixStore)
    inputs.property("version", msixVersion)
    outputs.dir(msixManifestDir)
    doLast {
        val identity = if (msixStore.get()) {
            val properties = Properties()
            msixIdentityFile.asFile.reader(Charsets.UTF_8).use { properties.load(it) }
            msixTestIdentity.keys.associateWith { key ->
                properties.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: msixTestIdentity.getValue(key).takeIf { key in msixOptionalKeys }
                    ?: throw GradleException(
                        "desktopApp/msix/identity.properties has no " + key + ": copy it from Partner Center " +
                            "(docs/store/partner-center.md, step 2)",
                    )
            }
        } else {
            msixTestIdentity
        }
        if (!identity.getValue("publisher").startsWith("CN=")) throw GradleException("The publisher must start with CN=")
        fun xml(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;")
        val text = template.asFile.readText(Charsets.UTF_8)
            .replace("@NAME@", xml(identity.getValue("name")))
            .replace("@PUBLISHER@", xml(identity.getValue("publisher")))
            .replace("@PUBLISHER_DISPLAY_NAME@", xml(identity.getValue("publisherDisplayName")))
            .replace("@DISPLAY_NAME@", xml(identity.getValue("displayName")))
            .replace("@VERSION@", msixVersion)
        val left = listOf("@NAME@", "@PUBLISHER@", "@PUBLISHER_DISPLAY_NAME@", "@DISPLAY_NAME@", "@VERSION@")
            .filter { it in text }
        if (left.isNotEmpty()) throw GradleException("AppxManifest.xml: not filled in: " + left)
        val out = msixManifestDir.get().asFile
        out.mkdirs()
        out.resolve("AppxManifest.xml").writeText(text, Charsets.UTF_8)
    }
}

/**
 * The folder makeappx packs: the jpackage app image, the native libraries in app/, the manifest and the logos (msix/Assets,
 * scaled once from the app icon).
 */
val assembleMsix = tasks.register<Sync>("assembleMsix") {
    group = "distribution"
    description = "Assembles the folder of the MSIX package."
    dependsOn("createDistributable", msixManifest)
    into(msixDir)
    from(layout.buildDirectory.dir("compose/binaries/main/app/NhatKy")) { exclude("app/.jpackage.xml") }
    inputs.property("msixJvmArgs", msixExtraJvmArgs)
    for ((file, origin) in packagedLibraries) {
        val (jar, path) = origin
        from({ zipTree(jarOf(jar)) }) {
            include(path)
            eachFile { relativePath = RelativePath(true, "app", file) }
            includeEmptyDirs = false
        }
    }
    from(msixManifestDir)
    from(layout.projectDirectory.dir("msix/Assets")) { into("Assets") }
    doLast {
        // The library flags go after every flag jpackage and Compose wrote (the JVM keeps the last value of an option);
        // an identical earlier line is dropped. Line breaks stay CRLF, as jpackage writes the file.
        val cfg = msixDir.get().asFile.resolve("app/NhatKy.cfg")
        val lines = cfg.readLines(Charsets.UTF_8)
            .filterNot { it.startsWith("java-options=") && it.removePrefix("java-options=") in msixExtraJvmArgs }
        val last = lines.indexOfLast { it.startsWith("java-options=") }
        if (last < 0) throw GradleException("NhatKy.cfg has no [JavaOptions]")
        val out = lines.take(last + 1) + msixExtraJvmArgs.map { "java-options=" + it } + lines.drop(last + 1)
        cfg.writeText(out.joinToString("\r\n", postfix = "\r\n"), Charsets.UTF_8)
    }
}

/**
 * SPEC 9.2 for the MSIX: the launcher .cfg holds every flag of [packagedJvmArgs] and [msixExtraJvmArgs] and no
 * development flag; app/ holds exactly the native libraries the flags name, as in their jars; the manifest names an
 * existing NhatKy.exe and its logos, declares runFullTrust only, and carries [msixVersion]; NhatKy.exe is the only
 * executable outside the JRE.
 */
val verifyMsix = tasks.register("verifyMsix") {
    group = "verification"
    description = "Checks the MSIX folder: launcher flags, native libraries, manifest."
    dependsOn(assembleMsix)
    doLast {
        val dir = msixDir.get().asFile
        val cfg = dir.resolve("app/NhatKy.cfg")
        if (!cfg.isFile) throw GradleException("No app/NhatKy.cfg")
        val options = cfg.readLines(Charsets.UTF_8).filter { it.startsWith("java-options=") }
            .map { it.removePrefix("java-options=") }
        val missing = notInEffect(options, packagedJvmArgs + msixExtraJvmArgs)
        if (missing.isNotEmpty()) throw GradleException("NhatKy.cfg lacks JVM options (or overrides them): " + missing)
        val dev = options.filter { devPropertyPrefix in it }
        if (dev.isNotEmpty()) throw GradleException("NhatKy.cfg carries development flags: " + dev)
        val appDir = dir.resolve("app")
        // Every DLL outside the JRE, anywhere in the package (the package root is first in the launcher's DLL search).
        val libraries = dir.walkTopDown()
            .filter { it.isFile && it.extension.equals("dll", true) && !it.startsWith(dir.resolve("runtime")) }
            .map { it.relativeTo(dir).invariantSeparatorsPath }.toSet()
        val expectedLibraries = (packagedLibraries.keys + "skiko-windows-x64.dll").map { "app/" + it }.toSet()
        if (libraries != expectedLibraries) throw GradleException("Native libraries: " + libraries)
        val skiko = ZipFile(jarOf("skiko-awt-runtime-all-")).use { zip ->
            zip.getInputStream(zip.getEntry("skiko-windows-x64.dll")).readBytes()
        }
        if (!appDir.resolve("skiko-windows-x64.dll").readBytes().contentEquals(skiko)) {
            throw GradleException("skiko-windows-x64.dll differs from its jar")
        }
        for ((file, origin) in packagedLibraries) {
            val (jar, path) = origin
            val original = ZipFile(jarOf(jar)).use { zip -> zip.getInputStream(zip.getEntry(path)).readBytes() }
            if (!appDir.resolve(file).readBytes().contentEquals(original)) throw GradleException(file + " differs")
        }
        // The manifest is our own template: plain text checks are enough.
        val manifest = dir.resolve("AppxManifest.xml").readText(Charsets.UTF_8)
        fun attribute(tag: String, name: String): String =
            Regex("<" + tag + "\\b[^>]*\\b" + name + "=\"([^\"]*)\"").find(manifest)?.groupValues?.get(1)
                ?: throw GradleException("Manifest has no " + tag + " " + name)
        val version = attribute("Identity", "Version")
        if (version != msixVersion) throw GradleException("Manifest version: " + version)
        val names = Regex("<(?:[A-Za-z0-9]+:)?(?:Device)?Capability\\b[^>]*Name=\"([^\"]*)\"").findAll(manifest)
            .map { it.groupValues[1] }.toList()
        if (names != listOf("runFullTrust")) throw GradleException("Manifest capabilities: " + names)
        val executable = attribute("Application", "Executable")
        if (!dir.resolve(executable).isFile) throw GradleException("No " + executable)
        for (logo in listOf("StoreLogo.png", "Square44x44Logo.png", "Square150x150Logo.png")) {
            if (!dir.resolve("Assets/" + logo).isFile) throw GradleException("No Assets/" + logo)
        }
        val exe = dir.walkTopDown().filter { it.isFile && it.extension.equals("exe", true) }
            .filterNot { it.parentFile == dir.resolve("runtime/bin") }.map { it.relativeTo(dir).path }.toList()
        if (exe != listOf("NhatKy.exe")) throw GradleException("Unexpected executables: " + exe)
    }
}
