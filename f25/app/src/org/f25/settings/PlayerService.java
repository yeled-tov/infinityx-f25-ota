package org.f25.settings;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.MediaStore;

import java.io.IOException;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Plays the music and the recordings that are on the phone, also with the screen off. Long ones go on from where they stopped. */
public class PlayerService extends Service {
    static final class Track {
        long id, length;
        String title, artist, folder;
    }

    final class Local extends Binder {
        PlayerService get() {
            return PlayerService.this;
        }
    }

    private static final String CHANNEL = "player";
    private static final int NOTE = 71;
    private static final long LONG = 10 * 60 * 1000;        // from this length on the place is remembered
    private static final String PLAY = "org.f25.settings.PLAYER_TOGGLE", NEXT = "org.f25.settings.PLAYER_NEXT", PREV = "org.f25.settings.PLAYER_PREV";

    private final Handler handler = new Handler(Looper.getMainLooper());
    /** also while it plays: a battery that runs out in the middle of a lecture does not lose the place */
    private final Runnable keep = new Runnable() {
        @Override
        public void run() {
            if (!playing()) return;
            remember();
            handler.postDelayed(this, 15000);
        }
    };
    private MediaPlayer player;
    private MediaSession session;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private SharedPreferences prefs;
    private List<Track> order = new ArrayList<>(), queue = new ArrayList<>();
    private int at = -1, failed;
    private boolean ready, wanted, resumeAfterFocus, shuffle;
    private float speed = 1;

