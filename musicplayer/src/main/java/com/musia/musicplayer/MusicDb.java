package com.musia.musicplayer;

import android.content.*;
import android.database.*;
import android.database.sqlite.*;
import java.util.*;

public class MusicDb extends SQLiteOpenHelper {
    public MusicDb(Context c){super(c,"music_library.db",null,2);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE edits(uri TEXT PRIMARY KEY,title TEXT,artist TEXT,album TEXT,genre TEXT,year TEXT,comment TEXT,album_artist TEXT,track_no TEXT)");
        d.execSQL("CREATE TABLE playlists(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL)");
        d.execSQL("CREATE TABLE playlist_items(playlist_id INTEGER,uri TEXT,position INTEGER)");
        d.execSQL("CREATE TABLE favorites(uri TEXT PRIMARY KEY)");
        d.execSQL("CREATE TABLE history(uri TEXT PRIMARY KEY,title TEXT,played_at INTEGER,plays INTEGER)");
        d.execSQL("CREATE TABLE bookmarks(uri TEXT PRIMARY KEY,position INTEGER,title TEXT)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int o,int n){if(o<2){d.execSQL("ALTER TABLE edits ADD COLUMN album_artist TEXT");d.execSQL("ALTER TABLE edits ADD COLUMN track_no TEXT");}}
    public Map<String,String> edit(String uri){Map<String,String> m=new HashMap<>();Cursor c=getReadableDatabase().rawQuery("SELECT title,artist,album,genre,year,comment,album_artist,track_no FROM edits WHERE uri=?",new String[]{uri});try{if(c.moveToFirst()){String[] k={"title","artist","album","genre","year","comment","album_artist","track_no"};for(int i=0;i<k.length;i++)m.put(k[i],c.getString(i));}}finally{c.close();}return m;}
    public void saveEdit(String uri,String[] v){ContentValues x=new ContentValues();x.put("uri",uri);String[] k={"title","artist","album","genre","year","comment","album_artist","track_no"};for(int i=0;i<k.length;i++)x.put(k[i],v[i]);getWritableDatabase().insertWithOnConflict("edits",null,x,SQLiteDatabase.CONFLICT_REPLACE);}
    public void favorite(String uri,boolean yes){if(yes){ContentValues v=new ContentValues();v.put("uri",uri);getWritableDatabase().insertWithOnConflict("favorites",null,v,SQLiteDatabase.CONFLICT_REPLACE);}else getWritableDatabase().delete("favorites","uri=?",new String[]{uri});}
    public boolean isFavorite(String uri){Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM favorites WHERE uri=?",new String[]{uri});try{return c.moveToFirst();}finally{c.close();}}
    public ArrayList<String> favorites(){return strings("SELECT uri FROM favorites ORDER BY uri");}
    public void history(String uri,String title){SQLiteDatabase d=getWritableDatabase();d.execSQL("INSERT OR REPLACE INTO history(uri,title,played_at,plays) VALUES(?,?,?,COALESCE((SELECT plays+1 FROM history WHERE uri=?),1))",new Object[]{uri,title,System.currentTimeMillis(),uri});}
    public ArrayList<String> history(){return strings("SELECT uri FROM history ORDER BY played_at DESC");}
    public void bookmark(String uri,int pos,String title){ContentValues v=new ContentValues();v.put("uri",uri);v.put("position",pos);v.put("title",title);getWritableDatabase().insertWithOnConflict("bookmarks",null,v,SQLiteDatabase.CONFLICT_REPLACE);}
    public int bookmark(String uri){Cursor c=getReadableDatabase().rawQuery("SELECT position FROM bookmarks WHERE uri=?",new String[]{uri});try{return c.moveToFirst()?c.getInt(0):0;}finally{c.close();}}
    public void removeBookmark(String uri){getWritableDatabase().delete("bookmarks","uri=?",new String[]{uri});}
    public ArrayList<String> bookmarks(){return strings("SELECT uri FROM bookmarks ORDER BY title");}
    public long createPlaylist(String name){ContentValues v=new ContentValues();v.put("name",name);return getWritableDatabase().insert("playlists",null,v);}
    public ArrayList<String> playlistNames(){ArrayList<String> a=new ArrayList<>();Cursor c=getReadableDatabase().rawQuery("SELECT name FROM playlists ORDER BY name",null);try{while(c.moveToNext())a.add(c.getString(0));}finally{c.close();}return a;}
    public ArrayList<Long> playlistIds(){ArrayList<Long>a=new ArrayList<>();Cursor c=getReadableDatabase().rawQuery("SELECT id FROM playlists ORDER BY name",null);try{while(c.moveToNext())a.add(c.getLong(0));}finally{c.close();}return a;}
    public void addToPlaylist(long id,String uri){ContentValues v=new ContentValues();v.put("playlist_id",id);v.put("uri",uri);v.put("position",System.currentTimeMillis());getWritableDatabase().insert("playlist_items",null,v);}
    public ArrayList<String> playlist(long id){ArrayList<String>a=new ArrayList<>();Cursor c=getReadableDatabase().rawQuery("SELECT uri FROM playlist_items WHERE playlist_id=? ORDER BY position",new String[]{String.valueOf(id)});try{while(c.moveToNext())a.add(c.getString(0));}finally{c.close();}return a;}
    public void removePlaylistItem(long id,String uri){getWritableDatabase().delete("playlist_items","playlist_id=? AND uri=?",new String[]{String.valueOf(id),uri});}
    public void reorderPlaylist(long id,ArrayList<String> uris){SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{d.delete("playlist_items","playlist_id=?",new String[]{String.valueOf(id)});for(int i=0;i<uris.size();i++){ContentValues v=new ContentValues();v.put("playlist_id",id);v.put("uri",uris.get(i));v.put("position",i);d.insert("playlist_items",null,v);}d.setTransactionSuccessful();}finally{d.endTransaction();}}
    public void renamePlaylist(long id,String name){ContentValues v=new ContentValues();v.put("name",name);getWritableDatabase().update("playlists",v,"id=?",new String[]{String.valueOf(id)});}
    public void deletePlaylist(long id){SQLiteDatabase d=getWritableDatabase();d.delete("playlist_items","playlist_id=?",new String[]{String.valueOf(id)});d.delete("playlists","id=?",new String[]{String.valueOf(id)});}
    public ArrayList<String> strings(String sql){ArrayList<String>a=new ArrayList<>();Cursor c=getReadableDatabase().rawQuery(sql,null);try{while(c.moveToNext())a.add(c.getString(0));}finally{c.close();}return a;}
}
