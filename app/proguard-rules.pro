# PermGrant surgical R8 keep rules

# libsu RootService entry point instantiated via reflection in the root process
-keep class io.github.permgrant.root.service.PermGrantRootService {
    public <init>();
}

# AIDL interfaces and Stubs used for UI <-> RootService IPC
-keep class io.github.permgrant.ipc.** { *; }

# Kotlinx Serialization serializers for IPC DTOs
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class io.github.permgrant.model.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.permgrant.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
