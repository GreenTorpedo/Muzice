-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.schabi.newpipe.extractor.**
# Rhino (used by NewPipeExtractor to run YouTube's player JS) references desktop-only APIs.
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn org.mozilla.javascript.engine.**
-keep class org.mozilla.javascript.engine.** { *; }
# NewPipe pulls in jsoup and nanojson.
-dontwarn org.jsoup.**
-keep class com.grack.nanojson.** { *; }
