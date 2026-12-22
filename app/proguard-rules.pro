# RadarWay R8 / resource-shrinking rules (release build: isMinifyEnabled + isShrinkResources)

# MapLibre GL native SDK: JNI calls back into these Java classes, keep them all.
-keep class org.maplibre.android.** { *; }
-dontwarn org.maplibre.**

# Google Play Services (fused location): the AARs ship their own consumer rules.
-dontwarn com.google.android.gms.**

# kotlinx.coroutines ships its own rules; silence the optional debug agent reference.
-dontwarn kotlinx.coroutines.debug.**

# Readable crash reports: keep line numbers, drop the source file name.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
