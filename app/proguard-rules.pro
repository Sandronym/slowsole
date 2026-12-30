# SlowSole ProGuard / R8 rules (Google Play Release)

# Android 16 Jetpack AppFunctions (keep service entry points & serializable responses)
-keep class com.slowsole.app.tools.SlowSoleAppFunctionService { *; }
-keep class com.slowsole.app.tools.BaseSlowSoleAppFunctionService { *; }
-keep class com.slowsole.app.tools.RadarToolResponse { *; }
-keep class com.slowsole.app.tools.DrivingStatusResponse { *; }
-keep class com.slowsole.app.tools.RadarToolReceiver { *; }

# Keep Room entities & DAOs intact
-keep class com.slowsole.app.data.db.** { *; }

# OkHttp optional platform classes
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
