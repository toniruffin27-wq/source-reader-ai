# JNI looks these classes and their fields up by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }

# PDFBox resolves fonts, filters and optional codecs reflectively.
-keep class com.tom_roush.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**

-dontwarn org.tukaani.xz.**
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
-dontwarn org.jspecify.annotations.**
-dontwarn com.google.re2j.**
