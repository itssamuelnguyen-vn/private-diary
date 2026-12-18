import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.HostTestBuilder
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.w3c.dom.Element

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Type-safe Navigation Compose routes.
    alias(libs.plugins.kotlin.serialization)
    // Room compiler (SPEC 3) and the exported schema JSON, committed under androidApp/schemas.
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

room {
    schemaDirectory("$projectDir/schemas")
}

// SPEC 9.3: the release build is signed with the owner's own release key (PKCS12), kept outside the repository.
// keystore.properties (repository root, git-ignored) names only the file (storeFile) and the alias (keyAlias); the
// password comes only from the environment (PD_RELEASE_KEY_PASSWORD), which tool/build_apk.ps1 sets for one Gradle run.
// -PunsignedRelease builds release APKs without any signature: CI only, never installed (SPEC 9.3). Without the key and
// without that flag a release build fails ([checkReleaseKey]); it never falls back to the debug key.
val releaseKey: Properties? = rootProject.file("keystore.properties").takeIf { it.isFile }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }
val releaseKeyPassword: String? = providers.environmentVariable("PD_RELEASE_KEY_PASSWORD").orNull
// Only "true", and only on CI (GitHub sets CI=true): a stray flag on the owner's machine never yields an unsigned build.
val unsignedRelease = providers.gradleProperty("unsignedRelease").orNull == "true" &&
    providers.environmentVariable("CI").orNull == "true"

android {
    namespace = "app.privatediary"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "app.privatediary"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        // Raised with every APK handed out, so a new one always installs over the old (1 was 0.0.1).
        versionCode = 2
        versionName = "1.0.0"
        // Refuses to run unless the app under test is a debug or benchmark build (never the release package).
        testInstrumentationRunner = "app.privatediary.GuardedTestRunner"
        // JNA also ships .so files for armeabi/mips/x86 (old devices): package only the ABIs still in use.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // SPEC 2.4: two builds. The offline build compiles no sync code and has no network permission.
    flavorDimensions += "net"
    productFlavors {
        create("full") { dimension = "net" }
        create("offline") { dimension = "net" }
    }

    signingConfigs {
        if (releaseKey != null && releaseKeyPassword != null && !unsignedRelease) {
            create("release") {
                storeFile = file(checkNotNull(releaseKey.getProperty("storeFile")) { "keystore.properties: storeFile" })
                storeType = "pkcs12"
                keyAlias = checkNotNull(releaseKey.getProperty("keyAlias")) { "keystore.properties: keyAlias" }
                // PKCS12 keeps one password for the store and its key.
                storePassword = releaseKeyPassword
                keyPassword = releaseKeyPassword
            }
        }
    }

    // Debug and benchmark builds get their own application ID (owner, 2026-12-18): they install next to the release app,
    // keep their data apart, and tests, run-as and pm clear never reach the release package. The release ID never
    // changes (VerifyManifestTask checks both).
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            // The owner's release key (see releaseKey above); null leaves the APK unsigned, which checkReleaseKey
            // allows only with -PunsignedRelease.
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // For timing on the phone only (SPEC 10.4): like release (not debuggable, so ART runs it as it runs the app),
        // but without R8, so the instrumented tests can still reach the app classes they call. Never shipped.
        // Instrumented tests use it only when asked: -PtestBuildType=benchmark.
        create("benchmark") {
            initWith(getByName("release"))
            isDebuggable = false
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            applicationIdSuffix = ".benchmark"
        }
    }
    // Review fix-separate-debug-packages #4: a connected test run uninstalls the tested app afterwards, so it may only
    // test the debug or benchmark build, never the release app that holds the real diary.
    val testBuildTypeName = providers.gradleProperty("testBuildType").getOrElse("debug")
    require(testBuildTypeName in setOf("debug", "benchmark")) {
        "-PtestBuildType=$testBuildTypeName: phone tests run only on the debug or benchmark build"
    }
    testBuildType = testBuildTypeName

    // SPEC 9.1: the screen-capture switch of the UI audit exists only in src/debug; release and benchmark share the
    // stand-in in src/noCapture (no marker name, never allows capture). Owner, 2026-12-18: debug and benchmark share the
    // "test build" banner in src/testBuilds; release has a stand-in in src/release (no banner, no string).
    sourceSets.getByName("release") { kotlin.directories.add("src/noCapture/kotlin") }
    sourceSets.getByName("benchmark") {
        kotlin.directories.add("src/noCapture/kotlin")
        kotlin.directories.add("src/testBuilds/kotlin")
        res.directories.add("src/testBuilds/res")
    }
    sourceSets.getByName("debug") {
        kotlin.directories.add("src/testBuilds/kotlin")
        res.directories.add("src/testBuilds/res")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Vietnamese (default) and English only (docs/design/android-ui.md section 6): library strings in other
    // languages are dropped, so a phone set to another language never shows a third one.
    androidResources { localeFilters += listOf("vi", "en") }

    buildFeatures {
        compose = true
        // BuildConfig.DEBUG gates the debug-only screen-capture switch (SPEC 9.1).
        buildConfig = true
    }

    testOptions {
        unitTests.all {
            // Java 25 warns about native access (Robolectric's native runtime) unless the test JVM allows it.
            it.jvmArgs("--enable-native-access=ALL-UNNAMED")
            it.useJUnit()
            // Bounded, so the heaps of CI (Gradle, Kotlin daemon, test JVMs) fit the runner's RAM; also kind to the
            // laptop. Without it a test JVM may take a quarter of the machine's RAM.
            it.maxHeapSize = "1536m"
        }
        // Robolectric + Compose UI tests on the JVM (phase 2b): they need the merged resources.
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkReleaseBuilds = true
        checkDependencies = true
        lintConfig = file("lint.xml")
    }
}

