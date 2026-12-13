# Surubim Android — Regras R8 / ProGuard (ofuscacao segura)
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Preserva pontes WebView @JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Preserva Activities, Services, BroadcastReceivers, ContentProviders e Views customizadas
-keep public class * extends android.app.Activity
-keep public class * extends android.app.Application
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.content.ContentProvider
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Preserva Media3 / ExoPlayer e HLS
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Evita warnings de libs opcionais
-dontwarn org.checkerframework.**
-dontwarn com.google.errorprone.**
-dontwarn kotlin.**

# Preserva Workers do WorkManager (atualizacao automatica de catalogo em segundo plano)
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class androidx.work.** { *; }
-dontwarn androidx.work.**
