-keep class org.lsposed.hiddenapibypass.** { *; }
-dontwarn org.lsposed.hiddenapibypass.**

# Preserve BluetoothSocket & BluetoothDevice reflection lookups
-keepclassmembers class android.bluetooth.BluetoothSocket { *; }
-keepclassmembers class android.bluetooth.BluetoothDevice { *; }
