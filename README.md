# META (Phase 1, not yet compiled or device-tested)

## Get the APK
1. Put these files (including the hidden .github folder) in the root of a new GitHub repository.
2. Open Actions, wait for "Build APK", download the meta-apk artifact and install app-debug.apk.
Or open the folder in Android Studio and Run.

On Android 13+, a sideloaded app may need App info > menu > "Allow restricted settings"
before the two permissions can be granted.

## Test on your phone
- Set First prompt to 1 min, grant both permissions, press Start, use Instagram.
- Check the video pauses, Dismiss returns to it, and a saved answer survives a restart.
- Lock the screen mid-session: time should not accumulate.
- Some phones kill background services; set META's battery use to Unrestricted.
