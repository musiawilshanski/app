package com.musia.musicplayer;

import android.app.*;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.view.KeyEvent;
import org.json.JSONArray;
import java.util.*;

public class MusicService extends Service {
    public static final String ACTION_STATE="com.musia.musicplayer.STATE";
    public static final String TOGGLE="music.toggle", NEXT="music.next", PREV="music.prev", STOP="music.stop";
    private MediaPlayer player;
    private String title="";
    private ArrayList<String> uris=new ArrayList<>(), titles=new ArrayList<>();
    private int index=-1,pendingSeek=0; private String playingUri="";
    private boolean repeat=false, repeatAll=false, shuffle=false; private final LinkedList<Integer> recent=new LinkedList<>();
    private final IBinder binder=new LocalBinder();
    private AudioManager audio; private boolean resumeAfterFocus=false; private ComponentName mediaButtonComponent;
    private PowerManager.WakeLock wake;
    private Handler handler=new Handler();
    private final Runnable stateSaver=new Runnable(){public void run(){savePlaybackState();handler.postDelayed(this,5000);}};
    private long sleepAt=0,sleepPausedRemaining=0; private boolean sleepPaused=false; private float sleepStartVolume=1f;
    private Runnable sleepTask;
    private final AudioManager.OnAudioFocusChangeListener focus=l->{if(player==null)return;if(l==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK){try{player.setVolume(0.25f,0.25f);}catch(Exception ignored){}return;}if(l<=0){resumeAfterFocus=player.isPlaying();if(player.isPlaying())player.pause();updateNotification();broadcast();}else if(l==AudioManager.AUDIOFOCUS_GAIN){try{player.setVolume(1f,1f);if(resumeAfterFocus)player.start();}catch(Exception ignored){}resumeAfterFocus=false;updateNotification();broadcast();}};
    public class LocalBinder extends Binder { MusicService getService(){return MusicService.this;} }
    @Override public void onCreate(){super.onCreate();audio=(AudioManager)getSystemService(AUDIO_SERVICE);PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"MusiaMusic:Playback");createChannel();registerReceiver(noisy,new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));mediaButtonComponent=new ComponentName(this,MediaButtonReceiver.class);try{audio.registerMediaButtonEventReceiver(mediaButtonComponent);}catch(Exception ignored){}restorePlaybackState();handler.postDelayed(stateSaver,5000);android.content.SharedPreferences sp=getSharedPreferences("player",0);shuffle=sp.getBoolean("shuffle",false);setRepeatMode(sp.getInt("repeat_mode",0));long end=sp.getLong("sleep_end",0);sleepPaused=sp.getBoolean("sleep_paused",false);sleepPausedRemaining=sp.getLong("sleep_remaining",0);if(end>System.currentTimeMillis()&&!sleepPaused){sleepAt=end;scheduleSleep();}}
    private final BroadcastReceiver noisy=new BroadcastReceiver(){public void onReceive(Context c,Intent i){pause();}};
    @Override public IBinder onBind(Intent i){return binder;}
    @Override public int onStartCommand(Intent i,int f,int id){
        if(i!=null){String a=i.getAction();if(TOGGLE.equals(a))toggle();else if(NEXT.equals(a))next();else if(PREV.equals(a))previous();else if(STOP.equals(a))stopPlayback();}
        startForeground(7,notification());return START_STICKY;
    }
    public void setQueue(ArrayList<String> u,ArrayList<String> t,int start){String old=(index>=0&&index<uris.size())?uris.get(index):"";uris=new ArrayList<>(u);titles=new ArrayList<>(t);index=start;String now=(index>=0&&index<uris.size())?uris.get(index):"";if(!now.equals(old)){pendingSeek=0;getSharedPreferences("player",0).edit().putString("resume_uri",now).putInt("saved_position",0).apply();}savePlaybackState();}
    public void playAt(int i){if(i<0||i>=uris.size())return;index=i;String saved=getSharedPreferences("player",0).getString("resume_uri","");pendingSeek=uris.get(i).equals(saved)?getSharedPreferences("player",0).getInt("saved_position",0):0;play(Uri.parse(uris.get(i)),titles.get(i));}
    public void play(Uri uri,String name){
        try{playingUri=uri.toString();
            if(player!=null){try{player.reset();player.release();}catch(Exception ignored){}player=null;}
            audio.requestAudioFocus(focus,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN);
            player=new MediaPlayer();player.setAudioStreamType(AudioManager.STREAM_MUSIC);player.setDataSource(this,uri);
            title=name;player.setOnPreparedListener(mp->{try{mp.setLooping(repeat);if(pendingSeek>0){mp.seekTo(pendingSeek);pendingSeek=0;}mp.start();if(!wake.isHeld())wake.acquire();}catch(Exception ignored){}updateNotification();broadcast();});
            player.setOnCompletionListener(mp->{if(repeat){try{mp.seekTo(0);mp.start();}catch(Exception ignored){}}else if(index+1<uris.size())next();else if(repeatAll)playAt(0);else{updateNotification();broadcast();}});
            player.setOnErrorListener((mp,w,e)->{broadcast();return true;});
            player.prepareAsync();startForeground(7,notification());broadcast();
        }catch(Exception e){broadcast();}
    }
    public void toggle(){if(player==null){if(index>=0)playAt(index);return;}if(player.isPlaying())pause();else{try{audio.requestAudioFocus(focus,AudioManager.STREAM_MUSIC,AudioManager.AUDIOFOCUS_GAIN);player.start();if(!wake.isHeld())wake.acquire();}catch(Exception ignored){}updateNotification();broadcast();}}
    public void pause(){try{if(player!=null&&player.isPlaying())player.pause();}catch(Exception ignored){}if(wake.isHeld())wake.release();savePlaybackState();updateNotification();broadcast();}
    public void next(){if(uris.isEmpty())return;int n=(index+1)%uris.size();if(shuffle&&uris.size()>1){ArrayList<Integer> choices=new ArrayList<>();for(int i=0;i<uris.size();i++)if(i!=index&&!recent.contains(i))choices.add(i);if(choices.isEmpty())for(int i=0;i<uris.size();i++)if(i!=index)choices.add(i);n=choices.get(new Random().nextInt(choices.size()));}if(index>=0){recent.add(index);while(recent.size()>3)recent.removeFirst();}playAt(n);}
    public void previous(){if(uris.isEmpty())return;int n=index<=0?uris.size()-1:index-1;playAt(n);}
    public void setRepeat(boolean b){setRepeatMode(b?1:0);} public void setRepeatMode(int mode){repeat=mode==1;repeatAll=mode==2;if(player!=null)try{player.setLooping(repeat);}catch(Exception ignored){}}
    public void setShuffle(boolean b){shuffle=b;}
    public boolean isPlaying(){try{return player!=null&&player.isPlaying();}catch(Exception e){return false;}}
    public String getTitle(){return title;} public int getQueueIndex(){return index;}
    public int getPosition(){try{return player==null?0:player.getCurrentPosition();}catch(Exception e){return 0;}}
    public int getDuration(){try{return player==null?0:player.getDuration();}catch(Exception e){return 0;}}
    public int getAudioSessionId(){try{return player==null?0:player.getAudioSessionId();}catch(Exception e){return 0;}}
    public void seekTo(int p){try{if(player!=null)player.seekTo(Math.max(0,Math.min(p,player.getDuration())));}catch(Exception ignored){}}
    public void seek(int d){seekTo(getPosition()+d);}
    public void setSleepMinutes(int minutes){if(minutes<=0){if(sleepTask!=null)handler.removeCallbacks(sleepTask);sleepAt=0;sleepPaused=false;sleepPausedRemaining=0;getSharedPreferences("player",0).edit().remove("sleep_end").putBoolean("sleep_paused",false).putLong("sleep_remaining",0).apply();try{if(player!=null)player.setVolume(1f,1f);}catch(Exception ignored){}broadcast();return;}sleepPaused=false;sleepPausedRemaining=0;sleepAt=System.currentTimeMillis()+minutes*60000L;getSharedPreferences("player",0).edit().putLong("sleep_end",sleepAt).putBoolean("sleep_paused",false).putLong("sleep_remaining",0).apply();scheduleSleep();broadcast();}
    private void scheduleSleep(){if(sleepTask!=null)handler.removeCallbacks(sleepTask);sleepTask=new Runnable(){public void run(){long left=sleepAt-System.currentTimeMillis();if(left<=0){pause();try{if(player!=null)player.setVolume(1f,1f);}catch(Exception ignored){}sleepAt=0;sleepTask=null;getSharedPreferences("player",0).edit().remove("sleep_end").putBoolean("sleep_paused",false).putLong("sleep_remaining",0).apply();broadcast();return;}if(left<=30000&&player!=null&&player.isPlaying()){float v=Math.max(0.05f,left/30000f);try{player.setVolume(v,v);}catch(Exception ignored){}}handler.postDelayed(this,1000);}};handler.postDelayed(sleepTask,1000);}
    public void pauseSleepTimer(){if(sleepAt>0){sleepPausedRemaining=Math.max(0,sleepAt-System.currentTimeMillis());sleepAt=0;sleepPaused=true;if(sleepTask!=null)handler.removeCallbacks(sleepTask);getSharedPreferences("player",0).edit().remove("sleep_end").putBoolean("sleep_paused",true).putLong("sleep_remaining",sleepPausedRemaining).apply();broadcast();}}
    public void resumeSleepTimer(){if(sleepPaused&&sleepPausedRemaining>0){sleepAt=System.currentTimeMillis()+sleepPausedRemaining;sleepPaused=false;getSharedPreferences("player",0).edit().putLong("sleep_end",sleepAt).putBoolean("sleep_paused",false).putLong("sleep_remaining",0).apply();scheduleSleep();broadcast();}}
    public boolean isSleepPaused(){return sleepPaused;}
    public long getSleepRemaining(){return sleepAt==0?sleepPausedRemaining:Math.max(0,sleepAt-System.currentTimeMillis());}
    public void stopPlayback(){try{if(player!=null){player.stop();player.release();player=null;}}catch(Exception ignored){}if(wake.isHeld())wake.release();audio.abandonAudioFocus(focus);stopForeground(true);title="";uris.clear();titles.clear();index=-1;pendingSeek=0;playingUri="";getSharedPreferences("player",0).edit().remove("saved_queue").remove("saved_titles").remove("saved_uri").remove("resume_uri").remove("saved_title").remove("saved_position").putInt("saved_index",-1).apply();broadcast();}
    private void broadcast(){Intent i=new Intent(ACTION_STATE);i.setPackage(getPackageName());sendBroadcast(i);}
    private PendingIntent action(String a,int id){Intent i=new Intent(this,MusicService.class);i.setAction(a);return PendingIntent.getService(this,id,i,PendingIntent.FLAG_UPDATE_CURRENT);}
    private void createChannel(){if(Build.VERSION.SDK_INT>=26){NotificationChannel c=new NotificationChannel("music","השמעת מוזיקה",NotificationManager.IMPORTANCE_LOW);((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(c);}}
    private Notification notification(){
        Intent open=new Intent(this,MainActivity.class);PendingIntent pi=PendingIntent.getActivity(this,1,open,PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,"music"):new Notification.Builder(this);
        b.setContentTitle(title.isEmpty()?"נגן מוזיקה":title).setContentText(isPlaying()?"מתנגן עכשיו":"מושהה")
         .setSmallIcon(android.R.drawable.ic_media_play).setContentIntent(pi).setOngoing(isPlaying())
         .addAction(android.R.drawable.ic_media_previous,"הקודם",action(PREV,2))
         .addAction(isPlaying()?android.R.drawable.ic_media_pause:android.R.drawable.ic_media_play,"הפעל/השהה",action(TOGGLE,3))
         .addAction(android.R.drawable.ic_media_next,"הבא",action(NEXT,4));
        return b.build();
    }
    private void updateNotification(){((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(7,notification());}
    private void savePlaybackState(){try{android.content.SharedPreferences sp=getSharedPreferences("player",0);JSONArray q=new JSONArray(),t=new JSONArray();for(String u:uris)q.put(u);for(String s:titles)t.put(s);String uri=(index>=0&&index<uris.size())?uris.get(index):"";int pos=(player!=null&&uri.equals(playingUri))?getPosition():sp.getInt("saved_position",pendingSeek);sp.edit().putString("saved_queue",q.toString()).putString("saved_titles",t.toString()).putInt("saved_index",index).putString("saved_title",title).putString("saved_uri",uri).putString("resume_uri",uri).putInt("saved_position",pos).apply();}catch(Exception ignored){}}
    private void restorePlaybackState(){try{android.content.SharedPreferences sp=getSharedPreferences("player",0);JSONArray q=new JSONArray(sp.getString("saved_queue","[]")),t=new JSONArray(sp.getString("saved_titles","[]"));for(int i=0;i<q.length();i++){uris.add(q.getString(i));titles.add(i<t.length()?t.getString(i):"");}index=sp.getInt("saved_index",-1);if(index>=uris.size())index=-1;title=sp.getString("saved_title","");pendingSeek=sp.getInt("saved_position",0);}catch(Exception ignored){uris.clear();titles.clear();index=-1;}}
    public static class MediaButtonReceiver extends BroadcastReceiver { @Override public void onReceive(Context c,Intent i){if(!Intent.ACTION_MEDIA_BUTTON.equals(i.getAction()))return;KeyEvent e=(KeyEvent)i.getParcelableExtra(Intent.EXTRA_KEY_EVENT);if(e==null||e.getAction()!=KeyEvent.ACTION_DOWN)return;String a=null;switch(e.getKeyCode()){case KeyEvent.KEYCODE_MEDIA_PLAY:case KeyEvent.KEYCODE_MEDIA_PAUSE:case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:a=TOGGLE;break;case KeyEvent.KEYCODE_MEDIA_NEXT:a=NEXT;break;case KeyEvent.KEYCODE_MEDIA_PREVIOUS:a=PREV;break;case KeyEvent.KEYCODE_MEDIA_STOP:a=STOP;break;}if(a!=null){Intent s=new Intent(c,MusicService.class);s.setAction(a);if(Build.VERSION.SDK_INT>=26)c.startForegroundService(s);else c.startService(s);}} }
    @Override public void onDestroy(){savePlaybackState();handler.removeCallbacks(stateSaver);if(sleepTask!=null)handler.removeCallbacks(sleepTask);try{unregisterReceiver(noisy);}catch(Exception ignored){}try{audio.unregisterMediaButtonEventReceiver(mediaButtonComponent);}catch(Exception ignored){}if(player!=null)player.release();if(wake.isHeld())wake.release();audio.abandonAudioFocus(focus);super.onDestroy();}
}
