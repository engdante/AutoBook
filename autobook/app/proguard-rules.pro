# JNI-backed classes: field names and constructors are read from native code.
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keep class com.github.csukuangfj.piper.phonemize.** { *; }

# pdfbox-android optional dependencies
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-keep class com.tom_roush.pdfbox.** { *; }
-keep class com.tom_roush.fontbox.** { *; }

# jsoup optional re2j
-dontwarn com.google.re2j.**

# JNI bridge to LAME
-keepclasseswithmembernames class * { native <methods>; }
-keep class com.audiobook.reader.export.Mp3Encoder { *; }
