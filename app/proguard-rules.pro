# Keep line numbers in crash reports
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Network libraries reference optional logging/SLF4J bindings
-dontwarn org.slf4j.**
-dontwarn jcifs.**
-dontwarn org.apache.commons.net.**
-dontwarn okhttp3.**
-dontwarn okio.**
