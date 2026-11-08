# Google Clock alarm experiment

Branch: `experiment/google-clock-alarm-intent`

This commit triggers the existing push-based `Build APK` GitHub Actions workflow.

- DAY: long-press Google Clock shortcut to request a DAY alarm.
- NIGHT: long-press Google Clock shortcut to request a NIGHT alarm.
- The user must explicitly confirm creation.
- YouTube Music and Spotify selections are NOT passed through the Android alarm intent.
- The original shift-alarm alarms are not modified. Duplicate alarms may ring.
- Delete any test alarm manually in Google Clock after testing.
- Do not install until APK build and signing/update compatibility are checked.
