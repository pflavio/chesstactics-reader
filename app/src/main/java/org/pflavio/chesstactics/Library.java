package org.pflavio.chesstactics;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Base64;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

final class Library {
    private static Library instance;
    private final Context context;
    private SQLiteDatabase db;
    static synchronized Library get(Context c) {
        if (instance == null) instance = new Library(c.getApplicationContext());
        return instance;
    }
    private Library(Context c) { context=c; }

    // Install the read-only index atomically. A terminated first launch can start again.
    synchronized void prepare() throws IOException {
        if(db!=null) return;
        File file=new File(context.getFilesDir(),"book.db");
        String edition=assetText("edition.txt").trim();
        android.content.SharedPreferences state=context.getSharedPreferences("library",Context.MODE_PRIVATE);
        if(!file.exists() || !edition.equals(state.getString("edition",""))) {
            File temp=File.createTempFile("book-",".partial",context.getFilesDir());
            try(InputStream in=context.getAssets().open("book.db"); FileOutputStream out=new FileOutputStream(temp)) {
                byte[] buf=new byte[65536]; int n;
                while((n=in.read(buf))!=-1) out.write(buf,0,n);
                out.getFD().sync();
                Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            } finally { temp.delete(); }
            state.edit().putString("edition",edition).commit();
        }
        db=SQLiteDatabase.openDatabase(file.getPath(),null,SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS);
    }
    private byte[] asset(String name) throws IOException {
        try(InputStream in=context.getAssets().open(name); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buf=new byte[8192]; int n;
            while((n=in.read(buf))!=-1) out.write(buf,0,n);
            return out.toByteArray();
        }
    }
    String assetText(String name) throws IOException { return new String(asset(name),StandardCharsets.UTF_8); }
    List<Site.Topic> topics() {
        List<Site.Topic> rows=new ArrayList<>();
        try(Cursor c=read("SELECT part,chapter,title,url FROM topic ORDER BY rowid")) {
            while(c.moveToNext()) rows.add(new Site.Topic(c.getString(0),c.getString(1),c.getString(2),c.getString(3)));
        }
        return rows;
    }
    Cursor read(String query,String... params) { return db.rawQuery(query,params); }
    String scalar(String query,String... params) {
        try(Cursor c=read(query,params)) { return c.moveToFirst()?c.getString(0):""; }
    }
    static String fileName(String url) {
        try {
            byte[] bytes=MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
            StringBuilder name=new StringBuilder();
            for(byte b:bytes) name.append(String.format(Locale.ROOT,"%02x",b & 255));
            return name + url.substring(url.lastIndexOf('.')).toLowerCase(Locale.ROOT);
        } catch(java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    Site.Page page(String url) throws IOException {
        String key=Site.topic(url);
        if(key.isEmpty()) throw new IOException("This is not a book position.");
        String id=Site.id(url);
        String number=id.substring(id.lastIndexOf('.')+1);
        try(Cursor c=read("SELECT url, original FROM page WHERE topic=? AND num=?",key,number)) {
            if(!c.moveToFirst()) throw new IOException("This position is outside the saved edition.");
            Site.Page page=Site.parse(c.getString(0),new String(c.getBlob(1),StandardCharsets.UTF_8));
            for(String source:page.images) {
                String name=fileName(source);
                String type=name.endsWith(".svg")?"image/svg+xml":MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(name.lastIndexOf('.')+1));
                String data="data:"+type+";base64,"+Base64.encodeToString(asset("media/"+name),Base64.NO_WRAP);
                page.html=page.html.replace("src=\""+source.replace("&","&amp;")+"\"","src=\""+data+"\"");
            }
            return page;
        }
    }
}
