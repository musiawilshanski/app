package com.musia.musicplayer;

import android.app.*;
import android.os.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import android.graphics.*;
import android.media.audiofx.Equalizer;
import android.media.AudioManager;
import java.util.*;
import java.io.*;
import java.util.zip.*;
import org.json.*;

public class MainActivity extends Activity {
    private final ArrayList<Track> all=new ArrayList<>(), shownTracks=new ArrayList<>(), queue=new ArrayList<>();
    private MusicDb db; private MusicService service; private boolean bound=false,night=false,playerScreen=false;
    private Spinner section; private EditText search; private ListView list; private TextView currentTitle,currentSub,status,elapsed,total;
    private SeekBar seek; private ImageView cover; private LinearLayout root,controls;
    private ArrayAdapter<String> adapter; private ArrayList<String> rows=new ArrayList<>();
    private String folderFilter=null,albumFilter=null,artistFilter=null; private long selectedAlbum=-1; private final HashSet<String> favoriteCache=new HashSet<>(); private boolean scanning=false; private Equalizer equalizer; private int equalizerSession=-1;
    private AudioManager audio; private SharedPreferences prefs;
    private final Handler ui=new Handler();
    private boolean updatingSeek=false;
    static class Track {
        Uri uri; String title,artist,album,genre,year,comment,albumArtist,trackNo,path; long duration,albumId;
        Track(Uri u,String t,String a,String al,String p,long d,long aid){uri=u;title=t;artist=a;album=al;path=p;duration=d;albumId=aid;}
        String key(){return uri.toString();}
    }
    private final ServiceConnection connection=new ServiceConnection(){
        public void onServiceConnected(ComponentName n,IBinder b){service=((MusicService.LocalBinder)b).getService();bound=true;refreshPlayer();}
        public void onServiceDisconnected(ComponentName n){bound=false;service=null;}
    };
    private final BroadcastReceiver receiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){refreshPlayer();}};
    private final Runnable ticker=new Runnable(){public void run(){if(bound&&service!=null){refreshPlayer();}ui.postDelayed(this,1000);}};

    @Override public void onCreate(Bundle b){
        super.onCreate(b);db=new MusicDb(this);prefs=getSharedPreferences("player",0);night=prefs.getBoolean("night",false);audio=(AudioManager)getSystemService(AUDIO_SERVICE);
        buildUi();Intent s=new Intent(this,MusicService.class);startService(s);bindService(s,connection,BIND_AUTO_CREATE);
        registerReceiver(receiver,new IntentFilter(MusicService.ACTION_STATE));
        if(Build.VERSION.SDK_INT>=23&&checkSelfPermission("android.permission.READ_EXTERNAL_STORAGE")!=0)requestPermissions(new String[]{"android.permission.READ_EXTERNAL_STORAGE","android.permission.WRITE_EXTERNAL_STORAGE"},12);else scan();
        ui.post(ticker);
    }
    private int bg(){return night?0xff171722:0xfff5f4f8;} private int fg(){return night?0xfff1efff:0xff28263b;} private int muted(){return night?0xffb6b3c7:0xff777487;}
    private TextView text(String s,int size,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size*prefs.getFloat("text_scale",1f));t.setTextColor(fg());if(bold)t.setTypeface(null,1);return t;}
    private void buildUi(){
        playerScreen=false;
        root=new LinearLayout(this);root.setOrientation(1);root.setPadding(7,5,7,3);root.setBackgroundColor(bg());setContentView(root);
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand=text("♫  נגן מוזיקה",18,true);top.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        Button settings=button("⚙",v->settingsDialog());top.addView(settings,new LinearLayout.LayoutParams(42,40));root.addView(top);
        currentTitle=text("בחרי שיר מהרשימה",15,true);currentTitle.setSingleLine(true);currentTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);root.addView(currentTitle);
        currentSub=text("אין שיר מתנגן",11,false);currentSub.setTextColor(muted());root.addView(currentSub);
        LinearLayout mini=new LinearLayout(this);mini.setGravity(Gravity.CENTER);
        mini.addView(button("⏮",v->previous()),new LinearLayout.LayoutParams(0,40,1));
        mini.addView(button("▶ / ⏸",v->toggle()),new LinearLayout.LayoutParams(0,40,1));
        mini.addView(button("⏭",v->next()),new LinearLayout.LayoutParams(0,40,1));
        mini.addView(button("נגן",v->showPlayer()),new LinearLayout.LayoutParams(0,40,1));root.addView(mini);
        status=text("טוען מוזיקה…",10,false);status.setTextColor(muted());root.addView(status);
        LinearLayout nav=new LinearLayout(this);nav.setGravity(Gravity.CENTER_VERTICAL);
        section=new Spinner(this);section.setBackgroundColor(night?0xff30303d:0xffe9e6f0);String[] sections={"כל השירים","אלבומים","אמנים","תיקיות","רשימות השמעה","מועדפים","היסטוריה","סימניות","תור"};section.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,sections));
        nav.addView(section,new LinearLayout.LayoutParams(0,42,1));nav.addView(button("הכל",v->{folderFilter=null;albumFilter=null;artistFilter=null;section.setSelection(0);render();}),new LinearLayout.LayoutParams(48,40));nav.addView(button("＋",v->addCurrentToPlaylist()),new LinearLayout.LayoutParams(40,40));root.addView(nav);
        search=new EditText(this);search.setSingleLine(true);search.setTextSize(13*prefs.getFloat("text_scale",1f));search.setTextColor(fg());search.setHintTextColor(muted());search.setBackgroundColor(night?0xff30303d:0xffffffff);search.setPadding(6,0,6,0);search.setHint("חיפוש שיר / אמן / אלבום / קובץ");root.addView(search,new LinearLayout.LayoutParams(-1,42));
        list=new ListView(this);adapter=new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,rows){@Override public View getView(int position,View convert,ViewGroup parent){TextView v=(TextView)super.getView(position,convert,parent);v.setTextColor(fg());v.setTextSize(14*prefs.getFloat("text_scale",1f));v.setBackgroundColor(bg());v.setPadding(8,6,8,6);return v;}};list.setAdapter(adapter);list.setChoiceMode(ListView.CHOICE_MODE_SINGLE);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        section.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(android.widget.AdapterView<?> p){}public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long id){render();}});
        search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){render();}public void afterTextChanged(android.text.Editable e){}});
        list.setOnItemClickListener((p,v,pos,id)->selectRow(pos));list.setOnItemLongClickListener((p,v,pos,id)->{if(section.getSelectedItemPosition()==4){playlistMenu(pos);return true;}if(section.getSelectedItemPosition()==8){queueMenu(pos);return true;}trackMenu(pos);return true;});
        applyTheme();list.setFocusable(true);list.setFocusableInTouchMode(true);
    }
    private Button button(String s,View.OnClickListener l){Button b=new Button(this);b.setText(s);b.setTextSize(12*prefs.getFloat("text_scale",1f));b.setTextColor(fg());b.setBackgroundColor(night?0xff343444:0xffe6e2ee);b.setPadding(2,0,2,0);b.setOnClickListener(l);return b;}
    private void applyTheme(){root.setBackgroundColor(bg());}
    private void scan(){
        if(scanning)return;scanning=true;status.setText("סורק מוזיקה…");
        new android.os.AsyncTask<Void,Void,ArrayList<Track>>(){
            protected ArrayList<Track> doInBackground(Void... v){
                ArrayList<Track> found=new ArrayList<>();Cursor c=null;
                try{String[] cols={MediaStore.Audio.Media._ID,MediaStore.Audio.Media.TITLE,MediaStore.Audio.Media.ARTIST,MediaStore.Audio.Media.ALBUM,MediaStore.Audio.Media.DATA,MediaStore.Audio.Media.DURATION,MediaStore.Audio.Media.ALBUM_ID};
                    String[] sorts={MediaStore.Audio.Media.TITLE+" COLLATE NOCASE ASC",MediaStore.Audio.Media.ARTIST+" COLLATE NOCASE ASC",MediaStore.Audio.Media.ALBUM+" COLLATE NOCASE ASC",MediaStore.Audio.Media.DATE_ADDED+" DESC"};int sort=prefs.getInt("sort",0);c=getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,cols,MediaStore.Audio.Media.IS_MUSIC+" != 0",null,sorts[Math.max(0,Math.min(3,sort))]);
                    if(c!=null)while(c.moveToNext()){long id=c.getLong(0);Track t=new Track(Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,String.valueOf(id)),safe(c,1),safe(c,2),safe(c,3),safe(c,4),c.getLong(5),c.getLong(6));t.genre="";Map<String,String> e=db.edit(t.key());if(e.containsKey("title"))t.title=e.get("title");if(e.containsKey("artist"))t.artist=e.get("artist");if(e.containsKey("album"))t.album=e.get("album");if(e.containsKey("genre"))t.genre=e.get("genre");if(e.containsKey("year"))t.year=e.get("year");if(e.containsKey("comment"))t.comment=e.get("comment");t.albumArtist=e.get("album_artist");t.trackNo=e.get("track_no");Set<String> excluded=new HashSet<>(prefs.getStringSet("excluded_folders",new HashSet<String>()));if(excluded.contains(folder(t)))continue;if(t.duration<prefs.getLong("min_duration",0))continue;found.add(t);}
                }catch(Exception ignored){}finally{if(c!=null)c.close();}return found;
            }
            protected void onPostExecute(ArrayList<Track> found){all.clear();all.addAll(found);favoriteCache.clear();favoriteCache.addAll(db.favorites());scanning=false;render();status.setText(all.size()+" שירים נמצאו");}
        }.executeOnExecutor(android.os.AsyncTask.THREAD_POOL_EXECUTOR);
    }
    private String safe(Cursor c,int i){String s=c.getString(i);return s==null?"":s;}
    private void render(){
        if(adapter==null)return;rows.clear();shownTracks.clear();int mode=section.getSelectedItemPosition();String q=search.getText().toString().toLowerCase(Locale.getDefault());
        if(mode==1){Set<Long> ids=new LinkedHashSet<>();for(Track t:all)ids.add(t.albumId);for(Long id:ids){Track t=firstAlbum(id);if(t!=null)rows.add("▣  "+t.album+"\n"+t.artist+" · "+countAlbum(id)+" שירים");}}
        else if(mode==2){TreeSet<String> artists=new TreeSet<>();for(Track t:all)artists.add(t.artist==null||t.artist.length()==0?"אמן לא ידוע":t.artist);for(String a:artists)rows.add("♬  "+a+" · "+countArtist(a)+" שירים");}else if(mode==3){TreeSet<String> dirs=new TreeSet<>();for(Track t:all)dirs.add(folder(t));for(String d:dirs)rows.add("▰  "+d);}
        else{
            ArrayList<String> filter=null;
            if(mode==5)filter=db.favorites();if(mode==6)filter=db.history();if(mode==7)filter=db.bookmarks();if(mode==8){filter=null;int current=bound&&service!=null?service.getQueueIndex():-1;int qi=0;for(Track t:queue){shownTracks.add(t);String mark=qi==current?"▶ עכשיו · ":qi==current+1?"הבא · ":"";rows.add(mark+(favoriteCache.contains(t.key())?"★ ":"")+display(t)+"\n"+t.artist+"  ·  "+duration(t.duration));qi++;}adapter.notifyDataSetChanged();return;}
            if(mode==4){ArrayList<String> ps=db.playlistNames();for(String p:ps)rows.add("♫  "+p); }
            else for(Track t:all){boolean include=true;if(mode==5)include=filter.contains(t.key());if(mode==6)include=filter.contains(t.key());if(mode==7)include=filter.contains(t.key());if(artistFilter!=null)include=include&&(t.artist==null?"אמן לא ידוע":t.artist).equals(artistFilter);if(folderFilter!=null)include=include&&folder(t).equals(folderFilter);if(albumFilter!=null)include=include&&(t.album==null?"":t.album).equals(albumFilter);
                if(include&&(display(t)+" "+t.artist+" "+t.album+" "+t.genre+" "+t.albumArtist+" "+t.trackNo+" "+t.path).toLowerCase(Locale.getDefault()).contains(q)){shownTracks.add(t);rows.add((favoriteCache.contains(t.key())?"★ ":"")+display(t)+"\n"+t.artist+"  ·  "+duration(t.duration));}}
        }
        adapter.notifyDataSetChanged();
    }
    private void filterAdd(ArrayList<Track>a,Track t){if(t!=null)a.add(t);}
    private String display(Track t){return t.title==null||t.title.length()==0?"(ללא שם)":t.title;}
    private String folder(Track t){if(t.path==null)return "לא ידוע";int i=t.path.lastIndexOf('/');return i>0?t.path.substring(0,i):"לא ידוע";}
    private String duration(long ms){long s=ms/1000;return String.format(Locale.getDefault(),"%d:%02d",s/60,s%60);}
    private Track firstAlbum(long id){for(Track t:all)if(t.albumId==id)return t;return null;}
    private int countAlbum(long id){int n=0;for(Track t:all)if(t.albumId==id)n++;return n;}private int countArtist(String name){int n=0;for(Track t:all)if((t.artist==null||t.artist.length()==0?"אמן לא ידוע":t.artist).equals(name))n++;return n;}
    private void selectRow(int p){
        int mode=section.getSelectedItemPosition();
        if(mode==1){Set<Long> ids=new LinkedHashSet<>();for(Track t:all)ids.add(t.albumId);int i=0;for(Long id:ids){if(i++==p){Track t=firstAlbum(id);albumFilter=t==null?null:t.album;section.setSelection(0);render();return;}}}
        if(mode==2){TreeSet<String>a=new TreeSet<>();for(Track t:all)a.add(t.artist==null||t.artist.length()==0?"אמן לא ידוע":t.artist);int i=0;for(String name:a){if(i++==p){artistFilter=name;section.setSelection(0);render();return;}}}if(mode==3){TreeSet<String>d=new TreeSet<>();for(Track t:all)d.add(folder(t));int i=0;for(String f:d){if(i++==p){folderFilter=f;section.setSelection(0);render();return;}}}
        if(mode==4){ArrayList<Long> ids=db.playlistIds();if(p<ids.size()){ArrayList<String> u=db.playlist(ids.get(p));queueFromUris(u);section.setSelection(8);render();}return;}
        if(p>=0&&p<shownTracks.size()){Track t=shownTracks.get(p);boolean resume=mode==7;int mark=resume?db.bookmark(t.key()):0;playTrack(t,shownTracks);if(resume&&mark>0)ui.postDelayed(()->{if(bound)service.seekTo(mark);},900);}
    }
    private void playTrack(Track t,ArrayList<Track> source){
        queue.clear();queue.addAll(source);int idx=queue.indexOf(t);if(idx<0)idx=0;
        ArrayList<String> u=new ArrayList<>(),n=new ArrayList<>();for(Track x:queue){u.add(x.key());n.add(display(x));}
        if(bound){service.setQueue(u,n,idx);service.setShuffle(prefs.getBoolean("shuffle",false));service.setRepeatMode(prefs.getInt("repeat_mode",0));service.playAt(idx);}db.history(t.key(),display(t));currentTitle.setText("♫  "+display(t));currentSub.setText(t.artist+" · "+t.album);showCover(t);render();
    }
    private void syncQueue(){if(!bound)return;ArrayList<String> u=new ArrayList<>(),n=new ArrayList<>();for(Track t:queue){u.add(t.key());n.add(display(t));}Track current=findCurrent();int idx=queue.indexOf(current);service.setQueue(u,n,Math.max(0,idx));}
    private void queueFromUris(ArrayList<String> u){queue.clear();for(String s:u){Track t=find(s);if(t!=null)queue.add(t);}ArrayList<String> us=new ArrayList<>(),ns=new ArrayList<>();for(Track t:queue){us.add(t.key());ns.add(display(t));}if(bound&&!queue.isEmpty()){service.setQueue(us,ns,0);service.playAt(0);}}
    private Track find(String uri){for(Track t:all)if(t.key().equals(uri))return t;return null;}
    private void toggle(){if(bound)service.toggle();}
    private void next(){if(bound)service.next();}
    private void previous(){if(bound)service.previous();}
    private void refreshPlayer(){
        if(!bound||service==null)return;int sid=service.getAudioSessionId();if(sid>0&&sid!=equalizerSession){try{if(equalizer!=null)equalizer.release();equalizer=new Equalizer(0,sid);equalizer.setEnabled(true);equalizerSession=sid;if(prefs.getBoolean("eq_manual",false)){short bands=equalizer.getNumberOfBands();for(short b=0;b<bands;b++){String key="eq_band_"+b;if(prefs.contains(key))equalizer.setBandLevel(b,(short)prefs.getInt(key,equalizer.getBandLevel(b)));}}else if(prefs.contains("eq_preset"))equalizer.usePreset((short)prefs.getInt("eq_preset",0));}catch(Exception ex){if(equalizer!=null){try{equalizer.release();}catch(Exception ignored){}equalizer=null;}equalizerSession=-1;}}String t=service.getTitle();if(t!=null&&!t.isEmpty())currentTitle.setText("♫  "+t);
        status.setText(service.isPlaying()?"מתנגן עכשיו":"מושהה");
        if(elapsed!=null){elapsed.setText(duration(service.getPosition()));total.setText(duration(service.getDuration()));if(seek!=null&&!updatingSeek){updatingSeek=true;seek.setMax(Math.max(1,service.getDuration()));seek.setProgress(service.getPosition());updatingSeek=false;}}
    }
    private void showPlayer(){
        playerScreen=true;root.removeAllViews();
        boolean compact=getResources().getDisplayMetrics().heightPixels<=380;
        int headH=compact?34:42, controlH=compact?40:50, actionH=compact?34:45;
        LinearLayout head=new LinearLayout(this);head.setGravity(Gravity.CENTER_VERTICAL);head.addView(button("‹ חזרה",v->buildUi()),new LinearLayout.LayoutParams(compact?68:80,headH));head.addView(text("נגן",compact?16:18,true));root.addView(head);
        if(!prefs.getBoolean("simple_mode",false)){
            cover=new ImageView(this);cover.setScaleType(ImageView.ScaleType.CENTER_INSIDE);cover.setImageResource(android.R.drawable.ic_menu_gallery);
            root.addView(cover,new LinearLayout.LayoutParams(-1,compact?48:0,compact?0:2));
        }else cover=null;
        TextView title=text(bound?service.getTitle():"אין שיר",compact?15:18,true);title.setGravity(Gravity.CENTER);title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);root.addView(title);currentTitle=title;
        currentSub=text("",compact?10:12,false);currentSub.setGravity(Gravity.CENTER);currentSub.setSingleLine(true);root.addView(currentSub);Track playing=findCurrent();if(playing!=null){currentSub.setText(playing.artist+" · "+playing.album);showCover(playing);}
        seek=new SeekBar(this);root.addView(seek,new LinearLayout.LayoutParams(-1,compact?28:-2));LinearLayout times=new LinearLayout(this);elapsed=text("0:00",9,false);total=text("0:00",9,false);times.addView(elapsed,new LinearLayout.LayoutParams(0,-2,1));times.addView(total);root.addView(times);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int p,boolean u){}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){if(bound)service.seekTo(s.getProgress());}});
        LinearLayout ctr=new LinearLayout(this);ctr.addView(button("⏮",v->previous()),new LinearLayout.LayoutParams(0,controlH,1));ctr.addView(button("▶ / ⏸",v->toggle()),new LinearLayout.LayoutParams(0,controlH,1));ctr.addView(button("⏭",v->next()),new LinearLayout.LayoutParams(0,controlH,1));ctr.addView(button("עצור",v->{if(bound)service.stopPlayback();}),new LinearLayout.LayoutParams(0,controlH,1));root.addView(ctr);
        LinearLayout actions=new LinearLayout(this);actions.addView(button("סימנייה",v->saveBookmark()),new LinearLayout.LayoutParams(0,actionH,1));actions.addView(button("טיימר",v->sleepDialog()),new LinearLayout.LayoutParams(0,actionH,1));actions.addView(button("אקולייזר",v->equalizerDialog()),new LinearLayout.LayoutParams(0,actionH,1));actions.addView(button("תמונה",v->pickCover()),new LinearLayout.LayoutParams(0,actionH,1));root.addView(actions);applyTheme();refreshPlayer();
    }
    private void showCover(Track t){if(cover==null)return;try{String p="/";String art=null;Cursor c=getContentResolver().query(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI,new String[]{MediaStore.Audio.Albums.ALBUM_ART},MediaStore.Audio.Albums._ID+"=?",new String[]{String.valueOf(t.albumId)},null);if(c!=null){if(c.moveToFirst())art=c.getString(0);c.close();}String custom=prefs.getString("cover_"+t.key(),null);if(custom!=null)cover.setImageURI(Uri.parse(custom));else if(art!=null)cover.setImageURI(Uri.fromFile(new File(art)));}catch(Exception ignored){}}
    private void pickCover(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("image/*");i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,32);}
    private void playlistMenu(int p){ArrayList<String> n=db.playlistNames();ArrayList<Long> ids=db.playlistIds();if(p<0||p>=ids.size())return;long id=ids.get(p);new AlertDialog.Builder(this).setTitle(n.get(p)).setItems(new String[]{"הפעל רשימה","ניהול שירים (הסרה וסידור)","שינוי שם","מחיקת רשימה"},(d,w)->{if(w==0){queueFromUris(db.playlist(id));showPlayer();}else if(w==1)managePlaylist(id,n.get(p));else if(w==2){EditText in=new EditText(this);in.setText(n.get(p));new AlertDialog.Builder(this).setTitle("שינוי שם רשימה").setView(in).setPositiveButton("שמירה",(x,y)->{db.renamePlaylist(id,in.getText().toString().trim());render();}).setNegativeButton("ביטול",null).show();}else new AlertDialog.Builder(this).setMessage("למחוק את הרשימה?").setPositiveButton("מחיקה",(x,y)->{db.deletePlaylist(id);render();}).setNegativeButton("ביטול",null).show();}).show();}
    private void managePlaylist(long id,String name){ArrayList<String> uris=db.playlist(id);ArrayList<String> labels=new ArrayList<>();for(String u:uris){Track t=find(u);labels.add(t==null?"קובץ לא זמין":display(t)+" · "+t.artist);}new AlertDialog.Builder(this).setTitle("שירים ברשימה: "+name).setItems(labels.toArray(new String[0]),(d,p)->{String uri=uris.get(p);String[] actions={"הסר מהרשימה","העבר למעלה","העבר למטה"};new AlertDialog.Builder(this).setTitle(labels.get(p)).setItems(actions,(x,w)->{if(w==0)db.removePlaylistItem(id,uri);else if(w==1&&p>0){Collections.swap(uris,p,p-1);db.reorderPlaylist(id,uris);}else if(w==2&&p<uris.size()-1){Collections.swap(uris,p,p+1);db.reorderPlaylist(id,uris);}managePlaylist(id,name);}).show();}).setPositiveButton("סיום",null).show();}
    private void queueMenu(int p){if(p<0||p>=queue.size())return;Track t=queue.get(p);new AlertDialog.Builder(this).setTitle(display(t)).setItems(new String[]{"הפעל","הסר מהתור","העבר למעלה","העבר למטה","נקה את כל התור"},(d,w)->{if(w==0)playTrack(t,queue);else if(w==1){queue.remove(p);syncQueue();render();}else if(w==2&&p>0){Collections.swap(queue,p,p-1);syncQueue();render();}else if(w==3&&p<queue.size()-1){Collections.swap(queue,p,p+1);syncQueue();render();}else if(w==4){queue.clear();syncQueue();render();}}).show();}
    private void trackMenu(int p){
        if(p<0||p>=shownTracks.size())return;Track t=shownTracks.get(p);String[] opts={"הפעל","עריכת פרטי השיר","הוסף/הסר מועדפים","הוסף לרשימת השמעה","הוסף לתור","שמור סימנייה","הצג מיקום בתיקייה"};
        new AlertDialog.Builder(this).setTitle(display(t)).setItems(opts,(d,w)->{if(w==0)playTrack(t,shownTracks);if(w==1)editTrack(t);if(w==2){boolean yes=!favoriteCache.contains(t.key());db.favorite(t.key(),yes);if(yes)favoriteCache.add(t.key());else favoriteCache.remove(t.key());render();}if(w==3)addToPlaylist(t);if(w==4){queue.add(t);syncQueue();render();}if(w==5){if(bound)db.bookmark(t.key(),service.getPosition(),display(t));}if(w==6)folderFilter=folder(t);render();}).show();
    }
    private void editTrack(Track t){
        LinearLayout box=new LinearLayout(this);box.setPadding(8,2,8,2);box.setOrientation(1);
        String[] labels={"שם השיר","אמן","אלבום","ז׳אנר","שנה","הערות","אמן האלבום","מספר רצועה"};String[] values={t.title,t.artist,t.album,t.genre,t.year,t.comment,t.albumArtist,t.trackNo};EditText[] inputs=new EditText[8];
        for(int i=0;i<8;i++){TextView l=text(labels[i],11,true);box.addView(l);inputs[i]=new EditText(this);inputs[i].setSingleLine(true);inputs[i].setText(values[i]==null?"":values[i]);box.addView(inputs[i]);}
        CheckBox rename=new CheckBox(this);rename.setText("לשנות גם את שם הקובץ המקורי (אם אפשר)");box.addView(rename);
        ScrollView sc=new ScrollView(this);sc.addView(box);
        new AlertDialog.Builder(this).setTitle("עריכת פרטי שיר").setMessage("השמירה תנסה לעדכן גם את תגיות ה-MP3 המקוריות (כולל עברית). אם אין הרשאת כתיבה לקובץ, העריכה תישמר בנגן בלבד.")
          .setView(sc).setPositiveButton("שמירה",(d,w)->{
              final String[] v=new String[8];for(int i=0;i<8;i++)v[i]=inputs[i].getText().toString().trim();
              db.saveEdit(t.key(),v);t.title=v[0];t.artist=v[1];t.album=v[2];t.genre=v[3];t.year=v[4];t.comment=v[5];t.albumArtist=v[6];t.trackNo=v[7];render();
              final boolean renameFile=rename.isChecked();
              new AsyncTask<Void,Void,Boolean>(){
                  protected Boolean doInBackground(Void... ignored){return Id3TagWriter.write(t.path,v);}
                  protected void onPostExecute(Boolean saved){
                      if(saved){android.media.MediaScannerConnection.scanFile(MainActivity.this,new String[]{t.path},new String[]{"audio/mpeg"},null);Toast.makeText(MainActivity.this,"תגיות השיר נשמרו בקובץ",Toast.LENGTH_LONG).show();}
                      else Toast.makeText(MainActivity.this,"העריכה נשמרה בנגן, אך לא ניתן היה לכתוב תגיות לקובץ המקורי",Toast.LENGTH_LONG).show();
                      if(renameFile)renameFile(t);
                      scan();
                  }
              }.executeOnExecutor(AsyncTask.THREAD_POOL_EXECUTOR);
          }).setNegativeButton("ביטול",null).show();
    }
    private void renameFile(Track t){try{File old=new File(t.path);String ext="";int dot=old.getName().lastIndexOf('.');if(dot>=0)ext=old.getName().substring(dot);File next=new File(old.getParentFile(),t.title.replaceAll("[\\\\/:*?\"<>|]","_")+ext);if(old.renameTo(next)){ContentValues cv=new ContentValues();cv.put(MediaStore.Audio.Media.DATA,next.getAbsolutePath());cv.put(MediaStore.Audio.Media.TITLE,t.title);getContentResolver().update(t.uri,cv,null,null);t.path=next.getAbsolutePath();}else Toast.makeText(this,"לא ניתן לשנות את שם הקובץ",Toast.LENGTH_SHORT).show();}catch(Exception e){Toast.makeText(this,"שינוי שם הקובץ לא נתמך במיקום הזה",Toast.LENGTH_SHORT).show();}}
    private void addCurrentToPlaylist(){if(list!=null&&list.getSelectedItemPosition()>=0&&list.getSelectedItemPosition()<shownTracks.size())addToPlaylist(shownTracks.get(list.getSelectedItemPosition()));else createPlaylist();}
    private void createPlaylist(){EditText in=new EditText(this);in.setHint("שם הרשימה");new AlertDialog.Builder(this).setTitle("רשימת השמעה חדשה").setView(in).setPositiveButton("יצירה",(d,w)->{String n=in.getText().toString().trim();if(!n.isEmpty()){long id=db.createPlaylist(n);if(!shownTracks.isEmpty())db.addToPlaylist(id,shownTracks.get(0).key());render();}}).setNegativeButton("ביטול",null).show();}
    private void addToPlaylist(Track t){ArrayList<String> n=db.playlistNames();ArrayList<Long> ids=db.playlistIds();n.add("＋ רשימה חדשה");String[] a=n.toArray(new String[0]);new AlertDialog.Builder(this).setTitle("הוספה לרשימה").setItems(a,(d,w)->{if(w==n.size()-1){EditText in=new EditText(this);new AlertDialog.Builder(this).setTitle("שם הרשימה").setView(in).setPositiveButton("שמירה",(x,y)->{long id=db.createPlaylist(in.getText().toString());db.addToPlaylist(id,t.key());}).setNegativeButton("ביטול",null).show();}else db.addToPlaylist(ids.get(w),t.key());}).show();}
    private void saveBookmark(){if(bound){Track t=findCurrent();if(t!=null){db.bookmark(t.key(),service.getPosition(),display(t));Toast.makeText(this,"הסימנייה נשמרה",Toast.LENGTH_SHORT).show();}}}
    private Track findCurrent(){if(bound)for(Track t:all)if(display(t).equals(service.getTitle()))return t;return null;}
    private void sleepDialog(){int def=prefs.getInt("default_timer",30);String[] choices={"ברירת מחדל ("+def+" דקות)","5 דקות","10 דקות","15 דקות","20 דקות","30 דקות","45 דקות","60 דקות","90 דקות","זמן מותאם אישית…","השהה טיימר","המשך טיימר","ביטול טיימר"};new AlertDialog.Builder(this).setTitle("טיימר שינה").setItems(choices,(d,w)->{if(!bound)return;if(w==12){service.setSleepMinutes(0);return;}if(w==10){service.pauseSleepTimer();Toast.makeText(this,"הטיימר הושהה",Toast.LENGTH_SHORT).show();return;}if(w==11){service.resumeSleepTimer();Toast.makeText(this,"הטיימר חודש",Toast.LENGTH_SHORT).show();return;}if(w==9){EditText n=new EditText(this);n.setInputType(2);n.setHint("מספר דקות");new AlertDialog.Builder(this).setTitle("טיימר מותאם אישית").setView(n).setPositiveButton("הפעל",(x,y)->{try{int m=Integer.parseInt(n.getText().toString());if(m>=1&&m<=180)service.setSleepMinutes(m);else Toast.makeText(this,"יש לבחור 1 עד 180 דקות",Toast.LENGTH_SHORT).show();}catch(Exception e){Toast.makeText(this,"נא להזין מספר דקות",Toast.LENGTH_SHORT).show();}}).setNegativeButton("ביטול",null).show();return;}int[] minutes={def,5,10,15,20,30,45,60,90};service.setSleepMinutes(minutes[w]);}).setNeutralButton("זמן שנותר",(d,w)->{if(bound){long ms=service.getSleepRemaining();Toast.makeText(this,(service.isSleepPaused()?"הטיימר מושהה · ":"נותרו ")+(ms/60000)+" דקות",Toast.LENGTH_LONG).show();}}).show();}
    private void defaultTimerDialog(){String[] a={"5 דקות","10 דקות","15 דקות","20 דקות","30 דקות","45 דקות","60 דקות","90 דקות"};new AlertDialog.Builder(this).setTitle("משך ברירת מחדל לטיימר").setItems(a,(d,w)->prefs.edit().putInt("default_timer",new int[]{5,10,15,20,30,45,60,90}[w]).apply()).show();}
    private void equalizerDialog(){
        if(!bound)return;try{if(equalizer!=null)equalizer.release();equalizer=new Equalizer(0,service.getAudioSessionId());equalizer.setEnabled(true);short n=equalizer.getNumberOfPresets();ArrayList<String> labels=new ArrayList<>();for(short i=0;i<n;i++)labels.add(equalizer.getPresetName(i));labels.add("התאמה ידנית לפי תדרים");new AlertDialog.Builder(this).setTitle("אקולייזר").setItems(labels.toArray(new String[0]),(d,w)->{try{if(w==n)manualEqualizerDialog();else{equalizer.usePreset((short)w);prefs.edit().putInt("eq_preset",w).remove("eq_manual").apply();}}catch(Exception ignored){}}).setPositiveButton("סגור",null).show();}catch(Exception e){new AlertDialog.Builder(this).setMessage("האקולייזר אינו נתמך במכשיר או ביציאת השמע הזו.").setPositiveButton("אישור",null).show();}
    }
    private void manualEqualizerDialog(){try{if(equalizer==null)equalizer=new Equalizer(0,service.getAudioSessionId());equalizer.setEnabled(true);short bands=equalizer.getNumberOfBands();short[] range=equalizer.getBandLevelRange();LinearLayout box=new LinearLayout(this);box.setPadding(8,4,8,4);box.setOrientation(1);for(short b=0;b<bands;b++){int center=equalizer.getCenterFreq(b)/1000;TextView label=text(center+" Hz",12,true);box.addView(label);SeekBar bar=new SeekBar(this);bar.setMax(range[1]-range[0]);short saved=(short)prefs.getInt("eq_band_"+b,equalizer.getBandLevel(b));bar.setProgress(saved-range[0]);final short band=b;bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int p,boolean user){if(user){short level=(short)(p+range[0]);try{equalizer.setBandLevel(band,level);}catch(Exception ignored){}}}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){short level=(short)(s.getProgress()+range[0]);prefs.edit().putInt("eq_band_"+band,level).apply();}});box.addView(bar);}ScrollView scroll=new ScrollView(this);scroll.addView(box);new AlertDialog.Builder(this).setTitle("אקולייזר ידני").setView(scroll).setPositiveButton("שמירת התאמה",(d,w)->{prefs.edit().putBoolean("eq_manual",true).apply();}).setNegativeButton("סגירה",null).show();}catch(Exception e){Toast.makeText(this,"לא ניתן להפעיל התאמה ידנית במכשיר הזה",Toast.LENGTH_SHORT).show();}}
    private void settingsDialog(){
        String[] opts={"מצב לילה","עוצמת שמע","אקולייזר","סריקת מוזיקה מחדש","גיבוי נתונים","שחזור נתונים","הפעל/כבה ערבוב חכם","מצב חזרה (כבוי / שיר אחד / כל הרשימה)","סדר השירים","בחירת תיקיות לסריקה / החרגה","התעלם מקבצים קצרים","מצב פשוט","גודל טקסט","איפוס הגדרות","משך ברירת מחדל לטיימר"};
        new AlertDialog.Builder(this).setTitle("הגדרות").setItems(opts,(d,w)->{
            if(w==0){night=!night;prefs.edit().putBoolean("night",night).apply();applyTheme();buildUi();scan();}
            if(w==1)volumeDialog();if(w==2)equalizerDialog();if(w==3)scan();if(w==4)backup();if(w==5)restore();if(w==6){boolean sh=!prefs.getBoolean("shuffle",false);prefs.edit().putBoolean("shuffle",sh).apply();if(bound)service.setShuffle(sh);Toast.makeText(this,sh?"ערבוב חכם הופעל":"ערבוב חכם בוטל",Toast.LENGTH_SHORT).show();}if(w==7){int mode=(prefs.getInt("repeat_mode",0)+1)%3;prefs.edit().putInt("repeat_mode",mode).apply();if(bound)service.setRepeatMode(mode);String[] names={"חזרה כבויה","חזרה על שיר אחד","חזרה על כל הרשימה"};Toast.makeText(this,names[mode],Toast.LENGTH_SHORT).show();}if(w==8)sortDialog();if(w==9)folderExclusionsDialog();if(w==10)minimumDurationDialog();if(w==11){prefs.edit().putBoolean("simple_mode",!prefs.getBoolean("simple_mode",false)).apply();if(playerScreen)showPlayer();else buildUi();}if(w==12)textSizeDialog();if(w==13)new AlertDialog.Builder(this).setMessage("לאפס הגדרות? המועדפים והרשימות לא יימחקו.").setPositiveButton("איפוס",(x,y)->{prefs.edit().clear().apply();night=false;scan();}).setNegativeButton("ביטול",null).show();if(w==14)defaultTimerDialog();
        }).show();
    }
    private void folderExclusionsDialog(){TreeSet<String> dirs=new TreeSet<>();for(Track t:all)dirs.add(folder(t));String[] names=dirs.toArray(new String[0]);Set<String> saved=new HashSet<>(prefs.getStringSet("excluded_folders",new HashSet<String>()));boolean[] checked=new boolean[names.length];for(int i=0;i<names.length;i++)checked[i]=!saved.contains(names[i]);new AlertDialog.Builder(this).setTitle("תיקיות לסריקה").setMultiChoiceItems(names,checked,(d,w,on)->{if(on)saved.remove(names[w]);else saved.add(names[w]);}).setPositiveButton("שמירה",(d,w)->{prefs.edit().putStringSet("excluded_folders",saved).apply();scan();}).setNegativeButton("ביטול",null).show();}
    private void minimumDurationDialog(){String[] a={"ללא סינון","פחות מ-10 שניות","פחות מ-30 שניות","פחות מדקה"};new AlertDialog.Builder(this).setTitle("התעלמות מקבצים קצרים").setItems(a,(d,w)->{long[] v={0,10000,30000,60000};prefs.edit().putLong("min_duration",v[w]).apply();scan();}).show();}
    private void textSizeDialog(){String[] a={"קטן","רגיל","גדול"};new AlertDialog.Builder(this).setTitle("גודל טקסט").setItems(a,(d,w)->{prefs.edit().putFloat("text_scale",new float[]{0.9f,1f,1.15f}[w]).apply();if(playerScreen)showPlayer();else buildUi();}).show();}
    private void sortDialog(){String[] a={"לפי שם השיר","לפי אמן","לפי אלבום","החדשים קודם"};new AlertDialog.Builder(this).setTitle("מיון ספרייה").setItems(a,(d,w)->{prefs.edit().putInt("sort",w).apply();scan();}).show();}
    private void volumeDialog(){int max=audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);SeekBar b=new SeekBar(this);b.setMax(max);b.setProgress(audio.getStreamVolume(AudioManager.STREAM_MUSIC));new AlertDialog.Builder(this).setTitle("עוצמת שמע").setView(b).setPositiveButton("סיום",null).show();b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int p,boolean u){audio.setStreamVolume(AudioManager.STREAM_MUSIC,p,0);}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}});}
    private void backup(){try{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/zip");i.putExtra(Intent.EXTRA_TITLE,"music-player-backup.zip");startActivityForResult(i,30);}catch(Exception e){Toast.makeText(this,"לא ניתן לפתוח יצירת קובץ",Toast.LENGTH_SHORT).show();}}
    private void restore(){Intent i=new Intent(Intent.ACTION_GET_CONTENT);i.setType("application/zip");startActivityForResult(i,31);}
    private String settingsJson(){try{JSONObject j=new JSONObject();for(Map.Entry<String,?> e:prefs.getAll().entrySet()){Object v=e.getValue();if(v instanceof Set){JSONArray a=new JSONArray();for(Object x:(Set<?>)v)a.put(String.valueOf(x));j.put(e.getKey(),a);}else j.put(e.getKey(),v);}return j.toString();}catch(Exception e){return "{}";}}
    private void restoreSettings(String s)throws Exception{JSONObject j=new JSONObject(s);SharedPreferences.Editor ed=prefs.edit().clear();java.util.Iterator<String> it=j.keys();while(it.hasNext()){String k=it.next();Object v=j.get(k);if(v instanceof Boolean)ed.putBoolean(k,(Boolean)v);else if(v instanceof Integer)ed.putInt(k,(Integer)v);else if(v instanceof Long)ed.putLong(k,(Long)v);else if(v instanceof Double)ed.putFloat(k,((Double)v).floatValue());else if(v instanceof JSONArray){JSONArray a=(JSONArray)v;Set<String> set=new HashSet<>();for(int z=0;z<a.length();z++)set.add(a.getString(z));ed.putStringSet(k,set);}else if(v instanceof String)ed.putString(k,(String)v);}ed.apply();}
    @Override protected void onActivityResult(int r,int c,Intent data){super.onActivityResult(r,c,data);if(c!=RESULT_OK||data==null)return;if(r==32){try{Uri u=data.getData();Track t=findCurrent();if(t!=null){try{getContentResolver().takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(Exception ignored){}prefs.edit().putString("cover_"+t.key(),u.toString()).apply();if(cover!=null)cover.setImageURI(u);}}catch(Exception ignored){}return;}if(r==30||r==31){try{Uri u=data.getData();if(r==30){OutputStream raw=getContentResolver().openOutputStream(u);ZipOutputStream z=new ZipOutputStream(raw);zipFile(z,getDatabasePath("music_library.db"),"music_library.db");z.putNextEntry(new ZipEntry("settings.json"));z.write(settingsJson().getBytes("UTF-8"));z.closeEntry();z.close();Toast.makeText(this,"הגיבוי נשמר (רשימות, מועדפים, עריכות והגדרות)",Toast.LENGTH_SHORT).show();}else{db.close();InputStream raw=getContentResolver().openInputStream(u);ZipInputStream z=new ZipInputStream(raw);ZipEntry e;String settings=null;while((e=z.getNextEntry())!=null){if("music_library.db".equals(e.getName())){OutputStream out=new FileOutputStream(getDatabasePath("music_library.db"));copyEntry(z,out);}else if("settings.json".equals(e.getName())){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[4096];int n;while((n=z.read(b))>0)out.write(b,0,n);settings=new String(out.toByteArray(),"UTF-8");}z.closeEntry();}z.close();if(settings!=null)restoreSettings(settings);db=new MusicDb(this);scan();Toast.makeText(this,"הגיבוי שוחזר",Toast.LENGTH_SHORT).show();}}catch(Exception e){db=new MusicDb(this);Toast.makeText(this,"פעולת הגיבוי נכשלה",Toast.LENGTH_SHORT).show();}}}
    private void zipFile(ZipOutputStream z,File f,String name)throws Exception{z.putNextEntry(new ZipEntry(name));FileInputStream in=new FileInputStream(f);byte[] b=new byte[8192];int n;while((n=in.read(b))>0)z.write(b,0,n);in.close();z.closeEntry();}
    private void copyEntry(InputStream i,OutputStream o)throws Exception{byte[] b=new byte[8192];int n;while((n=i.read(b))>0)o.write(b,0,n);o.close();}
    private void copy(InputStream i,OutputStream o)throws Exception{byte[] b=new byte[8192];int n;while((n=i.read(b))>0)o.write(b,0,n);i.close();o.close();}
    @Override public void onBackPressed(){if(playerScreen){buildUi();return;}if(folderFilter!=null||albumFilter!=null||artistFilter!=null){folderFilter=null;albumFilter=null;artistFilter=null;render();return;}super.onBackPressed();}
    @Override public boolean onKeyLongPress(int key,KeyEvent e){if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER){if(playerScreen){new AlertDialog.Builder(this).setTitle("אפשרויות נגן").setItems(new String[]{"טיימר שינה","אקולייזר","שמירת סימנייה","הגדרות"},(d,w)->{if(w==0)sleepDialog();if(w==1)equalizerDialog();if(w==2)saveBookmark();if(w==3)settingsDialog();}).show();return true;}if(list!=null&&list.hasFocus()&&list.getSelectedItemPosition()>=0){int p=list.getSelectedItemPosition();if(section.getSelectedItemPosition()==4)playlistMenu(p);else if(section.getSelectedItemPosition()==8)queueMenu(p);else trackMenu(p);return true;}}return super.onKeyLongPress(key,e);}
    @Override public boolean onKeyDown(int key,KeyEvent e){
        if((key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER)&&e.getRepeatCount()==0)e.startTracking();
        if(playerScreen&& (key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER)){toggle();return true;}
        if(playerScreen&&key==KeyEvent.KEYCODE_DPAD_UP){if(bound)service.seek(10000);return true;}
        if(playerScreen&&key==KeyEvent.KEYCODE_DPAD_DOWN){if(bound)service.seek(-10000);return true;}
        if(playerScreen&&key==KeyEvent.KEYCODE_DPAD_RIGHT){next();return true;}
        if(playerScreen&&key==KeyEvent.KEYCODE_DPAD_LEFT){previous();return true;}
        if(!playerScreen&&key==KeyEvent.KEYCODE_DPAD_DOWN&&search!=null&&search.hasFocus()){
            if(list!=null){list.requestFocus();if(list.getCount()>0&&list.getSelectedItemPosition()<0)list.setSelection(0);}return true;
        }
        if(!playerScreen&&key==KeyEvent.KEYCODE_DPAD_UP&&list!=null&&list.hasFocus()&&list.getSelectedItemPosition()<=0){
            if(search!=null)search.requestFocus();return true;
        }
        if(key==KeyEvent.KEYCODE_DPAD_CENTER||key==KeyEvent.KEYCODE_ENTER){
            if(!playerScreen&&search!=null&&search.hasFocus()){
                if(list!=null){list.requestFocus();if(list.getCount()>0)list.setSelection(0);}return true;
            }
            if(!playerScreen&&list!=null&&list.hasFocus()&&list.getSelectedItemPosition()>=0){selectRow(list.getSelectedItemPosition());return true;}
        }
        if(key==KeyEvent.KEYCODE_VOLUME_UP||key==KeyEvent.KEYCODE_VOLUME_DOWN)return super.onKeyDown(key,e);
        return super.onKeyDown(key,e);
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==12&&g.length>0&&g[0]==0)scan();else if(r==12)status.setText("צריך לאשר גישה לקובצי המוזיקה");}
    @Override protected void onDestroy(){ui.removeCallbacks(ticker);try{unregisterReceiver(receiver);}catch(Exception ignored){}if(bound)unbindService(connection);if(equalizer!=null)equalizer.release();if(db!=null)db.close();super.onDestroy();}
}
