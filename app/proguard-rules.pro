# SD MUSIC ProGuard / R8 Rules
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class com.sdmusic.app.data.model.** { *; }
-keep class com.sdmusic.app.data.auth.** { *; }
-keep class com.sdmusic.app.data.prefs.** { *; }
-keep class com.sdmusic.app.data.firestore.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**

# Strip verbose, debug, and info logging from release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static boolean isLoggable(...);
}