dependencies {
    implementation(project(":shared"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.datastore.preferences)
    // SPEC 2.2, 7.3: the automatic backup right after a lock (approved for phase 4b).
    implementation(libs.androidx.work.runtime)
    implementation(libs.zxcvbn)
    implementation(libs.koin.android)
    implementation(libs.koin.compose)
    implementation(libs.kotlinx.serialization.json)

    // SPEC 3, 6.2: Room on SQLCipher (raw key derived from the DEK).
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.paging)
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)
    // SPEC 2.2: Markdown rendered with Compose (no WebView, SPEC 9.1).
    implementation(libs.markdown.renderer.m3)
    ksp(libs.androidx.room.compiler)
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.sqlite)

    testImplementation(libs.junit)
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.paging.testing)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(kotlin("test"))
    androidTestImplementation(libs.kotlinx.coroutines.test)
    // MigrationTestHelper (SPEC 3.1: every schema version has a migration test), same version as Room.
    androidTestImplementation(libs.androidx.room.testing)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// ---------------------------------------------------------------------------------------------
// SPEC 9.1: the merged manifest. Its permissions must match the section 2.4 table EXACTLY (permissions-allowlist.txt;
// an unexpected permission, added by a library, or a missing one fails). Only the components of [exportedComponents]
// may be exported, each with the permission named there, and nothing of the app goes into an Android backup.
// ---------------------------------------------------------------------------------------------
abstract class VerifyManifestTask : DefaultTask() {
    /** The exported components SPEC 9.1 allows, and the permission a caller must hold ("" for none). */
    private val exportedComponents = mapOf(
        "app.privatediary.MainActivity" to "",
        "app.privatediary.ReceivePackageActivity" to "",
        "androidx.work.impl.background.systemjob.SystemJobService" to "android.permission.BIND_JOB_SERVICE",
    )

    /** The release build's application ID; debug and benchmark add ".debug" and ".benchmark". */
    private val RELEASE_ID = "app.privatediary"

    /** ui-test-manifest (debugImplementation, for the Compose tests) adds its host activity: debug builds only. */
    private val debugOnlyComponents = mapOf("androidx.activity.ComponentActivity" to "")

    /** Attributes of <application> (SPEC 9.1, T4): no backup by Android, in the cloud or to a new phone. */
    private val applicationAttributes = mapOf(
        "allowBackup" to "false",
        "fullBackupContent" to "false",
        "dataExtractionRules" to "@xml/data_extraction_rules",
    )

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val allowlist: RegularFileProperty

    @get:Input
    abstract val flavor: Property<String>

    @get:Input
    abstract val applicationId: Property<String>

