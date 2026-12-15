# SD MUSIC ProGuard / R8 Rules
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class com.sdmusic.app.data.model.** { *; }
-keep class com.sdmusic.app.data.auth.** { *; }
-keep class com.sdmusic.app.data.prefs.** { *; }
-keep class com.sdmusic.app.data.firestore.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
