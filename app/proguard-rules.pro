# Receivers chamados pelo sistema
-keep class com.odorizzi.olhovivo.update.UpdateInstallReceiver { *; }
-keep class com.odorizzi.olhovivo.update.AppUpdatedReceiver { *; }

# SDK da nuvem P2P (FunSDK / JFTech): usa JNI e reflexão
-keep class com.lib.** { *; }
-keep class com.basic.** { *; }
-keep class com.manager.** { *; }
-keep class com.video.** { *; }
-keep class com.xm.** { *; }
-keep class com.xmgl.** { *; }
-keep class com.xmcloud.** { *; }
-keep class com.utils.** { *; }
-keep class com.vatics.** { *; }
-keep class com.inuker.** { *; }
-keep class com.constant.** { *; }
-keep class demo.xm.com.libxmfunsdk.** { *; }
-keep class com.alibaba.fastjson.** { *; }
-dontwarn **

# Vigia com IA
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.protobuf.** { *; }
-keep class com.anthropic.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class kotlin.Metadata { *; }
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod
-keep class kotlin.reflect.** { *; }
-keep class kotlin.Metadata { *; }
