# JNA (dùng bởi Lazysodium) tìm class/method/field bằng reflection và JNI theo tên: không được đổi tên/xoá.
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-keep class * implements com.sun.jna.Library { *; }
-keep class * implements com.sun.jna.Callback { *; }
-keep class com.goterl.lazysodium.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# SQLCipher gọi ngược từ native code vào các class Java của nó.
-keep class net.zetetic.database.** { *; }
