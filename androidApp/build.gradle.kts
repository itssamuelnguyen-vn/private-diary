import com.android.build.api.artifact.SingleArtifact
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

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
        versionCode = 1
        versionName = "0.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // JNA còn kèm .so cho armeabi/mips/x86 (máy đời cũ): chỉ đóng gói các ABI còn dùng.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }

    // SPEC 2.4: hai bản build. Bản offline không biên dịch module sync và không có quyền mạng.
    flavorDimensions += "net"
    productFlavors {
        create("full") { dimension = "net" }
        create("offline") { dimension = "net" }
    }

    buildTypes {
        release {
            // Ký bằng debug key cục bộ (~/.android/debug.keystore, ngoài repo) để APK mới cài đè được APK cũ.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures { compose = true }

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

    // Giai đoạn 0 chỉ dùng để chứng minh SQLCipher có FTS5; Room đến giai đoạn 2.
    implementation(libs.sqlcipher.android)
    implementation(libs.androidx.sqlite)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(kotlin("test"))
}

// ---------------------------------------------------------------------------------------------
// SPEC 9.1: quyền trong manifest sau khi merge phải khớp ĐÚNG bảng mục 2.4.
// Danh sách cho phép nằm ở permissions-allowlist.txt; quyền lạ (thư viện tự thêm) hoặc thiếu quyền → fail.
// ---------------------------------------------------------------------------------------------
abstract class VerifyPermissionsTask : DefaultTask() {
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
        val text = buildString {
            appendLine("flavor=${flavor.get()}")
            appendLine("actual=$actual")
            appendLine("expected=$expected")
        }
        report.get().asFile.writeText(text)
        if (unexpected.isNotEmpty() || missing.isNotEmpty()) {
            throw GradleException(
                "Quyền trong merged manifest (${flavor.get()}) không khớp SPEC 2.4.\n" +
                    "  Quyền lạ: $unexpected\n  Thiếu: $missing\n" +
                    "  Gỡ quyền lạ bằng tools:node=\"remove\" hoặc (sau khi hỏi chủ dự án) thêm vào " +
                    "permissions-allowlist.txt kèm lý do.",
            )
        }
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val task = tasks.register<VerifyPermissionsTask>("verify${name}Permissions") {
            group = "verification"
            description = "Kiểm tra quyền trong merged manifest của $name khớp SPEC 2.4."
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
            allowlist.set(layout.projectDirectory.file("permissions-allowlist.txt"))
            flavor.set(variant.flavorName.orEmpty())
            applicationId.set(variant.applicationId)
            report.set(layout.buildDirectory.file("reports/permissions/${variant.name}.txt"))
        }
        tasks.named("check") { dependsOn(task) }
    }
}
