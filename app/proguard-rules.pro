# HybridNest R8 / ProGuard configuration.
# Baseline optimizations, standard attributes, Parcelable, and native method rules
# are provided by AGP's proguard-android-optimize.txt and library consumer rules.

# JNI native method declarations (Kotlin/Java -> C++ in libhybridvpn.so)
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# C++ -> JVM JNI callbacks invoked via FindClass / GetStaticMethodID / GetMethodID
# in app/src/main/cpp/native-lib.cpp
-keep class dev.rouzbeh.hybridvpn.service.VpnStateManager {
    public static void updateStateFromNative(int);
    public static void updateStateFromNativeForSession(int, long);
}

-keep class dev.rouzbeh.hybridvpn.service.HybridVpnService {
    public void protectSocket(int);
    private int establishTunNative(java.lang.String, java.lang.String, long);
}

# Preserve Go/Gomobile Xray runtime bindings packaged in app/libs/libv2ray.aar
# (libv2ray.aar also ships consumer proguard.txt keeping go.** and libv2ray.**)
-keep class libv2ray.** { *; }
-keep class go.** { *; }

# Firebase Components discovery (used by ML Kit Barcode Scanning) instantiates
# ComponentRegistrar implementations via zero-arg constructor reflection.
-keep class * implements com.google.firebase.components.ComponentRegistrar
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