    /** everything on the phone and its card that sounds, but not ringtones */
    static List<Track> all(Context c) {
        List<Track> out = new ArrayList<>();
        String[] want = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.BUCKET_DISPLAY_NAME};
        String which = MediaStore.Audio.Media.IS_RINGTONE + "=0 AND " + MediaStore.Audio.Media.IS_NOTIFICATION + "=0 AND "
                + MediaStore.Audio.Media.IS_ALARM + "=0";
        try (Cursor q = c.getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, want, which, null, null)) {
            while (q != null && q.moveToNext()) {
                Track t = new Track();
                t.id = q.getLong(0);
                t.title = q.getString(1) == null ? "" : q.getString(1);
                t.artist = q.getString(2);
                if (t.artist == null || MediaStore.UNKNOWN_STRING.equals(t.artist)) t.artist = "";
                t.length = q.getLong(3);
                t.folder = q.getString(4) == null ? "" : q.getString(4);
                out.add(t);
            }
        } catch (SecurityException e) {
            // not allowed to see the files: the page asks for it
        }
        final Collator names = Collator.getInstance();                  // the order of the letters in the phone's language
        Collections.sort(out, (a, b) -> names.compare(a.title, b.title));
        return out;
    }

    // ---------------------------------------------------------------- what the page does

    void play(List<Track> tracks, int which) {
        remember();
        order = new ArrayList<>(tracks);
        Track first = order.get(which);
        arrange(first);
        at = queue.indexOf(first);
        failed = 0;
        load();
    }

    void toggle() {
        if (player == null && at >= 0) load();
        else if (playing()) pause();
        else go();
    }

    void next() {
        if (queue.isEmpty()) return;
        remember();
        at = (at + 1) % queue.size();
        load();
    }

    /** the beginning of this one; at its beginning the one before */
    void previous() {
        if (queue.isEmpty()) return;
        if (position() > 5000) {
            seek(0);
            return;
        }
        remember();
        at = (at + queue.size() - 1) % queue.size();
        load();
    }

    void seek(int ms) {
        if (player == null || !ready) return;
        player.seekTo(Math.max(0, Math.min(ms, player.getDuration())));
        remember();
        show();
    }

    void shuffle(boolean on) {
        shuffle = on;
        prefs.edit().putBoolean("shuffle", on).apply();
        Track now = now();
        arrange(now);
        at = now == null ? -1 : queue.indexOf(now);
    }

    void speed(float s) {
        speed = s;
        prefs.edit().putFloat("speed", s).apply();
        if (playing()) player.setPlaybackParams(player.getPlaybackParams().setSpeed(s));
        show();
    }

    Track now() {
        return at >= 0 && at < queue.size() ? queue.get(at) : null;
    }

    boolean playing() {
        return player != null && ready && player.isPlaying();
    }

    int position() {
        return player != null && ready ? player.getCurrentPosition() : 0;
    }

    int length() {
        return player != null && ready ? player.getDuration() : 0;
    }

    boolean shuffled() {
        return shuffle;
    }

    float speed() {
        return speed;
    }

    // ---------------------------------------------------------------- playing

    private void arrange(Track first) {
        queue = new ArrayList<>(order);
        if (!shuffle) return;
        Collections.shuffle(queue);
        if (first != null) {
            queue.remove(first);
            queue.add(0, first);
        }
    }

    private void load() {
        final Track t = now();
        if (t == null) return;
        release();
        startForegroundService(new Intent(this, PlayerService.class));       // it goes on when the page is closed
        player = new MediaPlayer();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
        player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK);
        player.setOnPreparedListener(p -> {
            ready = true;
            failed = 0;
            int from = prefs.getInt("at_" + t.id, 0);
            if (from > 0 && from < p.getDuration() - 5000) p.seekTo(from);
            if (wanted) go();
        });
        player.setOnCompletionListener(p -> {
            prefs.edit().remove("at_" + t.id).apply();
            ready = false;                                   // finished: its place is not kept
            if (at + 1 < queue.size()) next();
            else {
                at = 0;
                wanted = false;
                release();
                show();
            }
        });
        player.setOnErrorListener((p, what, extra) -> {
            ready = false;
            if (++failed < queue.size()) next();             // a file that cannot be played is skipped
            else {
                wanted = false;
                release();
                show();
            }
            return true;
        });
        wanted = true;
        try {
            player.setDataSource(this, ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, t.id));
            player.prepareAsync();
        } catch (IOException | RuntimeException e) {
            release();
        }
        session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, t.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, t.artist).putLong(MediaMetadata.METADATA_KEY_DURATION, t.length).build());
        show();
    }

    private void go() {
        if (player == null || !ready) return;
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
        startForegroundService(new Intent(this, PlayerService.class));
        player.start();
        if (speed != 1) player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));
        wanted = true;
        handler.removeCallbacks(keep);
        handler.postDelayed(keep, 15000);
        session.setActive(true);
        show();
    }

    private void pause() {
        wanted = false;
        if (playing()) player.pause();
        remember();
        show();
    }

    private void remember() {
        Track t = now();
        if (t == null || player == null || !ready) return;
        if (player.getDuration() >= LONG) prefs.edit().putInt("at_" + t.id, player.getCurrentPosition()).apply();
    }

    private void release() {
        ready = false;
        handler.removeCallbacks(keep);
        if (player != null) player.release();
        player = null;
    }

    private final AudioManager.OnAudioFocusChangeListener focused = change -> {
        if (change == AudioManager.AUDIOFOCUS_GAIN) {
            if (resumeAfterFocus) go();
            resumeAfterFocus = false;
        } else if (change != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {           // a call, another player
            resumeAfterFocus = playing() && change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT;
            pause();
        }
    };

    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            pause();
        }
    };

    // ---------------------------------------------------------------- the notification, the keys of the headphones

    private void show() {
        boolean on = playing() || wanted;
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
                .setState(on ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, position(), speed).build());
        Notification n = note(on);
        if (on) startForeground(NOTE, n);
        else {
            stopForeground(false);
            getSystemService(NotificationManager.class).notify(NOTE, n);
        }
    }

    private Notification note(boolean on) {
        Track t = now();
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_note)
                .setContentTitle(t == null ? getString(R.string.player) : t.title).setContentText(t == null ? "" : t.artist)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, PlayerActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(on)
                .addAction(action(R.drawable.ic_prev, R.string.player_prev, PREV))
                .addAction(action(on ? R.drawable.ic_pause : R.drawable.ic_play, on ? R.string.player_pause : R.string.player_play, PLAY))
                .addAction(action(R.drawable.ic_next, R.string.player_next, NEXT))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2))
                .build();
    }

    private Notification.Action action(int icon, int label, String what) {
        PendingIntent p = PendingIntent.getService(this, 0, new Intent(this, PlayerService.class).setAction(what), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), getString(label), p).build();
    }

    // ---------------------------------------------------------------- the service

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("player", MODE_PRIVATE);
        shuffle = prefs.getBoolean("shuffle", false);
        speed = prefs.getFloat("speed", 1);
        audio = getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setOnAudioFocusChangeListener(focused)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()).build();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, getString(R.string.player), NotificationManager.IMPORTANCE_LOW));
        session = new MediaSession(this, "F25 player");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                if (!playing()) toggle();
            }

            @Override
            public void onPause() {
                pause();
            }

            @Override
            public void onSkipToNext() {
                next();
            }

            @Override
            public void onSkipToPrevious() {
                previous();
            }

            @Override
            public void onSeekTo(long pos) {
                seek((int) pos);
            }

            @Override
            public void onStop() {
                pause();
            }
        });
        registerReceiver(unplugged, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        String what = i == null ? null : i.getAction();
        startForeground(NOTE, note(wanted));                 // promised to the system by startForegroundService
        if (NEXT.equals(what)) next();
        else if (PREV.equals(what)) previous();
        else if (PLAY.equals(what)) toggle();
        else if (!wanted) show();
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent i) {
        return new Local();
    }

    @Override
    public void onTaskRemoved(Intent i) {
        if (!playing()) stopSelf();
    }

    @Override
    public void onDestroy() {
        remember();
        release();
        audio.abandonAudioFocusRequest(focus);
        unregisterReceiver(unplugged);
        session.release();
        super.onDestroy();
    }
}
