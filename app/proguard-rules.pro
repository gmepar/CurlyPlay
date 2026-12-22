# Keep Media3 / ExoPlayer classes referenced via reflection
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# Keep Android entry points, custom Views, UI helpers, and receivers
-keep class io.github.gmepar.curlyplay.AppConfig { *; }
-keep class io.github.gmepar.curlyplay.MainActivity { *; }
-keep class io.github.gmepar.curlyplay.BootReceiver { *; }
-keep class io.github.gmepar.curlyplay.ui.CurlyPlayIntroView { *; }
-keep class io.github.gmepar.curlyplay.ui.EqualizerIndicatorView { *; }
-keep class io.github.gmepar.curlyplay.ui.TopSlimLoaderView { *; }
-keep class io.github.gmepar.curlyplay.ui.SignalPulseView { *; }
-keep class io.github.gmepar.curlyplay.ui.SmoothToggleSwitch { *; }
-keep class io.github.gmepar.curlyplay.ui.TvFocusAnimator { *; }
-keep class io.github.gmepar.curlyplay.ui.AccentTheme { *; }
-keep class io.github.gmepar.curlyplay.ui.SurfaceTheme { *; }
-keep class io.github.gmepar.curlyplay.ui.SettingsHubController { *; }
-keep class io.github.gmepar.curlyplay.ui.RecentStripAdapter { *; }
-keep class io.github.gmepar.curlyplay.ui.EpgGridAdapter { *; }
-keep class io.github.gmepar.curlyplay.ui.ChannelScheduleAdapter { *; }
-keep class io.github.gmepar.curlyplay.ui.OnNowAdapter { *; }
-keep class io.github.gmepar.curlyplay.ui.GlobalSearchAdapter { *; }
-keep class io.github.gmepar.curlyplay.ui.SafeLinearLayoutManager { *; }
-keep class io.github.gmepar.curlyplay.ui.VerticalFocusStepper { *; }
-keep class io.github.gmepar.curlyplay.ui.DrawerController { *; }
-keep class io.github.gmepar.curlyplay.ui.KeyInputHandler { *; }
-keep class io.github.gmepar.curlyplay.ui.OverlayCoordinator { *; }
-keep class io.github.gmepar.curlyplay.ui.UpdateFlowController { *; }
-keep class io.github.gmepar.curlyplay.ui.TouchGestureHelper { *; }
-keep class io.github.gmepar.curlyplay.ui.UiSoundEngine { *; }
-keep class io.github.gmepar.curlyplay.ui.MonogramDrawable { *; }
-keep class io.github.gmepar.curlyplay.data.CrashGuard { *; }
-keep class io.github.gmepar.curlyplay.data.CrashLogManager { *; }
-keep class io.github.gmepar.curlyplay.data.UrlSecurityValidator { *; }
-keep class io.github.gmepar.curlyplay.data.DeviceProfile { *; }
-keep class io.github.gmepar.curlyplay.data.SecureCredentialStore { *; }
-keep class io.github.gmepar.curlyplay.data.MemoryHygieneManager { *; }
-keep class io.github.gmepar.curlyplay.data.HealthStatusManager { *; }
-keep class io.github.gmepar.curlyplay.data.RecentChannelsManager { *; }
-keep class io.github.gmepar.curlyplay.data.WatchStatsManager { *; }
-keep class io.github.gmepar.curlyplay.data.PlaylistProfileManager { *; }
-keep class io.github.gmepar.curlyplay.data.XtreamClient { *; }

# Keep Wi-Fi Web Remote & mDNS discovery helpers
-keep class io.github.gmepar.curlyplay.remote.** { *; }

# Keep modular player/audio/network helpers
-keep class io.github.gmepar.curlyplay.player.** { *; }

# Keep data models intact
-keep class io.github.gmepar.curlyplay.model.** { *; }

# Keep ZXing QR encoder
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# Keep AndroidX FileProvider & AudioFX
-keep class androidx.core.content.FileProvider { *; }
-keep class android.media.audiofx.LoudnessEnhancer { *; }
-keep class android.media.audiofx.DynamicsProcessing** { *; }
-dontwarn android.media.audiofx.DynamicsProcessing**

# Keep raw startup sound resource
-keepclassmembers class io.github.gmepar.curlyplay.R$raw {
    public static <fields>;
}

# Strip verbose/debug/info logging in Release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
