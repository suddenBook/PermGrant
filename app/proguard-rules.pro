# PermGrant surgical R8 keep rules

# libsu RootService entry point instantiated via reflection in the root process
-keep class io.github.suddenbook.permgrant.root.service.PermGrantRootService {
    public <init>();
}

# AIDL interfaces and Stubs used for UI <-> RootService IPC
-keep class io.github.suddenbook.permgrant.ipc.** { *; }

# Kotlinx Serialization serializers for IPC DTOs and Navigation 3 NavKey state saving
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class io.github.suddenbook.permgrant.model.**, io.github.suddenbook.permgrant.ui.navigation.PermGrantDestination** {
    *** Companion;
}
-keepclasseswithmembers class io.github.suddenbook.permgrant.model.**, io.github.suddenbook.permgrant.ui.navigation.PermGrantDestination** {
    kotlinx.serialization.KSerializer serializer(...);
}
