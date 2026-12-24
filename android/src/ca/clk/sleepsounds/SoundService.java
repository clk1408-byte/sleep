package ca.clk.sleepsounds;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.util.Log;

/** Plays the sound as a foreground media service, which Android allows to run with the screen off. */
public class SoundService extends Service implements AudioManager.OnAudioFocusChangeListener {
    static final String PLAY = "play", PAUSE = "pause", STOP = "stop", CHANNEL = "playing", TAG = "SleepSounds";
    static volatile SoundService self;
    static volatile boolean playing;
    static volatile long deadline;

    private final Handler main = new Handler(Looper.getMainLooper());
    private AudioManager audio;
    private MediaSession session;
    private PowerManager.WakeLock wake;
    private Player player;
    private boolean resumeAfterInterruption, noisyOn;
    private int sound;
    private volatile int vol = 60;
    private volatile float total;

    // ---- Settings, shared with the screen and kept in case Android restarts the service ----

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("sleep", MODE_PRIVATE); }

    static void save(Context c, String sound, int vol, long deadline, float total) {
        SharedPreferences.Editor e = prefs(c).edit().putInt("vol", vol).putLong("deadline", deadline).putFloat("total", total);
        if (sound != null) e.putString("sound", sound);
        e.apply();
    }

    void loadSettings() {
        SharedPreferences p = prefs(this);
        sound = Synth.indexOf(p.getString("sound", "brown"));
        vol = p.getInt("vol", 60);
        total = p.getFloat("total", 0);
        if (playing) deadline = p.getLong("deadline", 0);
        if (player != null) player.synth.setSound(sound);
    }

    // ---- Service ----

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        self = this;
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        wake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sleepsounds:play");
        wake.setReferenceCounted(false);
        makeChannel();
        session = new MediaSession(this, TAG);
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS | MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS);
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { replay(); }
            @Override public void onPause() { pause(); }
            @Override public void onStop() { finish(); }
            @Override public void onCustomAction(String a, android.os.Bundle b) { if (STOP.equals(a)) finish(); }
        }, main);
        session.setActive(true);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        String a = i == null ? null : i.getAction();
        if (STOP.equals(a)) { finish(); return START_NOT_STICKY; }
        if (PAUSE.equals(a)) { pause(); return START_STICKY; }
        if (a == null) {                                    // Android restarted us after closing the app for memory
            SharedPreferences p = prefs(this);
            long d = p.getLong("deadline", 0);
            if (!p.getBoolean("on", false) || (d > 0 && d <= System.currentTimeMillis())) { finish(); return START_NOT_STICKY; }
            playing = true;
        }
        if ("replay".equals(a)) replay(); else play();
        return START_STICKY;
    }

    /** Play pressed on the lock screen or headphones: carry on without the old timer if that has passed. */
    private void replay() {
        long d = prefs(this).getLong("deadline", 0);
        if (d > 0 && d <= System.currentTimeMillis()) prefs(this).edit().putLong("deadline", 0).putFloat("total", 0).apply();
        play();
    }

    private void play() {
        playing = true;
        resumeAfterInterruption = false;
        main.removeCallbacks(idle);
        loadSettings();
        prefs(this).edit().putBoolean("on", true).apply();
        try { startForeground(1, notification()); }
        catch (RuntimeException e) { Log.w(TAG, "foreground refused", e); finish(); return; }
        if (audio.requestAudioFocus(this, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { pause(); return; }
        startSound();
        update();
    }

    private void startSound() {
        wake.acquire();
        if (!noisyOn) { registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)); noisyOn = true; }
        if (player == null) { player = new Player(new Synth(sound)); player.start(); }
    }

    private void stopSound() {
        if (player != null) { player.on = false; player = null; }
        if (noisyOn) { unregisterReceiver(noisy); noisyOn = false; }
        wake.release();
    }

    void pause() {
        playing = false;
        resumeAfterInterruption = false;
        prefs(this).edit().putBoolean("on", false).apply();
        stopSound();
        audio.abandonAudioFocus(this);
        update();
        main.removeCallbacks(idle);
        main.postDelayed(idle, 10 * 60000);                 // paused for 10 minutes: leave completely
    }

    private void finish() {
        playing = false; deadline = 0;
        prefs(this).edit().putBoolean("on", false).apply();
        main.removeCallbacks(idle);
        stopSound();
        audio.abandonAudioFocus(this);
        stopForeground(true);
        stopSelf();
    }

    private final Runnable idle = new Runnable() { public void run() { finish(); } };
    private final Runnable timeUp = new Runnable() { public void run() {
        if (playing && deadline > 0 && System.currentTimeMillis() >= deadline) finish();
    } };

    /** App swiped away from recent apps: stop. Switching apps or locking the phone does not come here. */
    @Override public void onTaskRemoved(Intent i) { finish(); }

    @Override public void onDestroy() {
        self = null; playing = false;
        main.removeCallbacksAndMessages(null);
        stopSound();
        session.release();
        super.onDestroy();
    }

    /** Calls and alarms pause the sound and it returns by itself; another app's music stops it. */
    @Override public void onAudioFocusChange(int c) {
        if (c == AudioManager.AUDIOFOCUS_LOSS) pause();
        else if (c == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) { if (playing) { resumeAfterInterruption = true; stopSound(); } }
        else if (c == AudioManager.AUDIOFOCUS_GAIN && resumeAfterInterruption) {
            resumeAfterInterruption = false;
            if (deadline > 0 && System.currentTimeMillis() >= deadline) finish(); else if (playing) startSound();
        }
    }

    /** Headphones unplugged or disconnected. */
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { pause(); }
    };

    // ---- Lock screen and notification ----

    private void update() {
        session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, Synth.NAMES[sound])
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Sleep Sounds").putLong(MediaMetadata.METADATA_KEY_DURATION, -1).build());
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, playing ? 1f : 0f)
                .addCustomAction(STOP, "Stop and close", R.drawable.ic_stop).build());
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(1, notification());
    }

    @SuppressWarnings("deprecation")
    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent toggle = PendingIntent.getService(this, playing ? 1 : 2,
                new Intent(this, SoundService.class).setAction(playing ? PAUSE : "replay"), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 3, new Intent(this, SoundService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = new Notification.Builder(this).setSmallIcon(R.drawable.ic_note)
                .setContentTitle(Synth.NAMES[sound]).setContentText(playing ? "Playing" : "Paused").setContentIntent(open)
                .setVisibility(Notification.VISIBILITY_PUBLIC).setShowWhen(false).setOngoing(playing)
                .addAction(playing ? R.drawable.ic_pause : R.drawable.ic_play, playing ? "Pause" : "Play", toggle)
                .addAction(R.drawable.ic_stop, "Stop and close", stop)
                .setDeleteIntent(stop)                      // swiping the notification away also stops the sound
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1));
        try { Notification.Builder.class.getMethod("setChannelId", String.class).invoke(b, CHANNEL); }
        catch (Exception e) { Log.w(TAG, "channel", e); }
        return b.build();
    }

    /** Android 8 calls, made by name because the build uses an older Android library. */
    private void makeChannel() {
        try {
            Class<?> k = Class.forName("android.app.NotificationChannel");
            Object ch = k.getConstructor(String.class, CharSequence.class, int.class).newInstance(CHANNEL, "Playing", 2);
            NotificationManager.class.getMethod("createNotificationChannel", k).invoke(getSystemService(NOTIFICATION_SERVICE), ch);
        } catch (Exception e) { Log.w(TAG, "channel", e); }
    }

    // ---- Sound ----

    /** Volume slider and the timer's slow fade (up to 5 minutes). */
    private float gain() {
        float g = vol / 100f; g *= g;
        long d = deadline;
        if (d > 0) {
            float left = (d - System.currentTimeMillis()) / 1000f, f = Math.max(1f, Math.min(300f, total / 4));
            if (left <= 0) { main.post(timeUp); return 0; }
            if (left < f) g *= (float) Math.pow(left / f, 1.5);
        }
        return g;
    }

    private final class Player extends Thread {
        final Synth synth;
        volatile boolean on = true;
        Player(Synth s) { super("sound"); synth = s; }

        private AudioTrack open() {
            AudioFormat f = new AudioFormat.Builder().setSampleRate(Synth.RATE).setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build();
            int min = AudioTrack.getMinBufferSize(Synth.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT);
            AudioTrack t = new AudioTrack.Builder().setAudioFormat(f).setBufferSizeInBytes(Math.max(min, Synth.RATE * 8 / 2))
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()).build();
            t.play();
            return t;
        }

        @Override public void run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
            float[] b = new float[Synth.RATE / 10 * 2];
            float in = 0;
            AudioTrack t = null;
            try {
                t = open();
                while (on) {
                    in = Math.min(1f, in + 0.1f);               // one-second fade-in
                    synth.setGain(gain() * in);
                    synth.render(b, b.length / 2);
                    for (int n = 0; n < b.length && on; ) {
                        int w = t.write(b, n, b.length - n, AudioTrack.WRITE_BLOCKING);
                        if (w < 0) { Log.w(TAG, "track lost " + w); t.release(); Thread.sleep(200); t = open(); break; }  // output changed: reopen
                        if (w == 0) Thread.sleep(20);
                        n += w;
                    }
                }
                for (int i = 14; i >= 0; i--) { t.setVolume(i / 15f); Thread.sleep(20); }   // short fade-out from the buffer
            } catch (Exception e) {
                Log.e(TAG, "sound", e);
                main.post(new Runnable() { public void run() { if (player == Player.this) pause(); } });
            } finally { if (t != null) try { t.release(); } catch (RuntimeException e) { Log.w(TAG, "release", e); } }
        }
    }
}
