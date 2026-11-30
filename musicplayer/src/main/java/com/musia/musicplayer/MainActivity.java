package com.musia.musicplayer;

import android.app.*;
import android.os.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import android.graphics.Typeface;
import java.util.*;

public class MainActivity extends Activity {
    private final ArrayList<Track> tracks = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private final ArrayList<String> rows = new ArrayList<>();
    private ListView list;
    private TextView now, status;
    private EditText search;
    private MusicService service;
    private boolean bound = false, shuffle = false, repeat = false;
    private int current = -1;
    private final HashMap<String,String> names = new HashMap<>();
    private final HashSet<String> favorites = new HashSet<>();
    private SharedPreferences prefs;
    private final ServiceConnection connection = new ServiceConnection() {
        public void onServiceConnected(ComponentName n, android.os.IBinder b) { service=((MusicService.LocalBinder)b).getService(); bound=true; refreshPlayer(); }
        public void onServiceDisconnected(ComponentName n) { bound=false; service=null; }
    };
    private final BroadcastReceiver receiver = new BroadcastReceiver() { public void onReceive(Context c, Intent i) { refreshPlayer(); } };

    static class Track {
        Uri uri; String title, artist, album;
        Track(Uri u,String t,String a,String al){uri=u;title=t;artist=a;album=al;}
        String key(){return uri.toString();}
    }
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 21) getWindow().setStatusBarColor(0xff25243a);
        prefs=getSharedPreferences("music",0);
        for (Map.Entry<String,?> e : prefs.getAll().entrySet()) if(e.getValue() instanceof String) names.put(e.getKey(),(String)e.getValue());
        favorites.addAll(prefs.getStringSet("favorites",new HashSet<String>()));
        setContentView(buildUi());
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission("android.permission.READ_EXTERNAL_STORAGE") != 0)
            requestPermissions(new String[]{"android.permission.READ_EXTERNAL_STORAGE"}, 4);
        else scan();
        Intent s=new Intent(this,MusicService.class); startService(s); bindService(s,connection,BIND_AUTO_CREATE);
        registerReceiver(receiver,new IntentFilter(MusicService.ACTION_STATE));
    }
    private View buildUi() {
        int pad=12;
        LinearLayout root=new LinearLayout(this); root.setOrientation(1); root.setPadding(pad,pad,pad,4); root.setBackgroundColor(0xfff5f4f8);
        TextView heading=new TextView(this); heading.setText("♫  נגן מוזיקה"); heading.setTextSize(22); heading.setTypeface(null,Typeface.BOLD); heading.setTextColor(0xff29263d); root.addView(heading);
        now=new TextView(this); now.setText("בחרי שיר מהרשימה"); now.setTextSize(16); now.setTextColor(0xff29263d); now.setPadding(0,12,0,4); root.addView(now);
        status=new TextView(this); status.setText("מוכן להשמעה"); status.setTextSize(12); status.setTextColor(0xff777487); root.addView(status);
        LinearLayout controls=new LinearLayout(this); controls.setGravity(Gravity.CENTER); 
        addButton(controls,"⏮",v->previous()); addButton(controls,"▶ / ⏸",v->toggle()); addButton(controls,"⏭",v->next());
        root.addView(controls);
        LinearLayout extras=new LinearLayout(this); extras.setGravity(Gravity.CENTER);
        addButton(extras, "ערבוב",v->{shuffle=!shuffle; status.setText(shuffle?"ערבוב פעיל":"ערבוב כבוי");});
        addButton(extras, "חזרה",v->{repeat=!repeat;if(bound)service.setRepeat(repeat); status.setText(repeat?"חזרה פעילה":"חזרה כבויה");});
        addButton(extras, "שינה",v->sleepDialog());
        root.addView(extras);
        search=new EditText(this); search.setSingleLine(true); search.setTextSize(14); search.setHint("חיפוש שיר או אמן"); root.addView(search);
        list=new ListView(this); adapter=new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,rows); list.setAdapter(adapter);
        root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        list.setOnItemClickListener((p,v,pos,id)->playVisible(pos));
        list.setOnItemLongClickListener((p,v,pos,id)->{editTrack(pos);return true;});
        search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){} public void onTextChanged(CharSequence s,int st,int before,int count){render();} public void afterTextChanged(android.text.Editable e){}});
        return root;
    }
    private void addButton(LinearLayout box,String label,View.OnClickListener click) {
        Button b=new Button(this); b.setText(label); b.setTextSize(12); b.setPadding(4,2,4,2); box.addView(b,new LinearLayout.LayoutParams(0,48,1)); b.setOnClickListener(click);
    }
    private void scan() {
        tracks.clear();
        Cursor c=null;
        try {
            c=getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Audio.Media._ID,MediaStore.Audio.Media.TITLE,MediaStore.Audio.Media.ARTIST,MediaStore.Audio.Media.ALBUM},
                MediaStore.Audio.Media.IS_MUSIC+" != 0",null,MediaStore.Audio.Media.TITLE+" COLLATE NOCASE ASC");
            if(c!=null) while(c.moveToNext()) {
                long id=c.getLong(0); Uri u=Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,String.valueOf(id));
                tracks.add(new Track(u,c.getString(1),c.getString(2),c.getString(3)));
            }
        } catch(Exception ignored) { } finally { if(c!=null)c.close(); }
        render();
    }
    private String shown(Track t) { return names.containsKey(t.key())?names.get(t.key()):t.title; }
    private void render() {
        if(adapter==null)return;
        rows.clear(); String q=search==null?"":search.getText().toString().toLowerCase(Locale.getDefault());
        for(Track t:tracks) if((shown(t)+" "+t.artist+" "+t.album).toLowerCase(Locale.getDefault()).contains(q))
            rows.add((favorites.contains(t.key())?"★ ":"")+shown(t)+"\n"+(t.artist==null?"":t.artist));
        adapter.notifyDataSetChanged();
    }
    private Track visible(int position) {
        String q=search.getText().toString().toLowerCase(Locale.getDefault()); int n=0;
        for(Track t:tracks) if((shown(t)+" "+t.artist+" "+t.album).toLowerCase(Locale.getDefault()).contains(q)) { if(n++==position)return t; }
        return null;
    }
    private void playVisible(int p) {
        Track t=visible(p); if(t==null)return; current=tracks.indexOf(t);
        if(bound)service.play(t.uri,shown(t)); now.setText("♫  "+shown(t)); 
    }
    private void toggle(){if(bound)service.toggle();}
    private void next(){if(tracks.isEmpty())return; current=shuffle?new Random().nextInt(tracks.size()):(current+1)%tracks.size(); playTrack(current);}
    private void previous(){if(tracks.isEmpty())return; current=current<=0?tracks.size()-1:current-1;playTrack(current);}
    private void playTrack(int i){if(i>=0&&i<tracks.size()){current=i;Track t=tracks.get(i);if(bound)service.play(t.uri,shown(t));now.setText("♫  "+shown(t));}}
    private void refreshPlayer(){if(bound){status.setText(service.isPlaying()?"מתנגן עכשיו":"מושהה / מוכן"); if(!service.getTitle().isEmpty())now.setText("♫  "+service.getTitle());}}
    private void editTrack(int pos) {
        Track t=visible(pos); if(t==null)return;
        EditText input=new EditText(this); input.setSingleLine(true); input.setText(shown(t)); input.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this).setTitle("עריכת שם השיר").setMessage("השינוי יישמר בנגן בלבד, ולא ישנה את תגיות הקובץ המקורי.")
            .setView(input).setPositiveButton("שמירה",(d,w)->{names.put(t.key(),input.getText().toString().trim());prefs.edit().putString(t.key(),input.getText().toString().trim()).apply();render();})
            .setNeutralButton(favorites.contains(t.key())?"הסר ממועדפים":"הוסף למועדפים",(d,w)->{if(!favorites.add(t.key()))favorites.remove(t.key());prefs.edit().putStringSet("favorites",new HashSet<String>(favorites)).apply();render();})
            .setNegativeButton("ביטול",null).show();
    }
    private void sleepDialog(){
        final String[] choices={"15 דקות","30 דקות","45 דקות","60 דקות","ביטול טיימר"};
        new AlertDialog.Builder(this).setTitle("טיימר שינה").setItems(choices,(d,w)->{
            if(w==4){getPreferences(0).edit().remove("sleepAt").apply();status.setText("טיימר בוטל");return;}
            long end=System.currentTimeMillis()+(w+1)*15L*60L*1000L; getPreferences(0).edit().putLong("sleepAt",end).apply();
            new Handler().postDelayed(()->{if(System.currentTimeMillis()>=getPreferences(0).getLong("sleepAt",0)&&bound){service.stopPlayback();getPreferences(0).edit().remove("sleepAt").apply();}},(w+1)*15L*60L*1000L);
            status.setText("טיימר שינה הופעל");
        }).show();
    }
    @Override public boolean onKeyDown(int key,KeyEvent event) {
        if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER){ if(list.hasFocus()&&list.getSelectedItemPosition()>=0)playVisible(list.getSelectedItemPosition());else toggle();return true;}
        if(key==KeyEvent.KEYCODE_DPAD_RIGHT){next();return true;}
        if(key==KeyEvent.KEYCODE_DPAD_LEFT){previous();return true;}
        if(key==KeyEvent.KEYCODE_VOLUME_UP||key==KeyEvent.KEYCODE_VOLUME_DOWN)return super.onKeyDown(key,event);
        return super.onKeyDown(key,event);
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==4&&g.length>0&&g[0]==0)scan();else if(r==4)status.setText("נדרשת הרשאת גישה למוזיקה כדי להציג שירים");}
    @Override protected void onDestroy(){try{unregisterReceiver(receiver);}catch(Exception ignored){} if(bound)unbindService(connection);super.onDestroy();}
}
