# Default R8/ProGuard rules from proguard-android-optimize.txt are sufficient for this app.

# Apache POI HWPF (legacy .doc reading in DocText): POI resolves
# some of its own classes by name at runtime, so keep the parts
# the .doc path uses from being renamed or stripped.
-keep class org.apache.poi.hwpf.** { *; }
-keep class org.apache.poi.poifs.** { *; }
-keep class org.apache.poi.hpsf.** { *; }
-keep class org.apache.poi.util.** { *; }
