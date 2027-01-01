# WithFam Android R8 / ProGuard rules
# Applied to `release` and `pilot` build types alongside proguard-android-optimize.txt.

# Preserve source file & line numbers for readable crash reports (Play Console / logcat).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Required for Gson, Retrofit, coroutines, and annotation-based serialization.
-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions,*Annotation*
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,AnnotationDefault

# Native / JNI entry points (Mapbox, Mappls, LiteRT/TFLite).
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Gson reflection safety (Mappls REST models & internal SDK responses).
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-dontwarn com.google.gson.**

# Mappls REST APIs & GeoJSON DTOs (Retrofit + Gson reflect over model fields at runtime).
-keep class com.mappls.sdk.geojson.** { *; }
-keep class com.mappls.sdk.services.account.** { *; }
-keep class com.mappls.sdk.services.api.**.models.** { *; }
-keep class com.mappls.sdk.services.api.**$*Response { *; }
-keep class com.mappls.sdk.services.api.autosuggest.model.** { *; }
-keep class com.mappls.sdk.services.api.directions.models.** { *; }
-keep class com.mappls.sdk.services.api.distance.models.** { *; }
-keep class com.mappls.sdk.services.api.nearby.model.** { *; }
-keep class com.mappls.sdk.services.api.placedetail.model.** { *; }
-keep class com.mappls.sdk.services.api.reversegeocode.model.** { *; }
-keep class com.mappls.sdk.services.api.alongroute.model.** { *; }
-keep class com.mappls.sdk.services.api.textsearch.model.** { *; }
-dontwarn com.mappls.**

# Retrofit 2 (used transitively by Mappls REST APIs).
-keepattributes Signature,InnerClasses,EnclosingMethod
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn retrofit2.**
-dontwarn javax.annotation.**

# OkHttp / Okio optional TLS provider warnings.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Google AI Edge LiteRT / TensorFlow Lite JNI classes (on-device travel mode model).
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn org.tensorflow.lite.**
-dontwarn com.google.ai.edge.litert.**

# Mapbox optional warnings (consumer rules are bundled in the AAR).
-dontwarn com.mapbox.**

# Keep enum values & valueOf (safety for Compose/reflection helpers).
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep WithFam crypto/Parcelable classes free of signature surprises.
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# Strip verbose debug logs in release/pilot builds? Keep Warn/Error/Info intact for field diagnostics.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
