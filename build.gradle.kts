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
    tasks.withType<Test>().configureEach { keepTemporaryFilesInBuild() }
}

/**
 * Tests and the libraries they load (libsodium, JNA, Robolectric) leave temporary files behind: by 2026-12-17 more than
 * 5 GB in %TEMP%, mostly one copy of lazysodium per test process. They go into build/ instead, emptied before each run
 * and removed by `clean`. The run fails when something of ours still appeared in the temporary folder of the system.
 */
fun Test.keepTemporaryFilesInBuild() {
    // A short name: with the file names of Robolectric, Windows allows 260 characters. Tasks of a module never overlap.
    val ours = project.layout.buildDirectory.dir("t").get().asFile
    val system = File(System.getProperty("java.io.tmpdir"))
    val leftByTests = Regex("""resource-loader\d+|jna-?\d+.*|pd-.*|(?:ui|wipe-ui|lang)\d+|sqlite-.*|conscrypt_.*""")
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

// Fast local gate while working (CONVENTION §1.2, §2.7, §5): compile and detekt every module, and run the unit tests of
// androidApp in the fullDebug variant (its instrumented tests are compiled, not run). The tests of shared and desktopApp
// are compiled only: they load libsodium, JNA and Skiko, unsigned DLLs that Windows Smart App Control blocks on the
// laptop from one day to the next (docs/design/desktop-smart-app-control.md). No Android Lint, no offline flavor, no
// release build either: CI runs everything (`check`) on every push.
tasks.register("quickCheck") {
    group = "verification"
    description = "Compile and detekt every module, run the androidApp unit tests (fullDebug). No libsodium, no Lint."
    dependsOn(
        ":shared:compileAndroidMain",
        ":shared:compileTestKotlinJvm",
        ":shared:detekt",
        ":desktopApp:compileTestKotlinJvm",
        ":desktopApp:detekt",
        ":androidApp:testFullDebugUnitTest",
        ":androidApp:compileFullDebugAndroidTestKotlin",
        ":androidApp:verifyFullDebugPermissions",
        ":androidApp:detekt",
    )
}
