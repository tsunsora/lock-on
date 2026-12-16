package app.lockon.rustlab;

import android.app.*;
import android.animation.ValueAnimator;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.view.animation.PathInterpolator;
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
        MINT=0xff66e3d5, GOLD=0xffffcf70, BLUE=0xff273d5f, DANGER=0xffffaca5;
    static final int F=-1, W=-2;
    GridView list;
    DeckTabs openDecks;
    FrameLayout dropZone;
    FilterButton filterButton;
    private PressButton viewButton;
    boolean grid;
    final CatalogTools tools=new CatalogTools(this);
    AppUpdates updates;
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
        DANGER=light?0xffa62524:0xffffaca5;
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
    private Typeface headings;
    private View tabMarker;
    final PathInterpolator ease=new PathInterpolator(.2f,0,0,1);
    float fontScale=1;
    boolean motion(){
        return ValueAnimator.areAnimatorsEnabled()&&!"REDUCED".equals(pref("settings.motion","SYSTEM"));
    }
    Drawable icon(String name,int tint){
        Drawable icon=getDrawable(getResources().getIdentifier("ui_"+name,"drawable",getPackageName())).mutate();
        icon.setTint(tint);
        return icon;
    }
    // Touch feedback transforms the drawing, never the layout or its touch targets.
    void interactive(View view,int radius){
        StateListDrawable wash=new StateListDrawable();
        wash.addState(new int[]{android.R.attr.state_pressed},pill((INK&0xffffff)|0x15000000,radius));
        GradientDrawable focus=pill(Color.TRANSPARENT,radius);focus.setStroke(dp(2),MINT);
        wash.addState(new int[]{android.R.attr.state_focused},focus);
        wash.addState(new int[]{android.R.attr.state_hovered},pill((INK&0xffffff)|0x0a000000,radius));
        wash.addState(new int[0],pill(Color.TRANSPARENT,radius));
        view.setForeground(wash);
    }
    void press(View v,boolean pressed){
        boolean animate=motion()&&v.isAttachedToWindow();
        float end=pressed&&animate ? .97f : 1;
        if(!animate){
            v.setScaleX(end);v.setScaleY(end);return;
        }
        v.animate().scaleX(end).scaleY(end).setDuration(pressed?65:90).setInterpolator(ease);
    }
    void arrive(View v,int dx){
        if(!motion())return;
        v.animate().cancel();
        v.setTranslationX(dp(dx));v.setAlpha(.45f);
        v.animate().translationX(0).alpha(1).setDuration(140).setInterpolator(ease);
    }
    void roll(TextView v,int direction){
        if(!motion())return;
        v.setTranslationY(dp(direction>0?5:-5));
        v.setAlpha(.45f);
        v.animate().translationY(0).alpha(1).setDuration(140).setInterpolator(ease);
    }
    final class PressButton extends TextView {
        private Drawable symbol;
        PressButton(){super(MainActivity.this);}
        void symbol(Drawable icon){symbol=icon;invalidate();}
        @Override protected void onDraw(Canvas canvas){
            if(symbol==null){super.onDraw(canvas);return;}
            int size=dp(24),l=(getWidth()-size)/2,t=(getHeight()-size)/2;
            symbol.setBounds(l,t,l+size,t+size);symbol.draw(canvas);
        }
        @Override public void setPressed(boolean down){
            boolean changed=isPressed()!=down;
            super.setPressed(down);
            if(changed)press(this,down);
        }
    }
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
        l.setBaselineAligned(false);
        return l;
    }
    GradientDrawable pill(int color,int radius) {
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(dp(radius)); d.setColor(color); return d;
    }
    TextView text(String value,int size,int color,boolean bold) {
        TextView t=new TextView(this);
        t.setText(value); t.setTextSize(size*fontScale); t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    // Leave native dialog actions and list semantics intact, including keyboard handling.
    AlertDialog.Builder alert(String title){return alert(title,MINT);}
    AlertDialog.Builder alert(String title,int positiveColor){
        TextView heading=text(title,19,INK,true);
        heading.setGravity(Gravity.CENTER);
        heading.setMinHeight(dp(56));
        heading.setMaxLines(3);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setPadding(dp(18),dp(14),dp(18),dp(10));
        if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        return new AlertDialog.Builder(this){
            @Override public AlertDialog create(){
                AlertDialog dialog=super.create();
                Window window=dialog.getWindow();
                window.setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(pill(PANEL,22),dp(12)));
                if(!motion())window.setWindowAnimations(0);
                dialog.setOnShowListener(ignored->{
                    for(int which:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){
                        Button b=dialog.getButton(which);
                        if(b!=null){
                            b.setAllCaps(false);
                            b.setTextColor(which==AlertDialog.BUTTON_POSITIVE?positiveColor:MINT);
                            b.setGravity(Gravity.CENTER);
                        }
                    }
                });
                return dialog;
            }
        }.setCustomTitle(heading);
    }
    PressButton button(String title,View.OnClickListener action) {
        PressButton b=new PressButton();
        b.setText(title);b.setTextSize(15*fontScale);b.setTextColor(MINT);
        b.setIncludeFontPadding(false);b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER); b.setMinHeight(dp(48)); b.setMinWidth(dp(48));
        b.setPadding(dp(8),0,dp(8),0);
        b.setOnClickListener(action); b.setBackground(pill(PANEL,14));
        interactive(b,14);
        return b;
    }
    TextView stepButton(boolean add,View.OnClickListener action){
        PressButton b=button("",v->{
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            action.onClick(v);
        });
        b.setContentDescription(add?"Add":"Remove");
        b.setBackground(pill(add?MINT:BLUE,14));
        b.setPadding(0,0,0,0);
        b.symbol(icon(add?"plus":"minus",add?BG:MINT));
        return b;
    }
    LinearLayout.LayoutParams flex(){return new LinearLayout.LayoutParams(0,W,1);}
    // Android 12+ already provides the splash. Animate that surface rather than drawing
    // a second logo over the first rendered screen. Keep the new APIs out of older builds.
    @android.annotation.TargetApi(31)
    private static final class Launch {
        static void install(MainActivity owner,View content,View navigation){
            owner.getSplashScreen().setOnExitAnimationListener(splash->{
                boolean move=owner.motion()&&!owner.getPreferences(0).getBoolean("reduced",false);
                View icon=splash.getIconView();
                if(move){
                    if(icon!=null)icon.animate().scaleX(.4f).scaleY(.4f).rotation(90).alpha(0)
                        .setDuration(230).setInterpolator(owner.ease);
                    content.setTranslationY(owner.dp(14));
                    content.animate().translationY(0).setDuration(330).setInterpolator(owner.ease);
                    navigation.setTranslationY(owner.dp(18));
                    navigation.animate().translationY(0).setDuration(290).setStartDelay(140).setInterpolator(owner.ease);
                }
                splash.setClickable(false);
                splash.animate().alpha(0).setStartDelay(move?90:0).setDuration(move?190:0)
                    .setInterpolator(owner.ease).withEndAction(splash::remove);
            });
        }
    }
    public void onCreate(Bundle state) {
        palette();
        headings=Typeface.createFromAsset(getAssets(),"quicksand-bold.ttf");
        super.onCreate(state);
        updates=AppUpdates.get(this);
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
        title.setTypeface(headings);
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
        search.setContentDescription("Search by name, number or text");
        search.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob)->{
            int room=r-l-search.getPaddingLeft()-search.getPaddingRight();
            String full="Search by name, number or text";
            String hint=search.getPaint().measureText(full)<=room?full:"Search cards";
            if(!TextUtils.equals(search.getHint(),hint))search.setHint(hint);
        });
        search.setHintTextColor(SUB); search.setTextColor(INK); search.setSingleLine();
        search.setTextSize(16*fontScale);search.setIncludeFontPadding(false);
        search.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        search.setPadding(dp(16),0,dp(12),0);
        search.setBackground(pill(PANEL,16));
        LinearLayout.LayoutParams input=new LinearLayout.LayoutParams(F,dp(50));
        input.topMargin=dp(8);
        LinearLayout find=box(false);
        find.addView(search,new LinearLayout.LayoutParams(0,dp(50),1));
        filterButton=new FilterButton(this);
        LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(W,W);fp.leftMargin=dp(6);find.addView(filterButton.view,fp);
        root.addView(find,input);
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){
                search.removeCallbacks(filter); search.postDelayed(filter,100);
            }
        });
        LinearLayout tools=box(false);
        label=text("Opening catalog…",14,SUB,true);
        label.setMaxLines(2);label.setEllipsize(TextUtils.TruncateAt.END);
        tools.addView(label,flex());
        viewButton=button(grid?"List":"Grid",v->{
            grid=!grid;getPreferences(0).edit().putBoolean("grid",grid).apply();
            layoutCards();
        });
        viewButton.setBackground(null);
        tools.addView(viewButton);
        TextView analysis=button("Analysis",v->{if(ready)DeckTools.analysis(this);});
        analysis.setBackground(null);tools.addView(analysis);
        TextView practice=button("Practice",v->{if(ready)Practice.open(this);});
        practice.setBackground(null);tools.addView(practice);root.addView(tools,F,W);
        list=new GridView(this);list.setVerticalSpacing(dp(9)); list.setHorizontalSpacing(dp(9));
        list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        layoutCards();
        empty=text("",17,SUB,false); empty.setGravity(Gravity.CENTER);
        root.addView(list,new LinearLayout.LayoutParams(F,0,1));
        root.addView(empty,new LinearLayout.LayoutParams(F,0,1)); list.setEmptyView(empty);
        dropZone=new FrameLayout(this);dropZone.setVisibility(View.GONE);root.addView(dropZone,F,W);
        FrameLayout bar=new FrameLayout(this);
        tabMarker=new View(this);tabMarker.setBackground(pill(MINT,16));
        bar.addView(tabMarker,0,dp(56));
        LinearLayout nav=box(false);
        catalog=button("Cards",v->select(false));
        deck=button("Editor",v->select(true));
        String[] navIcons={"decks","cards","edit","sync","settings"};
        for(TextView item:new TextView[]{button("Decks",v->{if(ready)DeckTools.browse(this);}),catalog,deck,
                button("Sync",v->{if(ready)SyncTools.menu(this);}),
                button("Settings",v->{if(ready)this.tools.settings();})}){
            String iconName=navIcons[nav.getChildCount()];
            item.setPadding(0,dp(5),0,dp(5));item.setMaxLines(1);item.setMinHeight(dp(56));
            item.setTextColor(SUB);
            item.setCompoundDrawablesWithIntrinsicBounds(null,icon(iconName,SUB),null,null);
            item.setCompoundDrawablePadding(dp(2));
            item.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            item.setBackground(null);nav.addView(item,flex());
        }
        nav.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fitTab(false));
        bar.addView(nav,F,dp(56));
        LinearLayout.LayoutParams navParams=new LinearLayout.LayoutParams(F,dp(56));
        navParams.topMargin=dp(6);root.addView(bar,navParams);
        tabs();setContentView(root);
        if(state==null&&Build.VERSION.SDK_INT>=31)Launch.install(this,root,bar);
        send("init","",0);
    }
    void layoutCards(){
        int width=getResources().getConfiguration().screenWidthDp-28;
        list.setNumColumns(Math.max(1,(width+9)/(grid?157:348)));
        viewButton.setText("");
        viewButton.setContentDescription(grid?"List":"Grid");
        viewButton.symbol(icon(grid?"list":"grid",MINT));
        // Keep separate row pools for the two layouts instead of rebuilding every
        // button, drawable and text view when switching back to a recent layout.
        if(list.getAdapter()==null)list.setAdapter(adapter);
        else {adapter.notifyDataSetChanged();list.setSelection(0);}
        if(ready)arrive(list,grid?-12:12);
    }
    void fitTab(boolean animate){
        TextView selected=inDeck?deck:catalog;
        if(selected.getWidth()==0)return;
        ViewGroup.LayoutParams lp=tabMarker.getLayoutParams();
        if(lp.width!=selected.getWidth()){
            lp.width=selected.getWidth();tabMarker.setLayoutParams(lp);
        }
        tabMarker.animate().cancel();
        if(animate&&motion())tabMarker.animate().translationX(selected.getLeft()).setDuration(140).setInterpolator(ease);
        else tabMarker.setTranslationX(selected.getLeft());
    }
    void tabs(){
        for(TextView v:new TextView[]{catalog,deck}){
            boolean active=(v==deck)==inDeck;
            v.setSelected(active);v.setTextColor(active?BG:SUB);
            v.getCompoundDrawables()[1].setTint(active?BG:SUB);
        }
        fitTab(true);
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
        alert("Backups & migration").setItems(items,(dialog,i)->{
            switch(i){
                case 0:pick(IMPORT);break;
                case 1:pick(EXPORT);break;
                case 2:pick(ARCHIVE);break;
                case 3:alert("Save private archive?")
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
        alert("Save a private original").setItems(files,(d,i)->{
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
        call("prepare",tools.configured(cardFile,preferences),0);
        if(saved!=null)call("loadProfile",saved,index);
        else if(!old.isEmpty())call("restoreProfile",old,0);
        // A v1 migration or missing selection uses the original library index.
        String selected=current?getPreferences(0).getString("resumeDeck",""):"";
        DeckTabs.Position start=new DeckTabs.Position(selected,tools.defaults());
        JSONObject result=call("startView",start.view(),tools.startsInEditor()?1:0);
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
        // Full saves commit the selected index and history together, including
        // after import, deletion or sync. An older tab hint must not override it.
        if(getPreferences(0).contains("resumeDeck"))getPreferences(0).edit().remove("resumeDeck").apply();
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
        boolean switching=op.equals("switch");
        boolean focus=switching||op.equals("new")||op.equals("duplicate")||op.equals("importFile")
            ||op.equals("paste")||op.equals("receiveCopies")||op.equals("archive")||op.equals("undoDelete");
        if(change){openDecks.remember();ready=false;search.removeCallbacks(filter);search.setEnabled(false);}
        DeckTabs.Position target=switching?openDecks.destination(n):null;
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
                else if(switching)reply=call("switch",target.view(),n);
                else if(op.equals("configure"))reply=call("filters",tools.filterText(),0);
                else reply=call(op.equals("importFile")?"import":op,value,n);
                if(op.equals("export")){
                    try(OutputStream out=getContentResolver().openOutputStream(Uri.parse(arg),"wt")){
                        if(out==null)throw new IOException("Could not open backup destination");
                        out.write(reply.getString("backup").getBytes(StandardCharsets.UTF_8));
                    }
                    runOnUiThread(()->notice("Backup saved"));return;
                }
                if(switching){
                    getPreferences(0).edit().putString("resumeDeck",target.id).putBoolean("editor",true).apply();
                }else if(step||change){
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
                    if(id==generation){
                        int previousTotal=snapshot==null?0:total;
                        boolean legal=snapshot!=null&&issues.length()==0;
                        if(init){inDeck=tools.startsInEditor();tabs();tools.setFilters(tools.defaults());}
                        Runnable restore=switching?openDecks.bind(target,true):null;
                        render(page,searchOnly||focus);
                        if(restore!=null)restore.run();
                        if(step||op.equals("adjust")||op.equals("side")){
                            if(total!=previousTotal)roll(count,total-previousTotal);
                            if(!legal&&issues.length()==0)legalPulse();
                            if(motion())list.post(()->{
                                for(int j=0;j<list.getChildCount();j++){
                                    Row row=(Row)list.getChildAt(j);
                                    if(arg.equals(row.card.optString("id"))){row.feedback(n);break;}
                                }
                            });
                        }
                    }
                    if(init){
                        tools.start();
                        SyncTools.ready(this);
                    }
                    if(!switching){
                        if(focus)openDecks.restore(true);
                        else if(change&&!previousDeck.equals(openDecks.key))openDecks.restore(inDeck);
                    }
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
    int total;
    void legalPulse(){
        count.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if(!motion())return;
        count.setRotationX(70);
        count.animate().rotationX(0).setDuration(190).setInterpolator(ease);
        GradientDrawable rim=pill(Color.TRANSPARENT,14);
        rim.setStroke(dp(2),GOLD);
        flash(count,rim,360);
    }
    void flash(View v,GradientDrawable effect,long duration){
        effect.setBounds(0,0,v.getWidth(),v.getHeight());
        v.getOverlay().add(effect);
        ValueAnimator fade=ValueAnimator.ofInt(255,255,0);
        fade.setDuration(duration);
        fade.addUpdateListener(anim->effect.setAlpha((int)anim.getAnimatedValue()));
        fade.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator animator){v.getOverlay().remove(effect);}
        });
        fade.start();
    }
    void render(JSONObject reply,boolean top){
        boolean full=reply.has("cards");
        if(full){
            active=reply.optInt("active");
            openDecks.update(reply);
            editable=reply.optBoolean("editable");cards=reply.optJSONArray("cards");
        }else for(int i=0;i<cards.length();i++){
            JSONObject c=cards.optJSONObject(i);
            if(c.optString("id").equals(reply.optString("id"))){
                try{c.put("qty",reply.optInt("qty"));}catch(JSONException e){filter.run();}
                // The compact Rust response only changes this quantity. Offscreen
                // rows read the new value when rebound by GridView.
                for(int j=0;j<list.getChildCount();j++){
                    Row row=(Row)list.getChildAt(j);
                    if(row.card==c)row.quantity();
                }
                break;
            }
        }
        snapshot=reply.optJSONObject("deck");
        issues=reply.optJSONArray("issues");
        total=reply.optInt("total");
        count.setText(total+" / "+reply.optInt("size",50));
        if(!full)return;
        title.setText(snapshot.optString("name"));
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
        alert(title).setMessage(body).setPositiveButton("Done",null).show();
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
        // Choose a source at least as large as the physical pixels on screen.
        // Bundled cards are 600 px across. A fixed half-sized bitmap blurs dense displays.
        ViewGroup.LayoutParams lp=view.getLayoutParams();
        int target=lp!=null&&lp.width>0?lp.width:
            grid?Math.max(dp(130),list.getColumnWidth()-dp(18)):dp(86);
        int sample=large||target>300?1:target>150?2:4;
        String tag=enabled("showArtwork",true)&&!key.isEmpty()?sample+key:null;
        Object previous=view.getTag();
        if(tag!=null&&tag.equals(previous))return;
        if(previous instanceof ArtRequest){
            ArtRequest pending=(ArtRequest)previous;
            if(pending.tag.equals(tag))return;
            images.remove(pending);
        }
        view.setTag(null);
        Bitmap hit=tag==null?null:cache.get(tag);
        view.setImageBitmap(hit);
        if(hit!=null){view.setTag(tag);return;}
        if(tag==null||isDestroyed())return;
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
                BitmapFactory.Options o=new BitmapFactory.Options();
                o.inScaled=false;o.inSampleSize=sample;
                Bitmap b=BitmapFactory.decodeStream(in,null,o);
                if(b!=null){b.prepareToDraw();cache.put(tag,b);}
                return b;
            }catch(IOException missing){return null;}
        }
        public void run(){
            Bitmap result=decode();
            runOnUiThread(()->{
                if(view.getTag()!=this||isDestroyed())return;
                view.setTag(result==null?null:tag);
                view.setImageBitmap(result);
            });
        }
    }
    final class Row extends LinearLayout {
        final boolean tile=grid;
        ImageView art=new ImageView(MainActivity.this){
            // Neither layout uses the bitmap's intrinsic size. Replacing a
            // placeholder needs a redraw but never a new layout of the grid.
            private boolean swapping;
            @Override public void setImageBitmap(Bitmap bitmap){
                swapping=true;
                try{super.setImageBitmap(bitmap);}finally{swapping=false;}
            }
            @Override public void requestLayout(){if(!swapping)super.requestLayout();}
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                if(tile){
                    int w=MeasureSpec.getSize(widthSpec);
                    setMeasuredDimension(w,Math.round(w*88f/63));
                }else super.onMeasure(widthSpec,heightSpec);
            }
        };
        TextView name=text("",16,INK,true), meta=text("",12,SUB,false), qty=text("",16,INK,true);
        JSONObject card;
        TextView minus=stepButton(false,v->change(-1)), plus=stepButton(true,v->change(1));
        Row(){
            super(MainActivity.this); setOrientation(grid?VERTICAL:HORIZONTAL); setGravity(Gravity.CENTER_VERTICAL);
            setBackground(pill(PANEL,17));setPadding(dp(9),dp(9),dp(9),dp(9));
            interactive(this,17);
            art.setBackground(pill(BG,7)); art.setClipToOutline(true);
            if(grid)addView(art,F,W);
            else addView(art,dp(86),dp(120));
            LinearLayout info=box(true);info.setPadding(grid?0:dp(12),grid?dp(6):0,0,0);
            name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
            if(grid){
                name.setLines(2);name.setTextSize(14*fontScale);name.setGravity(Gravity.CENTER);
                meta.setGravity(Gravity.CENTER);meta.setMaxLines(1);meta.setEllipsize(TextUtils.TruncateAt.END);
            }
            info.addView(name,F,W);meta.setPadding(0,dp(3),0,dp(6));info.addView(meta,F,W);
            LinearLayout step=box(false);
            qty.setGravity(Gravity.CENTER);qty.setMaxLines(1);
            qty.setAutoSizeTextTypeUniformWithConfiguration(11,17,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            step.addView(minus,dp(48),dp(48));
            step.addView(qty,new LinearLayout.LayoutParams(0,dp(48),1));
            step.addView(plus,dp(48),dp(48));
            info.addView(step,F,W);if(grid)addView(info,F,W);else addView(info,flex());
            setOnClickListener(v->DeckTools.detail(MainActivity.this,card));
            setOnLongClickListener(v->{openDecks.drag(v,card);return true;});
        }
        @Override public void setPressed(boolean down){
            boolean changed=isPressed()!=down;
            super.setPressed(down);
            if(changed)press(this,down);
        }
        void feedback(int delta){
            GradientDrawable rim=pill(Color.TRANSPARENT,17);
            rim.setStroke(dp(2),delta>0?MINT:0xffef7777);
            flash(this,rim,230);
            roll(qty,delta);
        }
        void change(int delta){if(ready)send("step",card.optString("id"),delta);}
        void bind(JSONObject item){
            if(card!=null&&!card.optString("id").equals(item.optString("id"))){
                getOverlay().clear();
                qty.animate().cancel();qty.setAlpha(1);qty.setTranslationY(0);
            }
            card=item;String title=item.optString("name");
            if(!TextUtils.equals(name.getText(),title))name.setText(title);
            String details=item.optString("id")+(item.optInt("side")>0?" · Side "+item.optInt("side"):tile?"":"   "+item.optString("kind"))+
                (item.optInt("cost")<0?"":"   Cost "+item.optInt("cost"));
            if(!TextUtils.equals(meta.getText(),details))meta.setText(details);
            quantity();
            plus.setEnabled(editable);plus.setAlpha(editable?1f:.45f);
            minus.setContentDescription("Remove "+title);plus.setContentDescription("Add "+title);
            art.setVisibility(enabled("showArtwork",true)&&!item.optString("art").isEmpty()?VISIBLE:GONE);
            load(art,item.optString("art"),false);
        }
        void quantity(){
            int q=card.optInt("qty");
            String value=Integer.toString(q);
            if(!TextUtils.equals(qty.getText(),value))qty.setText(value);
            minus.setEnabled(editable&&q>0);minus.setAlpha(editable&&q>0?1f:.45f);
        }
    }
    final BaseAdapter adapter=new BaseAdapter(){
        public int getViewTypeCount(){return 2;}
        public int getItemViewType(int i){return grid?0:1;}
        public int getCount(){return cards.length();}
        public JSONObject getItem(int i){return cards.optJSONObject(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View old,ViewGroup parent){
            Row r=old==null?new Row():(Row)old;r.bind(getItem(i));return r;
        }
    };
    protected void onResume(){super.onResume();SyncTools.resume(this);updates.resume(this);}
    protected void onPause(){updates.pause(this);super.onPause();}
    protected void onStop(){SyncTools.background(this);super.onStop();}
    protected void onDestroy(){updates.detach(this);search.removeCallbacks(filter);SyncTools.close(this);images.shutdownNow();super.onDestroy();}
}
