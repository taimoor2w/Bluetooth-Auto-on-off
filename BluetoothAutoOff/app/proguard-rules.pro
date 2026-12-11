# Keep AIDL interfaces and Shizuku UserService entry point
-keep class com.bluetoothautooff.app.shizuku.IBluetoothControlService { *; }
-keep class com.bluetoothautooff.app.shizuku.IBluetoothControlService$* { *; }
-keep class com.bluetoothautooff.app.shizuku.ShizukuBluetoothUserService {
    public <init>(...);
    *;
}
-keep class rikka.shizuku.** { *; }

# Keep kotlinx.serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.bluetoothautooff.app.domain.model.**$$serializer { *; }
-keepclassmembers class com.bluetoothautooff.app.domain.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.bluetoothautooff.app.domain.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
