# Keep AudioManager hidden/system reflection methods if OEM exposes surround sound toggles
-keepclassmembers class android.media.AudioManager {
    public *;
}
