package org.pflavio.chesstactics;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public class ReaderActivity extends Activity {
    private static final int PAPER=0xffdbd6cd, GOLD=0xffd8b583;
    private final ExecutorService io=Executors.newFixedThreadPool(2);
    private SharedPreferences pref;
    private Library lib;
    private LinearLayout root,bar,footer;
    private FrameLayout center;
    private TextView indicator;
    private Button previous,next;
    private WebView web;
    private Site.Page current;
    private boolean ready,focus;
    private final Handler positionHandler=new Handler(Looper.getMainLooper());
    private final Runnable recordPosition=this::save;
    private static final String POSITION_LOG="ReaderPosition";
    private static void positionLog(String message) {
        if(android.util.Log.isLoggable(POSITION_LOG,android.util.Log.DEBUG)) android.util.Log.d(POSITION_LOG,message);
    }
    private final class ReadingView extends WebView {
        ReadingView() { super(ReaderActivity.this); }
        int scrollLimit() { return Math.max(0,computeVerticalScrollRange()-computeVerticalScrollExtent()); }
    }
    private int request;
    private final Deque<String> history=new ArrayDeque<>();
    private Dialog panel;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        pref=getSharedPreferences("reading",MODE_PRIVATE); lib=Library.get(this);
        root=column(); root.setBackgroundColor(Color.BLACK);
        if(Build.VERSION.SDK_INT>=35) root.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets edges=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(edges.left,edges.top,edges.right,edges.bottom); return insets;
        });
        bar=row(); root.addView(bar);
        Button contents=button("Contents",v->catalog());
        bar.addView(contents,new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(button("Search",v->search()));
        bar.addView(button("More",this::menu));
        center=new FrameLayout(this); root.addView(center,new LinearLayout.LayoutParams(-1,0,1));
        footer=row(); root.addView(footer);
        previous=button("‹  Prev",v->open(current.previous,true));
        next=button("Next  ›",v->open(current.next,true));
        indicator=label("",14); indicator.setGravity(Gravity.CENTER);
        footer.addView(previous); footer.addView(indicator,new LinearLayout.LayoutParams(0,-2,1)); footer.addView(next);
        setContentView(root);
        if(state!=null || (getIntent().getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)!=0) setIntent(new Intent(Intent.ACTION_MAIN));
        boot();
    }
    private boolean libraryReady;
    private void boot() {
        bar.setVisibility(View.GONE); footer.setVisibility(View.GONE);
        center.removeAllViews();
        TextView progress=label("Opening the offline book…",18); progress.setGravity(Gravity.CENTER); center.addView(progress);
        io.execute(()->{
            try {
                lib.prepare();
                runOnUiThread(()->{
                    if(isDestroyed()) return;
                    libraryReady=true; bar.setVisibility(View.VISIBLE);
                    String incoming=shared(getIntent()); setIntent(new Intent(Intent.ACTION_MAIN)); String last=pref.getString("last","");
                    if(!incoming.isEmpty()) open(incoming,false);
                    else if(!last.isEmpty()) open(last,false);
                    else welcome();
                });
            } catch(Exception e) {
                runOnUiThread(()->{ if(!isDestroyed()) { center.removeAllViews(); center.addView(button("Retry opening the library",v->boot())); toast(message(e)); } });
            }
        });
    }
    private String shared(Intent intent) {
        if(intent==null) return "";
        if(Intent.ACTION_VIEW.equals(intent.getAction())) return Site.lesson(String.valueOf(intent.getData()));
        if(Intent.ACTION_SEND.equals(intent.getAction())) {
            CharSequence text=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
            String u=Site.fromShared(text==null?"":text.toString());
            if(u.isEmpty()) toast("Share a lesson link from ChessTactics.org.");
            return u;
        }
        return "";
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent);
        if(!libraryReady) return;
        String url=shared(intent); setIntent(new Intent(Intent.ACTION_MAIN));
        if(!url.isEmpty()) { closePanel(); open(url,true); }
    }
    private int dp(int v) { return Math.round(getResources().getDisplayMetrics().density*v); }
    private LinearLayout column() { LinearLayout v=new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); return v; }
    private LinearLayout row() { LinearLayout v=new LinearLayout(this); v.setGravity(Gravity.CENTER_VERTICAL); return v; }
    private TextView label(String s,int sp) {
        TextView v=new TextView(this); v.setText(s); v.setTextSize(sp); v.setTextColor(PAPER); return v;
    }
    private Button button(String s,View.OnClickListener action) {
        Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);
        b.setText(s); b.setAllCaps(false); b.setTextColor(GOLD); b.setMinWidth(dp(48));
        b.setMinimumWidth(dp(48)); b.setPadding(dp(10),0,dp(10),0); b.setOnClickListener(action); return b;
    }
    private void toast(String s) { Toast.makeText(this,s,Toast.LENGTH_LONG).show(); }
    private void welcome() {
        current=null; ready=false; footer.setVisibility(View.GONE);
        LinearLayout page=column(); page.setPadding(dp(24),dp(16),dp(24),dp(16)); page.setGravity(Gravity.CENTER_VERTICAL);
        page.addView(label("Predator at the Chessboard",32));
        page.addView(label("Ward Farnsworth  ·  ChessTactics.org",17));
        TextView intro=label("The complete book and its original diagrams are on this device.",18);
        intro.setPadding(0,dp(24),0,dp(16)); page.addView(intro);
        page.addView(button("Browse contents",v->catalog()));
        page.addView(button("Start reading",v->open(lib.topics().get(0).url,true)));
        center.removeAllViews(); center.addView(page);
    }
    private void save() {
        positionHandler.removeCallbacks(recordPosition);
        if(ready && current!=null && web!=null) {
            int offset=web.getScrollY();
            pref.edit().putInt("y:"+current.url,offset).commit();
            positionLog("Saved scroll offset "+offset);
        }
    }
    @Override protected void onPause() { save(); super.onPause(); }
    @Override protected void onDestroy() {
        positionHandler.removeCallbacks(recordPosition); request++; io.shutdownNow(); discardWeb(); super.onDestroy();
    }
    private void discardWeb() {
        if(web!=null) { center.removeView(web); web.destroy(); web=null; }
    }
    private void open(String url,boolean remember) {
        if(url==null || url.isEmpty()) return;
        save();
        if(remember && current!=null && !current.url.equals(url)) history.push(current.url);
        int token=++request;
        ready=false; current=null; discardWeb();
        center.removeAllViews(); footer.setVisibility(View.GONE);
        ProgressBar progress=new ProgressBar(this);
        center.addView(progress,new FrameLayout.LayoutParams(dp(40),dp(40),Gravity.CENTER));
        io.execute(()->{
            try {
                Site.Page p=lib.page(url);
                runOnUiThread(()->{ if(token==request && !isDestroyed()) showPage(p); });
            } catch(Exception ex) {
                runOnUiThread(()->{
                    if(token!=request || isDestroyed()) return;
                    LinearLayout err=column(); err.setPadding(dp(20),dp(24),dp(20),dp(16));
                    err.addView(label("This lesson is unavailable",24));
                    err.addView(label(""+message(ex),16));
                    err.addView(button("Try again",v->open(url,false)));
                    err.addView(button("Contents",v->catalog()));
                    center.removeAllViews(); center.addView(err);
                });
            }
        });
    }
    private String message(Exception e) { return e.getMessage()==null?"Please try again.":e.getMessage(); }
    private void showPage(Site.Page p) {
        current=p; pref.edit().putString("last",p.url).apply(); center.removeAllViews();
        ReadingView view=new ReadingView(); web=view; view.setBackgroundColor(Color.BLACK);
        view.getSettings().setAllowFileAccess(false); view.getSettings().setAllowContentAccess(false);
        view.getSettings().setJavaScriptEnabled(false); view.getSettings().setBlockNetworkLoads(true);
        view.getSettings().setCacheMode(WebSettings.LOAD_NO_CACHE);
        if(Build.VERSION.SDK_INT>=33) view.getSettings().setAlgorithmicDarkeningAllowed(false);
        view.getSettings().setTextZoom(pref.getInt("size",100));
        final int savedOffset=pref.getInt("y:"+p.url,0);
        view.setOnScrollChangeListener((v,x,y,oldX,oldY)->{
            if(ready && v==web) {
                positionHandler.removeCallbacks(recordPosition);
                positionHandler.postDelayed(recordPosition,160);
            }
        });
        view.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r) {
                String target=r.getUrl().toString(),url=Site.lesson(target);
                if(target.equals("https://creativecommons.org/licenses/by-nc-nd/2.5/")) license();
                else if(target.equals(p.url)) external(p.url);
                else if(!url.isEmpty()) open(url,true);
                else if(Site.HOME.equals(target) || target.equals("https://www.chesstactics.org")) catalog();
                else if(r.hasGesture() && ("https".equals(r.getUrl().getScheme()) || "http".equals(r.getUrl().getScheme())))
                    external(target);
                return true;
            }
            @Override public void onPageFinished(WebView w,String url) {
                if(w!=web) return;
                w.postVisualStateCallback(1,new WebView.VisualStateCallback(){
                    @Override public void onComplete(long id) {
                        if(w!=web || ready) return;
                        restorePosition(view,savedOffset);
                    }
                });
            }
        });
        view.setOnLongClickListener(v->{ if(focus){ setFocus(false); return true; } return false; });
        center.addView(view);
        previous.setEnabled(!p.previous.isEmpty()); next.setEnabled(!p.next.isEmpty());
        indicator.setText(p.number+" / "+p.total);
        footer.setVisibility(focus?View.GONE:View.VISIBLE);
        String shade=String.format(Locale.ROOT,"#%02x%02x%02x",pref.getInt("light",210),pref.getInt("light",210),pref.getInt("light",210));
        String css="*{box-sizing:border-box}html,body{background:#000;color:"+shade+";color-scheme:dark}body{max-width:44em;margin:auto;padding:16px 20px 30px;font:20px/1.54 serif;overflow-wrap:anywhere}header,footer,small{font:14px/1.45 sans-serif;color:#aaa}h1{font-size:1.55em;line-height:1.18;margin:.5em 0 .8em}p{margin:.9em 0}img{display:block;max-width:100%;width:min(100%,410px);height:auto;margin:1em auto .4em;background:white;filter:brightness("+pref.getInt("board",100)+"%)}a{color:#d8b583}footer{margin-top:2em}";
        String html="<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><meta http-equiv='Content-Security-Policy' content=\"default-src 'none'; style-src 'unsafe-inline'; img-src data:\"><style>"+css+"</style></head><body><header>"+TextUtils.htmlEncode(p.trail)+"<br>Position "+Site.id(p.url)+"</header><h1>"+TextUtils.htmlEncode(p.title)+"</h1>"+p.html+"<footer>Ward Farnsworth · Predator at the Chessboard<br><a href='"+TextUtils.htmlEncode(p.url)+"'>ChessTactics.org</a> · <a href='https://creativecommons.org/licenses/by-nc-nd/2.5/'>CC BY-NC-ND 2.5</a></footer></body></html>";
        view.loadDataWithBaseURL("https://reader.invalid/",html,"text/html","UTF-8",null);
    }
    private void restorePosition(ReadingView view,int saved) {
        if(saved==0) { ready=true; return; }
        // WebView may report a finished page before the native scrolling range exists.
        // Wait for a stable layout and confirm the offset after a rendered frame.
        view.post(new Runnable() {
            final long deadline=SystemClock.uptimeMillis()+2500;
            int previousLimit=-1, stableFrames;
            public void run() {
                if(view!=web || ready) return;
                int limit=view.scrollLimit(), target=Math.min(saved,limit);
                if(limit>0 && limit==previousLimit && view.getScrollY()==target) stableFrames++;
                else stableFrames=0;
                previousLimit=limit;
                if(limit>0 && view.getScrollY()!=target) view.scrollTo(0,target);
                if((stableFrames>=3 && limit>=saved) || SystemClock.uptimeMillis()>=deadline) {
                    ready=true;
                    positionLog("Restored requested "+saved+" actual "+view.getScrollY()+" range "+limit);
                } else view.postDelayed(this,45);
            }
        });
    }
    private void external(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)); } catch(ActivityNotFoundException ex) { toast("No browser is available."); }
    }
    private void menu(View anchor) {
        PopupMenu menu=new PopupMenu(this,anchor);
        if(current!=null) { add(menu,bookmarks().contains(current.url)?"Remove bookmark":"Bookmark this position",this::toggleBookmark);
            add(menu,"Share lesson link",this::share); add(menu,"Focus mode",()->setFocus(true)); }
        add(menu,"Bookmarks",this::showBookmarks); 
        add(menu,"Reading settings",this::settings); add(menu,"About and attribution",this::about); menu.show();
    }
    private void add(PopupMenu menu,String title,Runnable action) {
        menu.getMenu().add(title).setOnMenuItemClickListener(i->{ action.run(); return true; });
    }
    private void setFocus(boolean enabled) {
        focus=enabled; bar.setVisibility(focus?View.GONE:View.VISIBLE); footer.setVisibility(focus?View.GONE:View.VISIBLE);
        if(focus) toast("Press Back to show reading controls.");
    }
    private void share() {
        Intent i=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,current.url);
        startActivity(Intent.createChooser(i,"Share original lesson"));
    }
    private Set<String> bookmarks() { return new HashSet<>(pref.getStringSet("bookmarks",Collections.emptySet())); }
    private void toggleBookmark() {
        Set<String> saved=bookmarks(); boolean added=saved.add(current.url);
        if(!added) saved.remove(current.url);
        pref.edit().putStringSet("bookmarks",saved).apply(); toast(added?"Bookmark saved":"Bookmark removed");
    }
    private void closePanel() { if(panel!=null) { panel.dismiss(); panel=null; } }
    private void choices(String title,List<String> labels,Consumer<Integer> choose) {
        closePanel();
        panel=new AlertDialog.Builder(this).setTitle(title).setItems(labels.toArray(new String[0]),(d,i)->choose.accept(i))
            .setNegativeButton("Close",null).show();
    }
    private void showBookmarks() {
        List<String> urls=new ArrayList<>(bookmarks()); Collections.sort(urls);
        if(urls.isEmpty()) { toast("Bookmark a position from the More menu."); return; }
        List<String> labels=new ArrayList<>();
        for(String url:urls) labels.add(Site.id(url)+"   "+lib.scalar("SELECT title FROM page WHERE url=?",url));
        choices("Bookmarks",labels,i->open(urls.get(i),true));
    }
    private void catalog() {
        io.execute(()->{
            try { List<Site.Topic> all=lib.topics(); runOnUiThread(()->{
                if(!isFinishing() && !isDestroyed()) hierarchy(all,0,"Contents");
            }); } catch(Exception e) { runOnUiThread(()->toast(message(e))); }
        });
    }
    private void hierarchy(List<Site.Topic> topics,int level,String title) {
        if(level==2) {
            List<String> names=new ArrayList<>();
            for(Site.Topic t:topics) names.add(Site.topic(t.url)+"   "+t.title);
            choices(title,names,i->positions(topics.get(i))); return;
        }
        Map<String,List<Site.Topic>> groups=new LinkedHashMap<>();
        for(Site.Topic t:topics) groups.computeIfAbsent(level==0?t.part:t.chapter,k->new ArrayList<>()).add(t);
        List<String> names=new ArrayList<>(groups.keySet());
        choices(title,names,i->hierarchy(groups.get(names.get(i)),level+1,names.get(i)));
    }
    private void positions(Site.Topic topic) {
        List<String> urls=new ArrayList<>(),names=new ArrayList<>();
        urls.add(topic.url); names.add("Read from the beginning");
        try(android.database.Cursor c=lib.read("SELECT url,num,total FROM page WHERE topic=? ORDER BY num",Site.topic(topic.url))) {
            while(c.moveToNext()) { urls.add(c.getString(0)); names.add("Position "+c.getInt(1)+" of "+c.getInt(2)); }
        }
        if(urls.size()==1) open(topic.url,true); else choices(topic.title,names,i->open(urls.get(i),true));
    }
    private void search() {
        closePanel();
        LinearLayout box=column(); box.setPadding(dp(16),0,dp(16),0);
        EditText query=new EditText(this); query.setSingleLine(true); query.setHint("Search the entire book"); box.addView(query);
        TextView count=label("",14); box.addView(count);
        ListView list=new ListView(this); box.addView(list,new LinearLayout.LayoutParams(-1,dp(300)));
        ArrayList<String> urls=new ArrayList<>();
        Runnable refresh=()->{
            String term=query.getText().toString().trim(); urls.clear();
            ArrayList<String> labels=new ArrayList<>();
            if(!term.isEmpty()) {
                String pattern="%"+term.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
                try(android.database.Cursor c=lib.read("SELECT p.url,p.title,p.plain FROM page p JOIN topic t ON t.url=(SELECT url FROM page WHERE topic=p.topic AND num=1) WHERE (p.title||' '||t.part||' '||t.chapter||' '||p.plain) LIKE ? ESCAPE '\\' ORDER BY t.rowid,p.num",pattern)) {
                    while(c.moveToNext()) {
                        urls.add(c.getString(0)); String body=c.getString(2);
                        int hit=body.toLowerCase(Locale.ROOT).indexOf(term.toLowerCase(Locale.ROOT));
                        int start=Math.max(0,hit-35),end=Math.min(body.length(),Math.max(start,hit)+90);
                        labels.add(Site.id(c.getString(0))+"   "+c.getString(1)+"\n"+(start>0?"…":"")+body.substring(start,end)+(end<body.length()?"…":""));
                    }
                }
            }
            count.setText(term.isEmpty()?"Search titles, chapters and lesson text.":urls.size()+" matching positions");
            list.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,labels));
        };
        query.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){ refresh.run(); }
            public void afterTextChanged(Editable e){}
        });
        refresh.run(); list.setOnItemClickListener((p,v,i,id)->{ closePanel(); open(urls.get(i),true); });
        panel=new AlertDialog.Builder(this).setTitle("Search").setView(box).setNegativeButton("Close",null).show();
    }
    private void settings() {
        closePanel(); LinearLayout box=column(); box.setPadding(dp(16),dp(8),dp(16),dp(8));
        slider(box,"Text size","size",80,180,100); slider(box,"Text brightness","light",85,255,210);
        slider(box,"Diagram brightness","board",30,100,100);
        panel=new AlertDialog.Builder(this).setTitle("Reading settings").setView(box).setPositiveButton("Done",(d,w)->{
            if(current!=null) open(current.url,false);
        }).show();
    }
    private void slider(LinearLayout box,String name,String key,int min,int max,int initial) {
        TextView text=label(name,16); box.addView(text);
        SeekBar seek=new SeekBar(this); seek.setContentDescription(name); seek.setMax(max-min); seek.setProgress(pref.getInt(key,initial)-min);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar s){} public void onStopTrackingTouch(SeekBar s){}
            public void onProgressChanged(SeekBar s,int p,boolean fromUser){ if(fromUser) pref.edit().putInt(key,min+p).apply(); }
        }); box.addView(seek);
    }
    private void about() {
        String pages=lib.scalar("SELECT count(*) FROM page"), topics=lib.scalar("SELECT count(*) FROM topic");
        new AlertDialog.Builder(this).setTitle("About this reader")
            .setMessage("Predator at the Chessboard by Ward Farnsworth, from ChessTactics.org. The original book and diagrams are distributed noncommercially under CC BY-NC-ND 2.5.\n\n"+pages+" positions across "+topics+" topics are available offline. Reading settings apply only to the on-screen presentation. Bookmarks and reading progress stay on this device.")
            .setPositiveButton("Close",null).setNeutralButton("Offline license",(d,w)->license())
            .setNegativeButton("Source website",(d,w)->external("https://chesstactics.org/")).show();
    }
    private void license() {
        try {
            new AlertDialog.Builder(this).setTitle("Attribution and license")
                .setMessage("Ward Farnsworth · Predator at the Chessboard\nhttps://www.chesstactics.org/\nhttps://creativecommons.org/licenses/by-nc-nd/2.5/\n\n"+lib.assetText("CC-BY-NC-ND-2.5.txt")+"\n\n"+lib.assetText("jsoup-LICENSE.txt"))
                .setPositiveButton("Close",null).show();
        } catch(IOException e) { toast(message(e)); }
    }
    @Override public void onBackPressed() {
        if(focus){ setFocus(false); return; }
        if(!history.isEmpty()){ open(history.pop(),false); return; }
        super.onBackPressed();
    }
}
