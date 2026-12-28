# META (Phases 1-4, not yet compiled or device-tested)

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

## AI and sharing
- Settings > Set up on-device AI (needs a phone that supports Gemini Nano through ML Kit's Prompt API).
- Share text, a link or a screenshot to META to reflect on it. A link alone carries no video content.
- Not included: audio transcription, visual video analysis, restart after reboot.
- Each CI build is signed with a new debug key. To update, export your diary, uninstall, then install.

## Gemma on phones without Gemini Nano (e.g. Galaxy S23)
1. On the phone, open huggingface.co/litert-community/gemma-4-E2B-it-litert-lm and download
   gemma-4-E2B-it.litertlm (about 2.6 GB). Not the files with chip names in them.
2. META > Settings > Import Gemma model, then Test on-device AI.
3. Keep about 6 GB free while importing; you can delete the download afterwards.

## Latest additions
- Shorts and Reels only: turn on the switch AND the META accessibility service. Test it; app updates can break detection.
- A fixed debug key (app/meta.p12) lets later builds install over this one. Keep the repository private.
  If an earlier build is installed, uninstall it once first.
- Not included: audio transcription and video/visual analysis.
