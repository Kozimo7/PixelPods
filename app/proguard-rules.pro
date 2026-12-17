-keep class org.lsposed.hiddenapibypass.** { *; }
-dontwarn org.lsposed.hiddenapibypass.**

# Preserve BluetoothSocket & BluetoothDevice reflection lookups
-keepclassmembers class android.bluetooth.BluetoothSocket { *; }
-keepclassmembers class android.bluetooth.BluetoothDevice { *; }

# R8 full-mode fixes for transitive Glance 1.1.1 -> WorkManager 2.7.1 -> Room 2.2.5
# whose bundled consumer ProGuard rules omit <init>(), stripping reflective constructors.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep class * extends androidx.work.InputMerger {
    <init>();
}
-keep public class * extends androidx.glance.appwidget.action.ActionCallback {
    <init>();
}

# Keep GlanceAppWidget canonical class name stable across upgrades (persisted by GlanceAppWidgetManager)
-keepnames class com.pixelpods.app.widget.PixelPodsWidget
