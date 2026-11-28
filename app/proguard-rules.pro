# Keep rules for Bill Simulator (R8 / ProGuard)

# Keep annotated Firebase Firestore POJOs & serialization members
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclassmembers class com.example.cloud.** {
    *;
}
-keep class com.example.cloud.FirestoreBilling { *; }
-keep class com.example.cloud.FirestoreUserPreferences { *; }

# Keep Room entity & generated database classes
-keep class * extends androidx.room.RoomDatabase
-keep class com.example.data.Billing { *; }
-keepclassmembers class com.example.data.Billing { *; }

# Keep Credential Manager / Google Identity reflection classes
-keep class com.google.android.libraries.identity.googleid.** { *; }
-dontwarn com.google.errorprone.annotations.**
