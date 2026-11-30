package com.musia.musicplayer;

import android.app.*;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.content.pm.ServiceInfo;

public class MusicService extends Service {
    public static final String ACTION_STATE = "com.musia.musicplayer.STATE";
    private MediaPlayer player;
    private String title = "";
    private Uri currentUri;
    private boolean repeat = false;
    private final IBinder binder = new LocalBinder();
    public class LocalBinder extends Binder { MusicService getService() { return MusicService.this; } }

    @Override public IBinder onBind(Intent intent) { return binder; }
    @Override public void onCreate() { super.onCreate(); createChannel(); }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (Build.VERSION.SDK_INT >= 26) {
            Notification n = notification();
            startForeground(7, n);
        }
        return START_STICKY;
    }
    public void play(Uri uri, String name) {
        try {
            if (player != null) { player.release(); player = null; }
            currentUri = uri; title = name;
            player = new MediaPlayer();
            player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            player.setDataSource(this, uri);
            player.setOnPreparedListener(mp -> { mp.start(); updateNotification(); broadcast(); });
            player.setLooping(repeat);
            player.setOnCompletionListener(mp -> broadcast());
            player.setOnErrorListener((mp, what, extra) -> { broadcast(); return true; });
            player.prepareAsync();
            broadcast();
        } catch (Exception e) { broadcast(); }
    }
    public void setRepeat(boolean value) { repeat = value; if (player != null) player.setLooping(value); }
    public void toggle() {
        if (player == null) return;
        if (player.isPlaying()) player.pause(); else player.start();
        updateNotification(); broadcast();
    }
    public void seek(int delta) {
        if (player == null) return;
        int p = Math.max(0, Math.min(player.getDuration(), player.getCurrentPosition()+delta));
        player.seekTo(p); broadcast();
    }
    public boolean isPlaying() { return player != null && player.isPlaying(); }
    public String getTitle() { return title; }
    public int getPosition() { try { return player == null ? 0 : player.getCurrentPosition(); } catch(Exception e) { return 0; } }
    public int getDuration() { try { return player == null ? 0 : player.getDuration(); } catch(Exception e) { return 0; } }
    public void stopPlayback() { if (player != null) { player.stop(); player.release(); player=null; } stopForeground(true); broadcast(); }
    private void broadcast() { Intent i = new Intent(ACTION_STATE); i.setPackage(getPackageName()); sendBroadcast(i); }
    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel c = new NotificationChannel("music", "השמעת מוזיקה", NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(c);
        }
    }
    private Notification notification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, "music") : new Notification.Builder(this);
        return b.setContentTitle(title.isEmpty() ? "נגן מוזיקה" : title)
                .setContentText(isPlaying() ? "מתנגן עכשיו" : "מושהה")
                .setSmallIcon(android.R.drawable.ic_media_play).setContentIntent(pi).setOngoing(isPlaying()).build();
    }
    private void updateNotification() {
        if (Build.VERSION.SDK_INT >= 26) ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(7, notification());
    }
    @Override public void onDestroy() { if (player != null) player.release(); super.onDestroy(); }
}
