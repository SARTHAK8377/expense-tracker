# Room, Compose, WorkManager and Biometric ship their own consumer rules.

# LiteRT-LM is called from native code (JNI): keep its Kotlin side exactly as it is, or a
# shrunk release build can't load the on-device model.
-keep class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**

# Stack traces from testers' phones keep readable file names and line numbers.
-keepattributes SourceFile,LineNumberTable
