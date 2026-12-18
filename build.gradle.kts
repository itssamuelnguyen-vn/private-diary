plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}

// detekt for every module, run as part of `check` (SPEC 2.2, 9.3).
subprojects {
    apply(plugin = "dev.detekt")
    extensions.configure<dev.detekt.gradle.extensions.DetektExtension> {
        buildUponDefaultConfig.set(true)
        config.setFrom(rootProject.file("config/detekt/detekt.yml"))
        source.setFrom(fileTree("src") { include("**/*.kt", "**/*.kts") })
        parallel.set(false)
    }
    tasks.matching { it.name == "check" }.configureEach {
        dependsOn("detekt")
    }
    tasks.withType<Test>().configureEach {
        keepTemporaryFilesInBuild()
        // Room's KSP processor unpacks sqlite-jdbc into the temporary folder of the Kotlin daemon: not while we look.
        mustRunAfter(tasks.matching { it.name.startsWith("ksp") })
    }
}

/**
 * Tests and the libraries they load (libsodium, JNA, Robolectric) leave temporary files behind: by 2026-12-17 more than
 * 5 GB in %TEMP%, mostly one copy of lazysodium per test process. They go into build/ instead, emptied before each run
 * and removed by `clean`. The run fails when something of ours still appeared in the temporary folder of the system.
 * Only the names this module's tests can leave count: other tasks running beside them (Room's KSP processor, say) may
 * write there too.
 */
fun Test.keepTemporaryFilesInBuild() {
    // A short name: with the file names of Robolectric, Windows allows 260 characters. Tasks of a module never overlap.
    val ours = project.layout.buildDirectory.dir("t").get().asFile
    val system = File(System.getProperty("java.io.tmpdir"))
    val common = """resource-loader\d+|jna-?\d+.*|pd-.*|(?:ui|wipe-ui|lang)\d+"""
    // Robolectric's SQLite and TLS provider: only in androidApp, the one module that also runs Room's KSP processor.
    val leftByTests = Regex(if (project.name == "androidApp") """$common|sqlite-.*|conscrypt_.*""" else common)
    fun left() = system.list().orEmpty().filter { leftByTests.matches(it) }.toSet()
    var before = emptySet<String>()
    // Not a declared input: where the files go does not change what a test says.
    jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Djava.io.tmpdir=${ours.absolutePath}") })
    environment("TEMP", ours.absolutePath)
    environment("TMP", ours.absolutePath)
    doFirst {
        ours.deleteRecursively()
        ours.mkdirs()
        before = left()
    }
    doLast {
        val new = left() - before
        if (new.isNotEmpty()) throw GradleException("$path left files in $system: ${new.take(10)}")
    }
}

// Fast local gate while working (CONVENTION §1.2, §2.7, §5): compile, detekt and unit tests of every module; androidApp
// in the fullDebug variant only (its instrumented tests are compiled, not run). The tests of shared and desktopApp load
// libsodium, JNA and Skiko, unsigned DLLs: they run on the laptop since the owner turned Smart App Control off
// (2026-12-18; docs/design/desktop-store.md §8). No Android Lint, no offline flavor, no release build: CI runs
// everything (`check`) on every push.
tasks.register("quickCheck") {
    group = "verification"
    description = "Compile, detekt and unit tests of every module (androidApp: fullDebug only, no Lint)."
    dependsOn(
        ":shared:compileAndroidMain",
        ":shared:jvmTest",
        ":shared:detekt",
        ":desktopApp:jvmTest",
        ":desktopApp:detekt",
        ":androidApp:testFullDebugUnitTest",
        ":androidApp:compileFullDebugAndroidTestKotlin",
        ":androidApp:verifyFullDebugPermissions",
        // The application ID of each build type (owner, 2026-12-18): only release is app.privatediary.
        ":androidApp:verifyOfflineReleasePermissions",
        ":androidApp:verifyOfflineBenchmarkPermissions",
        ":androidApp:detekt",
    )
}