    @get:Input
    abstract val buildType: Property<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val expected = allowlist.get().asFile.readLines()
            .map { it.substringBefore('#').trim() }
            .filter { it.isNotEmpty() }
            .map { line -> line.split(Regex("\\s+"), limit = 2).let { it[0] to it[1] } }
            .filter { (scope, _) -> scope == "all" || scope == flavor.get() }
            .map { (_, perm) -> perm.replace("\${applicationId}", applicationId.get()) }
            .toSortedSet()

        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(mergedManifest.get().asFile)
        val androidNs = "http://schemas.android.com/apk/res/android"
        val actual = sortedSetOf<String>()
        for (tag in listOf("uses-permission", "uses-permission-sdk-23")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                actual += (nodes.item(i) as Element).getAttributeNS(androidNs, "name")
            }
        }

        val unexpected = actual - expected
        val missing = expected - actual
        val exported = exportedProblems(doc, androidNs)
        val application = doc.getElementsByTagName("application").item(0) as Element
        val backup = applicationAttributes.filter { (name, value) -> application.getAttributeNS(androidNs, name) != value }
        val id = applicationId.get()
        // Owner, 2026-12-18: only the release build is app.privatediary; every other build type has its own suffix.
        val expectedId = if (buildType.get() == "release") RELEASE_ID else "$RELEASE_ID.${buildType.get()}"
        if (id != expectedId) {
            throw GradleException("Application ID of the ${buildType.get()} build is $id; it must be $expectedId.")
        }
        val text = buildString {
            appendLine("flavor=${flavor.get()}")
            appendLine("actual=$actual")
            appendLine("expected=$expected")
            appendLine("exportedProblems=$exported")
            appendLine("backupAttributesWrong=${backup.keys}")
        }
        report.get().asFile.writeText(text)
        if (exported.isNotEmpty()) {
            throw GradleException(
                "Merged manifest (${flavor.get()}) exports what SPEC 9.1 does not allow: $exported\n" +
                    "  Remove it with tools:node=\"remove\" or set android:exported=\"false\".",
            )
        }
        if (backup.isNotEmpty()) {
            throw GradleException("Merged manifest (${flavor.get()}): <application> must have $backup (SPEC 9.1).")
        }
        if (unexpected.isNotEmpty() || missing.isNotEmpty()) {
            throw GradleException(
                "Merged manifest permissions (${flavor.get()}) do not match SPEC 2.4.\n" +
                    "  Unexpected: $unexpected\n  Missing: $missing\n" +
                    "  Remove unexpected ones with tools:node=\"remove\", or (after asking the project owner) add " +
                    "them to permissions-allowlist.txt with a reason.",
            )
        }
    }

    /**
     * Every exported component that is not allowed, or lacks its permission. A component with an intent filter and no
     * android:exported counts as exported, as it was before Android 12.
     */
    private fun exportedProblems(doc: org.w3c.dom.Document, androidNs: String): List<String> {
        val problems = mutableListOf<String>()
        for (tag in listOf("activity", "activity-alias", "service", "receiver", "provider")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val node = nodes.item(i) as Element
                val flag = node.getAttributeNS(androidNs, "exported")
                // Anything but "false" (a resource reference too) counts as exported.
                val exported = flag.isNotEmpty() && flag != "false" ||
                    flag.isEmpty() && node.getElementsByTagName("intent-filter").length > 0
                if (tag == "provider" && node.getAttributeNS(androidNs, "grantUriPermissions") == "true") {
                    problems += "provider ${node.getAttributeNS(androidNs, "name")} grants URI permissions"
                }
                if (!exported) continue
                val name = node.getAttributeNS(androidNs, "name")
                val permission = exportedComponents[name] ?: debugOnlyComponents[name]?.takeIf { buildType.get() == "debug" }
                when {
                    permission == null -> problems += "$tag $name"
                    node.getAttributeNS(androidNs, "permission") != permission -> problems += "$tag $name lacks $permission"
                }
            }
        }
        return problems
    }
}

// SPEC 9.3: Robolectric runs offline. Its Android jars come through Gradle (libs.versions.toml, robolectricSdk*), so
// their checksums are verified; they are copied into one folder, where Robolectric looks for them by file name.
// One configuration per SDK: in a single one, Gradle would keep only the highest version of the module.
val robolectricSdks = listOf(libs.robolectric.sdk32, libs.robolectric.sdk33, libs.robolectric.sdk34, libs.robolectric.sdk36)
    .mapIndexed { i, sdk ->
        configurations.create("robolectricSdk$i") { isTransitive = false }.also { dependencies.add(it.name, sdk) }
    }
val robolectricJars = tasks.register<Sync>("robolectricJars") {
    from(robolectricSdks)
    into(layout.buildDirectory.dir("robolectric"))
}
tasks.withType<Test>().configureEach {
    dependsOn(robolectricJars)
    val folder = robolectricJars.map { it.destinationDir.absolutePath }
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            listOf("-Drobolectric.offline=true", "-Drobolectric.dependency.dir=${folder.get()}")
        },
    )
}

