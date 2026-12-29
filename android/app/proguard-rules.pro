# NewPipe Extractor runs YouTube's own JavaScript with Rhino, which finds its parts by name.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassCompiler
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-dontwarn org.mozilla.javascript.tools.**
-dontwarn org.mozilla.javascript.engine.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
# Readable crash reports.
-keepattributes SourceFile,LineNumberTable
