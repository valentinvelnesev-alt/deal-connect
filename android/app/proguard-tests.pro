# Только для проверок на сжатой сборке: тесты обращаются к этим классам по именам.
-keep class com.dealands.connect.** { *; }
-keep class kotlin.** { *; }
-keep class androidx.test.** { *; }
-keep class org.junit.** { *; }
-keep class androidx.tracing.** { *; }
-dontwarn **
-keep class com.google.zxing.common.BitMatrix { *; }
