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
