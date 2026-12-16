package app.privatediary.ui.settings

import androidx.annotation.RawRes
import app.privatediary.R

/**
 * Open source in the app: [groups] are the Maven groups it covers (a prefix, up to a dot). Written by hand, so that no
 * library is added for it; LicensesTest fails when a dependency is missing here.
 */
internal class OpenSource(val name: String, val license: String, @param:RawRes val text: Int, val groups: List<String>)

private const val APACHE = "Apache License 2.0"
private const val MIT = "MIT License"
private const val OFL = "SIL Open Font License 1.1"

internal val OPEN_SOURCE: List<OpenSource> = listOf(
    OpenSource("AndroidX, Jetpack Compose, Room", APACHE, R.raw.license_apache_2_0, listOf("androidx")),
    OpenSource(
        "Kotlin, kotlinx",
        APACHE,
        R.raw.license_apache_2_0,
        listOf("org.jetbrains.kotlin", "org.jetbrains.kotlinx"),
    ),
    OpenSource(
        "Compose Multiplatform",
        APACHE,
        R.raw.license_apache_2_0,
        listOf("org.jetbrains.compose", "org.jetbrains.androidx"),
    ),
    OpenSource("Okio", APACHE, R.raw.license_apache_2_0, listOf("com.squareup.okio")),
    OpenSource("Stately", APACHE, R.raw.license_apache_2_0, listOf("co.touchlab")),
    OpenSource("Guava ListenableFuture", APACHE, R.raw.license_apache_2_0, listOf("com.google.guava")),
    OpenSource("JSpecify", APACHE, R.raw.license_apache_2_0, listOf("org.jspecify")),
    OpenSource("Koin", APACHE, R.raw.license_apache_2_0, listOf("io.insert-koin")),
    OpenSource("Multiplatform Markdown Renderer", APACHE, R.raw.license_apache_2_0, listOf("com.mikepenz")),
    OpenSource("JetBrains Markdown", APACHE, R.raw.license_apache_2_0, listOf("org.jetbrains")),
    OpenSource("Java Native Access (JNA)", APACHE, R.raw.license_apache_2_0, listOf("net.java.dev.jna")),
    OpenSource("libffi (JNA)", MIT, R.raw.license_libffi, emptyList()),
    OpenSource("SQLCipher", "BSD, Zetetic LLC", R.raw.license_sqlcipher, listOf("net.zetetic")),
    OpenSource("OpenSSL (SQLCipher)", APACHE, R.raw.license_apache_2_0, emptyList()),
    OpenSource("libsodium", "ISC License", R.raw.license_libsodium, emptyList()),
    OpenSource("Lazysodium", "Mozilla Public License 2.0", R.raw.license_mpl_2_0, listOf("com.goterl")),
    OpenSource("Noise-Java", MIT, R.raw.license_noise_java, listOf("org.signal.forks")),
    OpenSource("zxcvbn4j", MIT, R.raw.license_zxcvbn4j, listOf("com.nulab-inc")),
    OpenSource("Be Vietnam Pro", OFL, R.raw.ofl_bevietnampro, emptyList()),
    OpenSource("Lora", OFL, R.raw.ofl_lora, emptyList()),
)
