# AIM SDK consumer rules are packaged inside the AAR; keep JNI-facing classes explicitly too.
-keep class im.aim.sdk.AimResultCallback { *; }
-keep class im.aim.sdk.AimNative { *; }
-keep class im.aim.sdk.AimEventCallback { *; }
-keep class im.aim.sdk.AimEngineCallback { *; }
-keep class com.aim.core.model.** { *; }
-keepattributes *Annotation*, InnerClasses, Signature

# Logto SDK / logback 的可选集成（微信 SDK、JMX、Servlet、JNDI 等）未打包进 App，忽略缺失类告警。
-dontwarn com.tencent.mm.**
-dontwarn ch.qos.logback.**
-dontwarn javax.**
-dontwarn java.lang.management.**
-dontwarn org.codehaus.janino.**
-dontwarn sun.reflect.**
-dontwarn org.slf4j.**
# AgentWeb 可选支付/下载集成（支付宝 SDK、download.library）未打包进 App，忽略缺失类告警。
-dontwarn com.alipay.**
-dontwarn com.download.**