// SPEC 9.1: release unit tests run only the release-only checks (src/testRelease); the shared JVM UI tests need the
// debug-only test manifest. Benchmark builds are for timing on the phone and get no unit tests.
androidComponents {
    beforeVariants(selector().withBuildType("benchmark")) { variant ->
        variant.hostTests[HostTestBuilder.UNIT_TEST_TYPE]?.enable = false
    }
}
tasks.withType<Test>().matching { it.name.endsWith("ReleaseUnitTest") }.configureEach {
    filter { includeTestsMatching("app.privatediary.security.ReleaseAlwaysSecureTest") }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val task = tasks.register<VerifyManifestTask>("verify${name}Permissions") {
            group = "verification"
            description = "Checks the merged manifest of $name: permissions (SPEC 2.4), exports and backup (SPEC 9.1)."
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            allowlist.set(layout.projectDirectory.file("permissions-allowlist.txt"))
            flavor.set(variant.flavorName.orEmpty())
            applicationId.set(variant.applicationId)
            buildType.set(variant.buildType.orEmpty())
            report.set(layout.buildDirectory.file("reports/permissions/${variant.name}.txt"))
        }
        tasks.named("check") { dependsOn(task) }
    }
}

// Review fix-separate-debug-packages #1: AGP adds uninstall<Variant> for release too (and uninstallAll runs it), which
// would delete the release app and the real diary on the phone. They fail before they act.
tasks.matching { it.name.startsWith("uninstall") && it.name.endsWith("Release") }.configureEach {
    doFirst {
        throw GradleException("$name refused: uninstalling the release app deletes the real diary (owner, 2026-12-18).")
    }
}

// ---------------------------------------------------------------------------------------------
// SPEC 9.1, 9.3 (T3): no third-party SDK that sends data (analytics, crash reports, ads, Firebase, Play services)
// among the release runtime dependencies, transitive ones included.
// ---------------------------------------------------------------------------------------------
abstract class VerifyNoTrackersTask : DefaultTask() {
    /** group:name:version of every module the release build packages. */
    @get:Input
    abstract val modules: ListProperty<String>

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun verify() {
        val forbidden = listOf(
            "com.google.firebase", "com.google.android.gms", "com.google.android.datatransport", "com.google.android.play",
            "com.crashlytics", "io.fabric", "io.sentry", "com.bugsnag", "com.instabug", "com.microsoft.appcenter",
            "com.appsflyer", "com.adjust", "com.facebook", "com.mixpanel", "com.amplitude", "com.segment",
            "com.onesignal", "com.applovin", "com.unity3d.ads", "com.ironsource", "com.yandex", "com.flurry",
        )
        val all = modules.get().sorted()
        report.get().asFile.writeText(all.joinToString("\n"))
        val found = all.filter { module -> forbidden.any { module == it || module.startsWith("$it.") || module.startsWith("$it:") } }
        if (found.isNotEmpty()) throw GradleException("Release dependencies that may send data (SPEC 9.1): $found")
    }
}

fun ResolvedComponentResult.allModules(seen: MutableSet<ResolvedComponentResult> = mutableSetOf()): List<String> {
    if (!seen.add(this)) return emptyList()
    val here = listOfNotNull(moduleVersion?.let { "${it.group}:${it.name}:${it.version}" })
    return here + dependencies.filterIsInstance<ResolvedDependencyResult>().flatMap { it.selected.allModules(seen) }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val task = tasks.register<VerifyNoTrackersTask>("verify${name}Dependencies") {
            group = "verification"
            description = "Checks that the release build of $name packages no SDK that sends data (SPEC 9.1)."
            modules.set(variant.runtimeConfiguration.incoming.resolutionResult.rootComponent.map { it.allModules() })
            report.set(layout.buildDirectory.file("reports/dependencies/${variant.name}.txt"))
        }
        tasks.named("check") { dependsOn(task) }
    }
}

// SPEC 9.3: a release APK is signed with the release key, or explicitly unsigned (-PunsignedRelease, CI only).
val checkReleaseKey = tasks.register("checkReleaseKey") {
    group = "verification"
    description = "Fails a release build that has no release key and no -PunsignedRelease (SPEC 9.3)."
    val keyFile = releaseKey?.getProperty("storeFile")?.let { file(it) }
    val problem = when {
        unsignedRelease -> null
        releaseKey == null -> "keystore.properties is missing at the repository root (README, \"Release key\")"
        keyFile == null || !keyFile.isFile -> "the key file named by keystore.properties (storeFile) does not exist"
        releaseKey.getProperty("keyAlias").isNullOrBlank() -> "keystore.properties has no keyAlias"
        releaseKeyPassword.isNullOrEmpty() -> "no password for the release key: build with tool/build_apk.ps1, which asks for it"
        else -> null
    }
    doLast {
        if (problem != null) {
            throw GradleException("Release build refused: $problem. No fallback to the debug key (SPEC 9.3).")
        }
    }
}
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        tasks.matching { it.name == "package$name" || it.name == "sign${name}Bundle" }.configureEach {
            dependsOn(checkReleaseKey)
        }
    }
}
