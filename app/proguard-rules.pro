-keep class org.lsposed.hiddenapibypass.** { *; }
-dontwarn org.lsposed.hiddenapibypass.**

# Preserve BluetoothSocket & BluetoothDevice reflection lookups
-keepclassmembers class android.bluetooth.BluetoothSocket { *; }
-keepclassmembers class android.bluetooth.BluetoothDevice { *; }

# Strip verbose, debug, and info log calls in release builds (retain w/e)
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
