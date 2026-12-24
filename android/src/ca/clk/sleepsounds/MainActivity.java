package ca.clk.sleepsounds;

import android.app.Activity;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

/** Shows the same screen as the website (bundled in the app) and passes its buttons to SoundService. */
public class MainActivity extends Activity {
    private WebView web;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        web = new WebView(this);
        web.setBackgroundColor(0xff1a0b10);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.addJavascriptInterface(new Bridge(), "SleepNative");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }
    @Override protected void onResume() { super.onResume(); web.onResume(); }
    @Override protected void onPause() { web.onPause(); super.onPause(); }
    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }

    /** Called from the page, on a background thread. */
    private final class Bridge {
        @JavascriptInterface public void play(final String sound, final int vol, final double deadline, final double total) {
            // Shown as playing at once, so the page doesn't flicker while the service starts.
            SoundService.playing = true; SoundService.deadline = (long) deadline;
            runOnUiThread(new Runnable() { public void run() {
                SoundService.save(MainActivity.this, sound, vol, (long) deadline, (float) total);
                try { startService(new Intent(MainActivity.this, SoundService.class).setAction(SoundService.PLAY)); }
                catch (RuntimeException e) { SoundService.playing = false; }
            } });
        }
        @JavascriptInterface public void set(final int vol, final double deadline, final double total) {
            if (SoundService.playing) SoundService.deadline = (long) deadline;
            runOnUiThread(new Runnable() { public void run() {
                SoundService.save(MainActivity.this, null, vol, (long) deadline, (float) total);
                SoundService s = SoundService.self;
                if (s != null) s.loadSettings();
            } });
        }
        @JavascriptInterface public void pause() {
            SoundService.playing = false;
            runOnUiThread(new Runnable() { public void run() {
                SoundService s = SoundService.self;
                if (s != null) s.pause();
            } });
        }
        @JavascriptInterface public String state() { return (SoundService.playing ? "1|" : "0|") + SoundService.deadline; }
        @JavascriptInterface public void share() {
            runOnUiThread(new Runnable() { public void run() {
                startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "Sleep Sounds, a white noise app with no ads: https://clk1408-byte.github.io/sleep/"), "Share the link"));
            } });
        }
    }
}
