-keep class com.wireguard.** { *; }
-keep class com.turbovpn.pro.vpn.** { *; }
-keep class com.turbovpn.pro.data.model.** { *; }
-keep class com.turbovpn.pro.data.remote.** { *; }

# Preserve Kotlinx Serialization generated serializers & Companion objects in Release R8 builds
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-keepclassmembers class kotlinx.serialization.json.** { *; }
-dontwarn kotlinx.serialization.**
-keep,includedescriptorclasses class com.turbovpn.pro.data.model.**$$serializer { *; }
-keepclassmembers class com.turbovpn.pro.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.turbovpn.pro.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Preserve Retrofit2 & Coroutines suspend service methods
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn kotlin.Unit
-dontwarn retrofit2.Platform
-dontwarn retrofit2.Platform$Java8
-keep class retrofit2.** { *; }
-keepclasseswithmembers class * {
    @retrofit2.http.* <methods>;
}
-keepclassmembers class * {
    @retrofit2.http.* <methods>;
}
-keep interface kotlin.coroutines.Continuation { *; }

# OkHttp3 & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.Nullable
-dontwarn javax.annotation.ParametersAreNonnullByDefault
