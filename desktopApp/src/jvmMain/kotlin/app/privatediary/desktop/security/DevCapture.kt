package app.privatediary.desktop.security

/**
 * Development only (SPEC 9.2): lets screenshots see the app windows, so the desktop UI can be checked from screenshots
 * on the test machine. Capture exclusion is lifted only when BOTH system properties are "true":
 * - [ALLOW_CAPTURE], the developer's opt-in: `gradlew.bat :desktopApp:run -Dprivatediary.dev.allowCapture=true`;
 * - [DEV_RUN], set by the `:desktopApp:run` task only (desktopApp/build.gradle.kts).
 * A packaged app has neither: verifyPortableLauncher, verifyMsiJvmOptions and install.ps1 refuse any
 * `privatediary.dev.*` property in its launcher. While capture is allowed the window shows a warning line.
 *
 * Any development run ([isDevelopmentRun]) also keeps its own data directory, `%LOCALAPPDATA%\PrivateDiary-dev`
 * ([DataDirectory.locate]), so it never opens or changes the installed app's diary.
 */
object DevCapture {
    const val ALLOW_CAPTURE: String = "privatediary.dev.allowCapture"
    const val DEV_RUN: String = "privatediary.dev.run"

    /** Decided once per process, from the system properties. */
    val allowed: Boolean by lazy { isAllowed(System::getProperty) }

    /** Decided once per process: this is a development run ([isDevelopmentRun]). */
    val developmentRun: Boolean by lazy { isDevelopmentRun(System::getProperty) }

    /**
     * A `gradlew run` development run ([DEV_RUN]), or any process given the capture opt-in ([ALLOW_CAPTURE]): either
     * one exactly "true". The packaged app has neither.
     */
    fun isDevelopmentRun(property: (String) -> String?): Boolean =
        property(DEV_RUN) == "true" || property(ALLOW_CAPTURE) == "true"

    /**
     * One line on stderr, in a development run only: the packaged app writes nothing anywhere (SPEC 9.3, exception for
     * the error type, its stack frames and Windows result codes; never a message, a path or any text of the diary).
     * The one place of the app that may write to the console (NoConsoleOutputTest).
     */
    fun printLine(text: String) {
        if (developmentRun) System.err.println(text)
    }

    /** True only for a development run ([DEV_RUN]) with the opt-in ([ALLOW_CAPTURE]), both exactly "true". */
    fun isAllowed(property: (String) -> String?): Boolean =
        property(DEV_RUN) == "true" && property(ALLOW_CAPTURE) == "true"
}
