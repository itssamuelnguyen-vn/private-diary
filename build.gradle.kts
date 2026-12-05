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
}

// Fast local gate while working (CONVENTION §1.2, §2.7, §5): compile, detekt and unit tests of every module; androidApp
// in the fullDebug variant only (its instrumented tests are compiled, not run). No Android Lint, no offline flavor, no
// release build: `check` runs everything before a push, and CI runs `check` again.
tasks.register("quickCheck") {
    group = "verification"
    description = "Compile, detekt and unit tests of every module (androidApp: fullDebug only, no Lint)."
    dependsOn(
        ":shared:compileAndroidMain",
        ":shared:jvmTest",
        ":shared:jvmBackupMemoryTest",
        ":shared:detekt",
        ":desktopApp:jvmTest",
        ":desktopApp:detekt",
        ":androidApp:testFullDebugUnitTest",
        ":androidApp:compileFullDebugAndroidTestKotlin",
        ":androidApp:verifyFullDebugPermissions",
        ":androidApp:detekt",
    )
}
