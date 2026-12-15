package app.lockon.rustlab;

import android.app.*;
import android.content.Intent;
import android.net.Uri;
import android.util.AtomicFile;
import java.nio.charset.StandardCharsets;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.widget.*;
import android.util.LruCache;
import java.util.concurrent.*;
import java.io.*;
import org.json.*;

public final class MainActivity extends Activity {
    static { System.loadLibrary("lockon_mobile"); }
    private static native String request(String op, String arg, int n);
    private static native byte[] savedHistory();
    // Serialize requests across configuration changes so saves finish before a new init.
    static final ExecutorService calls = Executors.newSingleThreadExecutor();
    final ThreadPoolExecutor images = new ThreadPoolExecutor(3,3,0,TimeUnit.SECONDS,new LinkedBlockingQueue<>());
    final LruCache<String,Bitmap> cache = new LruCache<String,Bitmap>(24*1024*1024) {
        protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    static int BG=0xff0d1527, PANEL=0xff192740, INK=0xfff3f6ff, SUB=0xffb2c3db,
        MINT=0xff66e3d5, GOLD=0xffffcf70, BLUE=0xff273d5f;
    static final int F=-1, W=-2;
    GridView list;
    DeckTabs openDecks;
    FrameLayout dropZone;
    TextView filterButton, viewButton;
    boolean grid;
    final CatalogTools tools=new CatalogTools(this);
    private volatile JSONObject preferences=new JSONObject();
    private volatile JSONObject cardFile;
    private String catalogPath="";
    static final int PRIVATE_EXPORT=14, CATALOG_IMPORT=15, CATALOG_EXPORT=16;
    JSONObject syncSettings(){return preferences;}
    JSONObject syncCatalog(){return cardFile;}
    String pref(String key,String fallback){return preferences.optString(key,fallback);}
    boolean enabled(String key,boolean fallback){return Boolean.parseBoolean(pref(key,""+fallback));}
    void notice(String text){Toast.makeText(this,text,Toast.LENGTH_LONG).show();}
    void palette() {
        String theme=getPreferences(0).getString("theme","DARK");
        boolean light=theme.equals("LIGHT")||theme.equals("SYSTEM")&&
            (getResources().getConfiguration().uiMode&48)==16;
        if(light)setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        BG=light?0xfff1f5fb:getPreferences(0).getBoolean("black",false)?Color.BLACK:0xff0d1527;
        PANEL=light?0xffffffff:0xff192740; INK=light?0xff11213a:0xfff3f6ff;
        SUB=light?0xff495d78:0xffb2c3db; GOLD=light?0xff895403:0xffffcf70;
        BLUE=light?0xffdbe7f9:0xff273d5f;
        String hex=getPreferences(0).getString("accentHex","");
        boolean system=getPreferences(0).getBoolean("systemColors",false);
        MINT=light?0xff00695f:0xff66e3d5;
        if(system||hex.matches("[a-fA-F0-9]{6}")){
            int rgb=MINT;
            if(system){
                android.util.TypedValue color=new android.util.TypedValue();
                if(android.os.Build.VERSION.SDK_INT>=31)
                    rgb=getColor(light?android.R.color.system_accent1_700:android.R.color.system_accent1_200);
                else if(getTheme().resolveAttribute(android.R.attr.colorAccent,color,true))rgb=color.data;
            }else rgb=Color.parseColor("#"+hex);
            // Accent serves as both foreground and button fill. Keep contrast on both surfaces.
            MINT=rgb;
            for(int step=1;step<=10;step++){
                double ratio=(Color.luminance(MINT)+.05)/(Color.luminance(PANEL)+.05);
                if((light?1/ratio:ratio)>=4.5)break;
                MINT=(int)new android.animation.ArgbEvaluator().evaluate(step/10f,rgb,light?Color.BLACK:Color.WHITE);
            }
        }
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        if(light)getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }
    float fontScale=1;
    TextView count, label, empty, catalog, deck;
    EditText search;
    JSONArray cards=new JSONArray(), issues=new JSONArray();
    boolean inDeck, ready, editable;
    boolean storageReady; // Accessed only on the serial executor
    TextView title;
    JSONObject snapshot;
    int active;
    static final int IMPORT=10, EXPORT=11, ARCHIVE=12, ORIGINAL=13;
    String selectedArchive;
    int generation;
    final Runnable filter=()->send("search",search.getText().toString(),inDeck?1:0);

    int dp(int i) {return Math.round(i*getResources().getDisplayMetrics().density);}
    LinearLayout box(boolean vertical) {
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    GradientDrawable pill(int color,int radius) {
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(dp(radius)); d.setColor(color); return d;
    }
    TextView text(String value,int size,int color,boolean bold) {
        TextView t=new TextView(this);
        t.setText(value); t.setTextSize(size*fontScale); t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    TextView button(String title,View.OnClickListener action) {
        TextView b=text(title,15,MINT,true);
        b.setGravity(Gravity.CENTER); b.setMinHeight(dp(48)); b.setMinWidth(dp(48));
        b.setPadding(dp(8),0,dp(8),0);
        b.setOnClickListener(action); b.setBackground(pill(PANEL,14));
        b.setForeground(getDrawable(android.R.drawable.list_selector_background));
        return b;
    }
    LinearLayout.LayoutParams flex(){return new LinearLayout.LayoutParams(0,W,1);}
    public void onCreate(Bundle state) {
        palette();
        super.onCreate(state);
        grid=getPreferences(0).getBoolean("grid",true);
        fontScale=getPreferences(0).getFloat("scale",1f);
        if(state!=null)selectedArchive=state.getString("selectedArchive");
        LinearLayout root=box(true);
        root.setPadding(dp(14),dp(10),dp(14),dp(10));
        root.setGravity(Gravity.TOP); root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,w)->{
            v.setPadding(dp(14)+w.getSystemWindowInsetLeft(),dp(10)+w.getSystemWindowInsetTop(),
                dp(14)+w.getSystemWindowInsetRight(),dp(10)+w.getSystemWindowInsetBottom());
            return w.consumeSystemWindowInsets();
        });
        LinearLayout header=box(false);
        title=text("Lock On",20,INK,true);
        title.setSingleLine(); title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title,flex());
        title.setOnClickListener(v->{if(ready)DeckTools.browse(this);});
        header.addView(button("Edit",v->{if(ready)DeckTools.menu(this);}));
        LinearLayout.LayoutParams shareSpace=new LinearLayout.LayoutParams(W,W);shareSpace.leftMargin=dp(6);
        header.addView(button("Share",v->{if(ready)ExchangeTools.menu(this);}),shareSpace);
        count=button("0 / 50",v->check());
        count.setTextColor(GOLD); count.setContentDescription("Check main deck");
        LinearLayout.LayoutParams badge=new LinearLayout.LayoutParams(W,W);
        badge.leftMargin=dp(8); header.addView(count,badge);
        root.addView(header,F,W);
        openDecks=new DeckTabs(this,root);
        search=new EditText(this);search.setEnabled(false);
        search.setHint("Search by name, number or text");
        search.setHintTextColor(SUB); search.setTextColor(INK); search.setSingleLine();
        search.setTextSize(16); search.setPadding(dp(16),0,dp(12),0);
        search.setBackground(pill(PANEL,16));
        LinearLayout.LayoutParams input=new LinearLayout.LayoutParams(F,dp(50));
        input.topMargin=dp(8);
        LinearLayout find=box(false);
        find.addView(search,new LinearLayout.LayoutParams(0,dp(50),1));
        filterButton=button("Filters",v->{if(ready)tools.filters();});
        LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(W,W);fp.leftMargin=dp(6);find.addView(filterButton,fp);
        root.addView(find,input);
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){
                search.removeCallbacks(filter); search.postDelayed(filter,160);
            }
        });
        LinearLayout tools=box(false);
        label=text("Opening catalog…",14,SUB,true);
        tools.addView(label,flex());
        viewButton=button(grid?"List":"Grid",v->{
            grid=!grid;getPreferences(0).edit().putBoolean("grid",grid).apply();
            layoutCards();
        });
        viewButton.setBackground(null);tools.addView(viewButton);
        TextView analysis=button("Analysis",v->{if(ready)DeckTools.analysis(this);});
        analysis.setBackground(null);tools.addView(analysis);
        TextView practice=button("Practice",v->{if(ready)Practice.open(this);});
        practice.setBackground(null);tools.addView(practice);root.addView(tools,F,W);
        list=new GridView(this);list.setVerticalSpacing(dp(9)); list.setHorizontalSpacing(dp(9));
        list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);layoutCards();
        empty=text("",17,SUB,false); empty.setGravity(Gravity.CENTER);
        root.addView(list,new LinearLayout.LayoutParams(F,0,1));
        root.addView(empty,new LinearLayout.LayoutParams(F,0,1)); list.setEmptyView(empty);
        dropZone=new FrameLayout(this);dropZone.setVisibility(View.GONE);root.addView(dropZone,F,W);
        LinearLayout nav=box(false);
        catalog=button("Cards",v->select(false));
        deck=button("Editor",v->select(true));
        for(TextView item:new TextView[]{button("Decks",v->{if(ready)DeckTools.browse(this);}),catalog,deck,
                button("Sync",v->{if(ready)SyncTools.menu(this);}),
                button("Settings",v->{if(ready)this.tools.settings();})}){
            item.setPadding(0,0,0,0);item.setSingleLine();item.setMinHeight(dp(48));item.setTextSize(13);
            item.setBackground(null);nav.addView(item,flex());
        }
        nav.setPadding(0,dp(6),0,0);root.addView(nav,F,W);
        tabs();setContentView(root);
        send("init","",0);
    }
    void layoutCards(){
        int width=getResources().getConfiguration().screenWidthDp-28;
        list.setNumColumns(Math.max(1,(width+9)/(grid?157:348)));
        viewButton.setText(grid?"List":"Grid");
        list.setAdapter(adapter);
    }
    void tabs(){
        for(TextView v:new TextView[]{catalog,deck}){
            boolean active=(v==deck)==inDeck;
            v.setSelected(active); v.setTextColor(active?BG:SUB);
            v.setBackground(pill(active?MINT:BG,16));
        }
    }
    void select(boolean next){
        if(!ready)return;
        openDecks.remember();
        openDecks.restore(next);
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(),0);
    }
    public boolean onKeyShortcut(int key,KeyEvent e){
        if(!ready||!e.isCtrlPressed())return super.onKeyShortcut(key,e);
        switch(key){
            case KeyEvent.KEYCODE_F:search.requestFocus();search.selectAll();return true;
            case KeyEvent.KEYCODE_TAB:openDecks.cycle(e.isShiftPressed()?-1:1);return true;
            case KeyEvent.KEYCODE_E:DeckTools.menu(this);return true;
            case KeyEvent.KEYCODE_L:DeckTools.browse(this);return true;
            default:return super.onKeyShortcut(key,e);
        }
    }
    void backups(){
        String[] items={"Import deck backup","Back up all decks","Import private archive","Save library with history","Save an original archive","Current deck details"};
        new AlertDialog.Builder(this).setTitle("Backups & migration").setItems(items,(dialog,i)->{
            switch(i){
                case 0:pick(IMPORT);break;
                case 1:pick(EXPORT);break;
                case 2:pick(ARCHIVE);break;
                case 3:new AlertDialog.Builder(this).setTitle("Save private archive?")
                    .setMessage("Includes deleted decks, earlier versions, settings and your card database. Keep the file private.")
                    .setPositiveButton("Choose file",(d,w)->pick(PRIVATE_EXPORT)).setNegativeButton("Cancel",null).show();break;
                case 4:originals();break;
                default:deckDetails();
            }
        }).setNegativeButton("Close",null).show();
    }
    protected void onSaveInstanceState(Bundle state){
        state.putString("selectedArchive",selectedArchive);
        super.onSaveInstanceState(state);
    }
    void pick(int code){
        boolean load=code==IMPORT||code==ARCHIVE||code==CATALOG_IMPORT;
        Intent file=new Intent(load?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(load?"*/*":"application/json");
        if(!load)file.putExtra(Intent.EXTRA_TITLE,code==ORIGINAL?selectedArchive:(code==PRIVATE_EXPORT?"Private-Lock-On-":code==CATALOG_EXPORT?"Catalog-":"Lock-On-")+System.currentTimeMillis()+".json");
        try{startActivityForResult(file,code);}
        catch(android.content.ActivityNotFoundException ex){
            show("File picker unavailable","Enable a system document picker to transfer backups.");
        }
    }
    void originals(){
        String[] files=getFilesDir().list((dir,name)->name.startsWith("Private-")&&name.endsWith(".json"));
        if(files==null||files.length==0){show("No archives","Import a private archive first.");return;}
        java.util.Arrays.sort(files,java.util.Collections.reverseOrder());
        new AlertDialog.Builder(this).setTitle("Save a private original").setItems(files,(d,i)->{
            selectedArchive=files[i];
            pick(ORIGINAL);
        }).setNegativeButton("Cancel",null).show();
    }
    void retain(String text)throws IOException{
        String time=new java.text.SimpleDateFormat("yyyy-MM-dd-HHmmss",java.util.Locale.ROOT).format(new java.util.Date());
        File temp=File.createTempFile("Private-"+time+"-", ".pending",getFilesDir());
        try(FileOutputStream out=new FileOutputStream(temp)){
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        File target=new File(getFilesDir(),temp.getName().replace(".pending",".json"));
        if(target.exists()||!temp.renameTo(target))throw new IOException("Unable to retain original archive");
    }
    void deckDetails(){
        StringBuilder body=new StringBuilder(snapshot.optString("notes"));
        if(!snapshot.isNull("folder"))body.append("\nFolder · ").append(snapshot.optString("folder"));
        JSONArray tags=snapshot.optJSONArray("tags");
        if(tags.length()>0)body.append("\nTags · ").append(lines(tags).replace("\n\n",", "));
        body.append("\nMatches · ").append(snapshot.optJSONArray("matches").length());
        JSONArray entries=snapshot.optJSONArray("entries");
        for(int i=0;i<entries.length();i++){
            JSONObject e=entries.optJSONObject(i);
            body.append("\n").append(e.optString("section")).append(" · ").append(e.optInt("quantity"))
                .append(" × ").append(e.optString("cardNumber"));
            if(!e.isNull("printingId"))body.append(" (").append(e.optString("printingId")).append(")");
        }
        show(snapshot.optString("name"),body.toString().trim());
    }
    protected void onActivityResult(int code,int status,Intent result){
        super.onActivityResult(code,status,result);
        if(SyncTools.result(this,code,status,result))return;
        if(code>=70&&code<=79){ExchangeTools.result(this,code,status,result);return;}
        if(status!=RESULT_OK||result==null||result.getData()==null)return;
        Uri uri=result.getData();
        if(!"content".equals(uri.getScheme())){show("Unsupported file","Choose a document provider.");return;}
        if(code==IMPORT)send("importFile",uri.toString(),0);
        if(code==CATALOG_IMPORT)tools.openFile(uri,false);
        if(code==CATALOG_EXPORT||code==PRIVATE_EXPORT)saveDocument(uri,code);
        if(code==EXPORT)send("export",uri.toString(),0);
        if(code==ARCHIVE)tools.openFile(uri,true);
        if(code==ORIGINAL&&selectedArchive!=null){
            final File source=new File(getFilesDir(),selectedArchive);
            calls.execute(()->{
                try(InputStream in=new FileInputStream(source);
                    OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("Could not open archive destination");
                    byte[] buf=new byte[16384]; int n;
                    while((n=in.read(buf))!=-1)out.write(buf,0,n);
                }catch(Exception error){
                    runOnUiThread(()->{if(!isDestroyed())show("Could not save archive",error.getMessage());});
                    return;
                }
                runOnUiThread(()->{if(!isDestroyed())Toast.makeText(this,"Original archive saved",Toast.LENGTH_LONG).show();});
            });
        }
    }
    static String read(InputStream stream) throws IOException {
        return read(stream,32*1024*1024);
    }
    static String read(InputStream stream,int max) throws IOException {
        if(stream==null)throw new IOException("Could not open file");
        try(InputStream in=stream; ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            byte[] buf=new byte[16384]; int n;
            while((n=in.read(buf))!=-1){
                if(bytes.size()+n>max)throw new IOException("File exceeds the size limit");
                bytes.write(buf,0,n);
            }
            return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes.toByteArray())).toString();
        }
    }
    JSONObject call(String op,String arg,int n)throws Exception{
        JSONObject reply=new JSONObject(request(op,arg,n));
        if(reply.has("error"))throw new IOException(reply.getString("error"));
        return reply;
    }
    void saveDocument(Uri uri,int code){
        calls.execute(()->{
            try{
                JSONObject doc=cardFile;
                if(code==PRIVATE_EXPORT){
                    JSONObject state=call("syncState","",0);
                    doc=new JSONObject().put("format","lock-on-archive").put("formatVersion",1)
                        .put("revisions",state.getJSONArray("revisions")).put("keptFolders",state.getJSONArray("keptFolders"))
                        .put("catalog",cardFile).put("settings",preferences);
                }
                byte[] data=doc.toString().getBytes(StandardCharsets.UTF_8);
                if(data.length>32*1024*1024)throw new IOException("Archive exceeds the 32 MiB import limit");
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("Cannot open destination");
                    out.write(data);
                }
                runOnUiThread(()->notice("File saved"));
            }catch(Exception e){runOnUiThread(()->notice("Save failed: "+e.getMessage()));}
        });
    }
    // Leave v1 intact. Commit the selected immutable catalog, settings and history together.
    AtomicFile libraryFile(){return new AtomicFile(new File(getFilesDir(),"library-v2"));}
    boolean exists(AtomicFile f){return f.getBaseFile().exists()||new File(f.getBaseFile()+".bak").exists();}
    JSONObject initialize()throws Exception{
        storageReady=false;
        AtomicFile file=libraryFile();
        boolean current=exists(file);
        if(!current)file=new AtomicFile(new File(getFilesDir(),"library-v1"));
        int index=0;
        String saved=null;
        preferences=new JSONObject();catalogPath="";
        if(exists(file)){
            try(DataInputStream input=new DataInputStream(file.openRead())){
                index=input.readInt();
                if(current){
                    preferences=new JSONObject(input.readUTF());catalogPath=input.readUTF();
                    if(!catalogPath.isEmpty()&&!catalogPath.matches("catalog-[0-9a-f-]+[.]json"))throw new IOException("Invalid catalog reference");
                }
                saved=read(input,64*1024*1024);
            }
        }
        cardFile=new JSONObject(read(catalogPath.isEmpty()?getAssets().open("catalog.json"):openFileInput(catalogPath)));
        String old=saved==null?getPreferences(0).getString("deck",""):"";
        boolean restoring=saved!=null||!old.isEmpty();
        JSONObject result=call(restoring?"prepare":"init",tools.configured(cardFile,preferences),0);
        if(saved!=null)result=call("load",saved,index);
        else if(!old.isEmpty())result=call("restore",old,0);
        if(!current)save(result.getInt("active"));
        storageReady=true;
        return result;
    }
    void save(int selected)throws Exception{
        byte[] bytes=savedHistory();
        if(bytes==null)throw new IOException("Could not encode the library");
        if(bytes.length>64*1024*1024)throw new IOException("Library exceeds 64 MiB");
        AtomicFile file=libraryFile();
        FileOutputStream stream=file.startWrite();
        try{
            DataOutputStream out=new DataOutputStream(stream);
            out.writeInt(selected);
            out.writeUTF(preferences.toString());out.writeUTF(catalogPath);
            out.write(bytes);out.flush();stream.getFD().sync();
            file.finishWrite(stream);
        }catch(Exception e){file.failWrite(stream);throw e;}
    }
    void query(String op,String arg,int n,java.util.function.Consumer<JSONObject> callback){
        calls.execute(()->{
            try{
                if(!storageReady)throw new IOException("Reopen the app to load your decks");
                JSONObject reply=call(op,arg,n);
                runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())callback.accept(reply);});
            }catch(Exception ex){runOnUiThread(()->{if(!isDestroyed())notice(ex.getMessage());});}
        });
    }
    void send(String op,String arg,int n){apply(op,arg,n,null);}
    void apply(String op,String arg,int n,Runnable success){
        execute(op,arg,n,success,null,null);
    }
    void applyMirror(String arg,JSONObject prefs,JSONObject catalog,Runnable success){
        execute("mirror",arg,0,success,prefs,catalog);
    }
    void configure(JSONObject prefs,JSONObject catalog,Runnable success){
        execute("configure","",0,success,prefs,catalog);
    }
    void execute(String op,String arg,int n,Runnable success,JSONObject prefs,JSONObject file){
        boolean init=op.equals("init"), step=op.equals("step"), searchOnly=op.equals("search")||op.equals("filters")||op.equals("view");
        boolean change=!init&&!step&&!searchOnly&&!op.equals("export");
        boolean focus=op.equals("switch")||op.equals("new")||op.equals("duplicate")||op.equals("importFile")
            ||op.equals("paste")||op.equals("receiveCopies")||op.equals("archive")||op.equals("undoDelete");
        if(change){openDecks.remember();ready=false;search.removeCallbacks(filter);search.setEnabled(false);}
        final int id=(searchOnly||change)?++generation:generation;
        calls.execute(()->{
            boolean mutated=false;
            try {
                if(!init&&!storageReady)throw new IOException("Reopen the app to load your decks");
                String value=op.equals("importFile")?read(getContentResolver().openInputStream(Uri.parse(arg))):arg;
                if(file!=null||prefs!=null){
                    JSONObject settings=tools.clean(prefs==null?preferences:prefs);
                    // catalogApply validates before replacing the live catalog. Most
                    // preferences do not affect the Rust catalog at all.
                    if(file!=null||!settings.optString("ruleset").equals(preferences.optString("ruleset"))){
                        call("catalogApply",tools.configured(file==null?cardFile:file,settings),0);
                    }
                    mutated=true;
                    String path=catalogPath;
                    if(file!=null){
                        path="catalog-"+java.util.UUID.randomUUID()+".json";
                        byte[] bytes=file.toString().getBytes(StandardCharsets.UTF_8);
                        if(bytes.length>32*1024*1024)throw new IOException("Catalog too large");
                        try(FileOutputStream out=openFileOutput(path,MODE_PRIVATE)){out.write(bytes);out.getFD().sync();}
                    }
                    preferences=settings;catalogPath=path;if(file!=null)cardFile=file;
                }
                JSONObject reply;
                if(init)reply=initialize();
                else if(op.equals("configure"))reply=call("filters",tools.filterText(),0);
                else reply=call(op.equals("importFile")?"import":op,value,n);
                if(op.equals("export")){
                    try(OutputStream out=getContentResolver().openOutputStream(Uri.parse(arg),"wt")){
                        if(out==null)throw new IOException("Could not open backup destination");
                        out.write(reply.getString("backup").getBytes(StandardCharsets.UTF_8));
                    }
                    runOnUiThread(()->notice("Backup saved"));return;
                }
                if(step||change){
                    mutated=true;
                    if(op.equals("archive"))retain(value);
                    save(reply.getInt("active"));
                }
                final JSONObject page=reply;
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    if(init||change){ready=true;search.setEnabled(true);}
                    if(id!=generation&&searchOnly)return;
                    String previousDeck=openDecks.key;
                    if(id==generation)render(page,searchOnly||focus);
                    if(init){
                        tools.start();
                        SyncTools.ready(this);
                    }
                    if(focus)openDecks.restore(true);
                    else if(change&&!previousDeck.equals(openDecks.key))openDecks.restore(inDeck);
                    if(op.equals("mirror"))tools.cachePalette();
                    if(op.equals("importFile")||op.equals("archive"))notice("Imported decks saved");
                    if(success!=null)success.run();
                });
            } catch(Exception ex){
                JSONObject recovered=null;
                if(mutated){
                    try{recovered=initialize();}catch(Exception unavailable){storageReady=false;}
                }
                final JSONObject previous=recovered;
                boolean available=storageReady;
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    ready=available; search.setEnabled(available);
                    if(!available){
                        label.setText("Library unavailable");
                        show("Could not open or save library",ex.getMessage()+"\nReopen Lock On to recover the last saved library.");
                    }else{
                        if(previous!=null){render(previous,true);openDecks.restore(inDeck);}
                        else if(change)filter.run();
                        notice(ex.getMessage());
                    }
                });
            }
        });
    }
    void render(JSONObject reply,boolean top){
        if(reply.has("cards")){
            active=reply.optInt("active");
            openDecks.update(reply);
            editable=reply.optBoolean("editable");cards=reply.optJSONArray("cards");
        }else for(int i=0;i<cards.length();i++){
            JSONObject c=cards.optJSONObject(i);
            if(c.optString("id").equals(reply.optString("id"))){
                try{c.put("qty",reply.optInt("qty"));}catch(JSONException e){filter.run();}
                break;
            }
        }
        snapshot=reply.optJSONObject("deck");title.setText(snapshot.optString("name"));
        issues=reply.optJSONArray("issues");
        count.setText(reply.optInt("total")+" / "+reply.optInt("size",50));
        label.setText((editable?"":"Read-only · ")+(inDeck?"Deck":"Cards")+" · "+cards.length());
        empty.setText(!editable?"See deck details for unavailable cards":inDeck&&search.length()==0?"Add cards from Cards or clear the filters":"No matches");
        adapter.notifyDataSetChanged();
        if(top)list.setSelection(0);
    }
    String lines(JSONArray a){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<a.length();i++)out.append(i==0?"":"\n\n").append(a.optString(i));
        return out.toString();
    }
    void show(String title,String body){
        new AlertDialog.Builder(this).setTitle(title).setMessage(body).setPositiveButton("Done",null).show();
    }
    void check(){
        if(ready)show("Deck check",(issues.length()==0?"Deck meets the rules":lines(issues))+
            "\n\nMain deck only counts non-resource cards. Tap a card to inspect it.\n\nLock On • Rust for Android\nData from gcg-api (gcgapi.com), ODbL 1.0. Card images and text © Bandai. Unaffiliated.");
    }
    InputStream artStream(String key)throws IOException{
        if(!key.matches("[0-9a-f]{64}"))throw new IOException("Missing artwork");
        File local=new File(getFilesDir(),key);
        return local.isFile()?new FileInputStream(local):getAssets().open(key);
    }
    void load(ImageView view,String key,boolean large){
        int sample=large?1:grid?2:4;
        String tag=enabled("showArtwork",true)&&!key.isEmpty()?sample+key:null;
        Object previous=view.getTag();
        if(previous instanceof ArtRequest){
            ArtRequest pending=(ArtRequest)previous;
            if(pending.tag.equals(tag))return;
            images.remove(pending);
        }
        view.setTag(null);
        Bitmap hit=tag==null?null:cache.get(tag);
        view.setImageBitmap(hit);
        if(tag==null||hit!=null||isDestroyed())return;
        ArtRequest request=new ArtRequest(view,tag,key,sample);
        view.setTag(request);
        images.execute(request);
    }
    // Recycled rows drop queued work. A running decode may populate the cache,
    // but only the view's current request can display its result.
    final class ArtRequest implements Runnable {
        final ImageView view;
        final String tag,key;
        final int sample;
        ArtRequest(ImageView view,String tag,String key,int sample){
            this.view=view;this.tag=tag;this.key=key;this.sample=sample;
        }
        Bitmap decode(){
            Bitmap hit=cache.get(tag);
            if(hit!=null)return hit;
            try(InputStream in=artStream(key)){
                BitmapFactory.Options o=new BitmapFactory.Options();o.inSampleSize=sample;
                Bitmap b=BitmapFactory.decodeStream(in,null,o);
                if(b!=null)cache.put(tag,b);
                return b;
            }catch(IOException missing){return null;}
        }
        public void run(){
            Bitmap result=decode();
            runOnUiThread(()->{
                if(view.getTag()!=this||isDestroyed())return;
                view.setTag(null);
                view.setImageBitmap(result);
            });
        }
    }
    final class Row extends LinearLayout {
        ImageView art=new ImageView(MainActivity.this);
        TextView name=text("",16,INK,true), meta=text("",12,SUB,false), qty=text("",16,INK,true);
        JSONObject card;
        TextView minus=button("−",v->change(-1)), plus=button("+",v->change(1));
        Row(){
            super(MainActivity.this); setOrientation(grid?VERTICAL:HORIZONTAL); setGravity(Gravity.CENTER_VERTICAL);
            setBackground(pill(PANEL,17));setPadding(dp(9),dp(9),dp(9),dp(9));
            art.setBackground(pill(BG,7)); art.setClipToOutline(true);
            if(grid){
                int w=getResources().getConfiguration().screenWidthDp-28;
                int cols=Math.max(1,(w+9)/157);
                addView(art,F,dp(Math.round(((w+9)/cols-27)*1.4f)));
            }else addView(art,dp(86),dp(120));
            LinearLayout info=box(true);info.setPadding(grid?0:dp(12),grid?dp(6):0,0,0);
            name.setMaxLines(2);if(grid){name.setLines(2);name.setTextSize(14*fontScale);meta.setSingleLine();meta.setEllipsize(TextUtils.TruncateAt.END);} name.setEllipsize(TextUtils.TruncateAt.END);
            info.addView(name); meta.setPadding(0,dp(3),0,dp(6)); info.addView(meta);
            LinearLayout step=box(false);minus.setBackground(pill(BLUE,14));
            plus.setBackground(pill(MINT,14));plus.setTextColor(BG);
            plus.setTextSize(22);minus.setTextSize(22);qty.setGravity(Gravity.CENTER);
            step.addView(minus);step.addView(qty,flex());step.addView(plus);
            info.addView(step,grid?F:dp(144),W);if(grid)addView(info,F,W);else addView(info,flex());
            setOnClickListener(v->DeckTools.detail(MainActivity.this,card));
            setOnLongClickListener(v->{openDecks.drag(v,card);return true;});
        }
        void change(int delta){if(ready)send("step",card.optString("id"),delta);}
        void bind(JSONObject item){
            card=item;String title=item.optString("name");name.setText(title);
            meta.setText(item.optString("id")+(item.optInt("side")>0?" · Side "+item.optInt("side"):grid?"":"   "+item.optString("kind"))+
                (item.optInt("cost")<0?"":"   Cost "+item.optInt("cost")));
            int q=item.optInt("qty");qty.setText(""+q);minus.setEnabled(editable&&q>0);minus.setAlpha(editable&&q>0?1f:.45f);
            plus.setEnabled(editable);plus.setAlpha(editable?1f:.45f);
            minus.setContentDescription("Remove "+title);plus.setContentDescription("Add "+title);
            art.setVisibility(enabled("showArtwork",true)&&!item.optString("art").isEmpty()?VISIBLE:GONE);
            load(art,item.optString("art"),false);
        }
    }
    final BaseAdapter adapter=new BaseAdapter(){
        public int getCount(){return cards.length();}
        public JSONObject getItem(int i){return cards.optJSONObject(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View old,ViewGroup parent){
            Row r=old==null?new Row():(Row)old;r.bind(getItem(i));return r;
        }
    };
    protected void onResume(){super.onResume();SyncTools.resume(this);}
    protected void onStop(){SyncTools.background(this);super.onStop();}
    protected void onDestroy(){search.removeCallbacks(filter);SyncTools.close(this);images.shutdownNow();super.onDestroy();}
}
