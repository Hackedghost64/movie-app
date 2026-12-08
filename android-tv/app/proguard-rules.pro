# Keep App & Data Models
-keep class com.kinobox.movie.data.** { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-keepattributes Signature,InnerClasses,EnclosingMethod
-keep class androidx.media3.** { *; }
