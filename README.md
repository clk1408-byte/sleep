# Sleep Sounds

A white noise app: 12 sounds, a sleep timer, no ads, no account, no tracking.

- **iPhone and computers:** https://clk1408-byte.github.io/sleep/ (add it to the home screen; works offline after the first visit).
- **Android:** install `SleepSounds.apk`. It plays through its own background service, because Android can silence web pages when the screen is off.

Every sound is generated on the device; there are no recordings. `index.html` is the screen for both versions, `synth.js` makes the sounds on the web, and `android/` holds the Android app (`Synth.java` is the same generator). Run `android/build.sh` after changing `index.html` or anything in `android/`, and raise `versionCode` in the manifest.
