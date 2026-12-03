# JNA (used by Lazysodium) looks up classes/methods/fields by name through reflection and JNI: never rename or remove them.
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-keep class * implements com.sun.jna.Library { *; }
-keep class * implements com.sun.jna.Callback { *; }
-keep class com.goterl.lazysodium.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# SQLCipher calls back from native code into its own Java classes.
-keep class net.zetetic.database.** { *; }

# SPEC 9.1: R8 removes every android.util.Log call from the release build (there are none today; detekt also bans
# the import), so nothing can ever reach logcat even if a library or future code adds one.
-assumenosideeffects class android.util.Log {
    public static *** v(...);
    public static *** d(...);
    public static *** i(...);
    public static *** w(...);
    public static *** e(...);
    public static *** wtf(...);
    public static *** println(...);
}
