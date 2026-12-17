# AIM SDK consumer rules are packaged inside the AAR; keep JNI-facing classes explicitly too.
-keep class im.aim.sdk.AimResultCallback { *; }
-keep class im.aim.sdk.AimNative { *; }
-keep class im.aim.sdk.AimEventCallback { *; }
-keep class im.aim.sdk.AimEngineCallback { *; }
-keep class com.aim.core.model.** { *; }
-keepattributes *Annotation*, InnerClasses, Signature