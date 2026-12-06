# ====================================================================
# DEEPNIGHT AMBIENT - R8 FULL MODE KEEP RULES
# ====================================================================

# 1. Native JNI Entry Points (libdnambient.so / NativeAmbientEngine)
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# 2. Gson models deserialized via TypeToken in StationRepository
-keep class com.deepnight.ambient.data.AmbientStation {
    <fields>;
    <init>(...);
}
-keep class com.deepnight.ambient.data.RadioBrowserStationDto {
    <fields>;
    <init>(...);
}

# Note:
# - AmbientDreamService and AmbientPlaybackService are automatically kept by AAPT2 via AndroidManifest.xml.
# - Media3, OkHttp, Gson, Coil, and Jetpack Compose ship their own official consumer R8 rules.
