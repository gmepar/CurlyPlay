# Keep Media3 / ExoPlayer classes referenced via reflection
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Keep Android entry points, custom Views, UI helpers, and receivers
-keep class com.mytv.hyundai.MainActivity { *; }
-keep class com.mytv.hyundai.BootReceiver { *; }
-keep class com.mytv.hyundai.ui.CurlyPlayIntroView { *; }
-keep class com.mytv.hyundai.ui.EqualizerIndicatorView { *; }
-keep class com.mytv.hyundai.ui.TopSlimLoaderView { *; }
-keep class com.mytv.hyundai.ui.TvFocusAnimator { *; }
-keep class com.mytv.hyundai.ui.AccentTheme { *; }
-keep class com.mytv.hyundai.ui.SurfaceTheme { *; }
-keep class com.mytv.hyundai.ui.SettingsHubController { *; }
-keep class com.mytv.hyundai.ui.RecentStripAdapter { *; }
-keep class com.mytv.hyundai.ui.EpgGridAdapter { *; }
-keep class com.mytv.hyundai.ui.ChannelScheduleAdapter { *; }
-keep class com.mytv.hyundai.ui.OnNowAdapter { *; }
-keep class com.mytv.hyundai.ui.GlobalSearchAdapter { *; }
-keep class com.mytv.hyundai.ui.SafeLinearLayoutManager { *; }
-keep class com.mytv.hyundai.ui.VerticalFocusStepper { *; }
-keep class com.mytv.hyundai.ui.DrawerController { *; }
-keep class com.mytv.hyundai.ui.KeyInputHandler { *; }
-keep class com.mytv.hyundai.ui.UiSoundEngine { *; }
-keep class com.mytv.hyundai.ui.MonogramDrawable { *; }
-keep class com.mytv.hyundai.data.CrashGuard { *; }
-keep class com.mytv.hyundai.data.SecureCredentialStore { *; }
-keep class com.mytv.hyundai.data.MemoryHygieneManager { *; }
-keep class com.mytv.hyundai.data.HealthStatusManager { *; }
-keep class com.mytv.hyundai.data.RecentChannelsManager { *; }
-keep class com.mytv.hyundai.data.WatchStatsManager { *; }
-keep class com.mytv.hyundai.data.PlaylistProfileManager { *; }
-keep class com.mytv.hyundai.data.XtreamClient { *; }

# Keep Wi-Fi Web Remote & mDNS discovery helpers
-keep class com.mytv.hyundai.remote.** { *; }

# Keep modular player/audio/network helpers
-keep class com.mytv.hyundai.player.** { *; }

# Keep data models intact
-keep class com.mytv.hyundai.model.** { *; }

# Keep ZXing QR encoder
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# Keep AndroidX FileProvider & AudioFX
-keep class androidx.core.content.FileProvider { *; }
-keep class android.media.audiofx.LoudnessEnhancer { *; }
-keep class android.media.audiofx.DynamicsProcessing** { *; }
-dontwarn android.media.audiofx.DynamicsProcessing**

# Keep raw startup sound resource
-keepclassmembers class com.mytv.hyundai.R$raw {
    public static <fields>;
}

# Strip verbose/debug/info logging in Release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
