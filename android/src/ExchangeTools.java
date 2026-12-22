package app.lockon.rustlab;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.print.PrintManager;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.*;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

/** User-directed deck exchange. The shared Rust reader validates a list before we offer to add a copy. */
final class ExchangeTools {
    private static final int OPEN = 70, SAVE = 71;
    private static final String[] SORTS = {"Level", "Cost", "Number", "Name", "Quantity"};
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();

    private static SharedPreferences prefs(MainActivity a) {
        return a.getSharedPreferences("exchange", Context.MODE_PRIVATE);
    }

    static void importDeck(MainActivity a) {
        importDeck(a,"");
    }
    static void importDeck(MainActivity a,String name) {
        paste(a,name.isEmpty()?"":"# "+name+"\n");
    }
    private static void openFile(MainActivity a) {
        pick(a,new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),OPEN);
    }
    static View page(MainActivity a,String section) {
        LinearLayout body=EditorPages.column(a);
        body.setPadding(a.dp(16),a.dp(8),a.dp(16),a.dp(24));
        if("TEXT".equals(section))editor(a,body);
        else new Export(a,body);
        return body;
    }
    private static void editor(MainActivity a,LinearLayout body) {
        EditText field=new EditText(a);
        field.setEnabled(false);
        field.setContentDescription("Deck list");
        field.setTypeface(Typeface.MONOSPACE);
        field.setTextColor(a.INK);
        field.setTextSize(14*a.fontScale);
        field.setGravity(Gravity.TOP|Gravity.START);
        field.setBackground(a.pill(a.PANEL,12));
        field.setPadding(a.dp(12),a.dp(12),a.dp(12),a.dp(12));
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|
            android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        body.addView(field,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions=a.box(false);
        TextView undo=a.button("Undo edits",null),apply=a.primary("Apply to deck",null);
        EditorPages.split(actions,undo,0);EditorPages.split(actions,apply,8);
        EditorPages.add(body,actions,12);
        enable(undo,false);enable(apply,false);
        a.query("exchange","text",0,reply->{
            if(!body.isAttachedToWindow())return;
            String original=reply.optString("text");
            field.setText(original);
            field.setEnabled(a.editable);
            if(!a.editable){
                actions.removeAllViews();
                EditorPages.add(actions,a.text("This deck is read-only.",14,a.SUB,false),0);
                return;
            }
            field.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){}
                public void afterTextChanged(android.text.Editable s){
                    boolean dirty=!TextUtils.equals(s,original);
                    enable(undo,dirty);enable(apply,dirty);
                }
            });
            undo.setOnClickListener(v->field.setText(original));
            apply.setOnClickListener(v->{
                if(!a.ready)return;
                String edited=field.getText().toString();
                String change="{\"source\":"+JSONObject.quote(reply.optString("source"))
                    +",\"text\":"+JSONObject.quote(edited)+"}";
                a.query("exchange",change,6,result->{
                    if(!body.isAttachedToWindow()||!TextUtils.equals(edited,field.getText()))return;
                    a.alert("Replace name, tags and card list?")
                        .setMessage(result.optString("preview"))
                        .setNegativeButton("Keep editing",null)
                        .setPositiveButton("Save changes",(d,i)->a.apply("replaceList",change,0,
                            ()->a.notice("Deck updated from the list"))).show();
                });
            });
        });
    }
    private static void enable(TextView button,boolean on) {
        button.setEnabled(on);button.setAlpha(on?1f:.48f);
    }
    private static final class Export {
        final MainActivity a;
        final LinearLayout body,tools,actions;
        final FrameLayout pane;
        int order,tab;
        volatile int generation;
        boolean plain;
        Export(MainActivity a,LinearLayout body){
            this.a=a;this.body=body;
            order=prefs(a).getInt("order",0);
            tools=a.box(false);actions=a.box(false);pane=new FrameLayout(a);
            EditorPages.add(body,EditorPages.tabs(a,new String[]{"List","Image","QR code"},null,0,i->{
                if(tab!=i){tab=i;show();}
            }),0);
            pane.setBackground(a.pill(a.PANEL,12));pane.setClipToOutline(true);
            EditorPages.add(body,tools,8);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,0,1);
            lp.topMargin=a.dp(8);
            body.addView(pane,lp);
            EditorPages.add(body,actions,12);
            body.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                public void onViewAttachedToWindow(View v){show();}
                public void onViewDetachedFromWindow(View v){generation++;}
            });
        }
        void show(){
            int current=++generation;
            pane.removeAllViews();tools.removeAllViews();actions.removeAllViews();
            String by=SORTS[order].toLowerCase(java.util.Locale.ROOT);
            TextView sort=a.button("Sort by "+by,v->a.alert("Sort within card type")
                .setSingleChoiceItems(SORTS,order,(dialog,choice)->{
                    prefs(a).edit().putInt("order",choice).apply();
                    dialog.dismiss();
                    order=choice;show();
                }).setNegativeButton("Cancel",null).show());
            sort.setCompoundDrawablesRelative(null,null,a.inlineIcon("chevd",a.SUB),null);
            sort.setCompoundDrawablePadding(a.dp(4));
            sort.setTextSize(13*a.fontScale);sort.setBackground(null);
            // Measure the icons first so long sort labels wrap instead of
            // pushing the registration button out of the pane.
            LinearLayout criterion=a.box(false);
            criterion.addView(tab!=2?sort:a.text("Main and resources",13,a.SUB,true));
            tools.addView(criterion,a.flex());
            if(tab==0){
                EditorPages.addSpaced(tools,a.iconButton(plain?"list":"text",plain?"Card list":"Plain text",v->{plain=!plain;show();}));
            }
            EditorPages.addSpaced(tools,a.iconButton("print","Registration sheet",v->
                a.alert("Registration sheet").setItems(new String[]{"Print","Save as HTML"},(d,i)->sheet(a,order,i==0))
                    .setNegativeButton("Cancel",null).show()));
            boolean qr=tab==2;
            if(tab!=0&&a.total==0&&(!qr||!hasResources())){
                pane.addView(EditorPages.empty(a,"No cards to export",qr?"Add main or resource cards.":"Add cards to the main deck."),-1,-1);
                return;
            }
            TextView status=a.text(tab==0?"Loading list…":qr?"Preparing QR code…":"Preparing image…",14,a.SUB,false);
            status.setGravity(Gravity.CENTER);pane.addView(status,-1,-1);
            a.query("exchange",tab==0?"text":qr?"qr":"poster",order,reply->{
                if(generation!=current)return;
                if(tab==0){
                    list(reply.optString("text"));
                    if(current>1)a.arrive(pane.getChildAt(0));
                }
                else render(a,reply,qr,()->generation==current,(image,preview)->{
                    pane.removeAllViews();
                    ImageView art=preview(a,preview,qr);
                    if(qr)pane.addView(art,-1,-1);
                    else{
                        ScrollView scroll=new MobileScroll.Panel(a);
                        scroll.addView(art,-1,-2);pane.addView(scroll,-1,-1);
                    }
                    if(current>1)a.arrive(pane.getChildAt(0));
                    art.setOnClickListener(v->fullSize(a,preview,qr));
                    if(qr&&!reply.optString("text").isEmpty())copyButton(reply.optString("text"));
                    button("Share",false,v->exportPng(a,image,true));
                    button(qr?"Save QR":"Save PNG",true,v->exportPng(a,image,false));
                },message->status.setText(message));
            },message->{
                if(generation==current)status.setText(message);
            });
        }
        boolean hasResources(){
            JSONArray entries=a.snapshot.optJSONArray("entries");
            for(int i=0;i<entries.length();i++)if("RESOURCE".equals(entries.optJSONObject(i).optString("section")))return true;
            return false;
        }
        void list(String text){
            pane.removeAllViews();
            ScrollView scroll=new MobileScroll.Panel(a);
            TextView field=a.text("",14,a.INK,false);
            field.setPadding(a.dp(14),a.dp(12),a.dp(14),a.dp(12));
            field.setTextIsSelectable(true);
            if(plain){field.setTypeface(Typeface.MONOSPACE);field.setText(text);}
            else field.setText(formatted(text));
            scroll.addView(field,-1,-2);pane.addView(scroll,-1,-1);
            copyButton(text);
            button("Share",false,v->shareText(a,text));
            button("Save file",true,v->saveText(a,text,"txt","text/plain"));
        }
        CharSequence formatted(String text){
            android.text.SpannableStringBuilder lines=new android.text.SpannableStringBuilder();
            for(String line:text.split("\n")){
                boolean heading=line.startsWith("# ")||line.startsWith("// ");
                String entry=heading?line.substring(line.indexOf(' ')+1):line;
                if(heading&&lines.length()>0)lines.append('\n');
                int start=lines.length();
                lines.append(entry).append('\n');
                int end=start+(heading?entry.length():Math.max(0,entry.indexOf(' ')));
                lines.setSpan(new android.text.style.ForegroundColorSpan(heading?a.SUB:a.MINT),start,end,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                lines.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),start,end,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return lines;
        }
        void copyButton(String text){
            TextView copy=button("Copy",false,v->{
                copy(a,text);
                TextView b=(TextView)v;
                b.setText("Copied");
                b.postDelayed(()->b.setText("Copy"),1400);
            });
            copy.setContentDescription("Copy deck list");
        }
        TextView button(String label,boolean primary,View.OnClickListener action){
            TextView b=primary?a.primary(label,action):a.button(label,action);
            b.setTextSize(14*a.fontScale);b.setPadding(a.dp(5),0,a.dp(5),0);
            EditorPages.split(actions,b,8);
            return b;
        }
    }
    private static void sheet(MainActivity a,int order,boolean printing){
        a.query("exchange","sheet",order,reply->{
            String html=reply.optString("html");
            if(printing)print(a,html);
            else saveText(a,html,"html","text/html");
        });
    }
    private static void copy(MainActivity a,String text){
        ClipboardManager manager=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
        manager.setPrimaryClip(ClipData.newPlainText("Deck list",text));
    }
    private static void shareText(MainActivity a,String text){
        share(a,new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text));
    }

    private static void paste(MainActivity a, String input) {
        EditText field = new EditText(a);
        field.setText(input);
        field.setSelection(field.length());
        field.setHint("# Deck name\n4 GD01-001\n// Side deck\n2 GD01-002");
        field.setMinLines(5);
        field.setMaxLines(12);
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setPadding(a.dp(20), a.dp(12), a.dp(20), a.dp(12));
        AlertDialog dialog=a.alert("Import a deck").setView(field)
            .setNeutralButton("Open file",(d,i)->openFile(a))
            .setPositiveButton("Review",null)
            .setNegativeButton("Cancel",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String text=field.getText().toString();
            if(text.trim().isEmpty()){field.setError("Paste a list or open a file.");return;}
            v.setEnabled(false);
            a.query("exchange",text,5,reply->{
                v.setEnabled(true);
                if(!dialog.isShowing()||!TextUtils.equals(text,field.getText()))return;
                dialog.dismiss();confirmImport(a,text,reply);
            },error->{
                v.setEnabled(true);
                if(dialog.isShowing())field.setError(error);
            });
        });
    }

    private static void preview(MainActivity a, String input) {
        a.query("exchange",input,5,reply->confirmImport(a,input,reply));
    }
    private static void confirmImport(MainActivity a,String input,JSONObject reply){
        String backup=reply.optString("backup");
        a.alert("Add as new decks?")
            .setMessage(reply.optString("summary")+"\n\nExisting decks will stay unchanged.")
            .setNegativeButton("Cancel",null)
            .setNeutralButton("Edit list",(d,i)->paste(a,input))
            .setPositiveButton("Import",(d,i)->a.send("paste",backup,0)).show();
    }

    private static void share(MainActivity a, Intent data) {
        try { a.startActivity(Intent.createChooser(data, "Share deck")); }
        catch (ActivityNotFoundException e) { a.show("Sharing unavailable", "Save a file instead."); }
    }

    private static void pick(MainActivity a, Intent intent, int code) {
        try { a.startActivityForResult(intent, code); }
        catch (ActivityNotFoundException e) { a.show("File picker unavailable", "Enable a system document picker."); }
    }

    private static void saveText(MainActivity a, String text, String extension, String type) {
        worker.execute(() -> {
            File file = cacheFile(a, extension);
            try (OutputStream out = new FileOutputStream(file)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            } catch (IOException ex) { error(a, ex); return; }
            a.runOnUiThread(() -> { if (!a.isDestroyed()) save(a, file, type); });
        });
    }

    private static File cacheFile(MainActivity a, String extension) {
        return new File(a.getCacheDir(), "Lock-On-" + UUID.randomUUID() + "." + extension);
    }

    private static void save(MainActivity a, File file, String type) {
        // The picker can recreate the activity. Only allow our generated cache names.
        prefs(a).edit().putString("pending", file.getName()).apply();
        pick(a, new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(type)
            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, file.getName()), SAVE);
    }

    static void result(MainActivity a, int code, int status, Intent data) {
        String pending = prefs(a).getString("pending", "");
        if (code == SAVE) prefs(a).edit().remove("pending").apply();
        if (status != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) { a.show("Unsupported file", "Choose a document provider."); return; }
        worker.execute(() -> {
            try {
                if (code == OPEN) {
                    String input=MainActivity.read(a.getContentResolver().openInputStream(uri),1024*1024);
                    a.runOnUiThread(() -> { if (!a.isDestroyed()) preview(a, input); });
                } else if (code == SAVE) {
                    if (!pending.matches("Lock-On-[a-f0-9-]{36}\\.(txt|html|png)"))
                        throw new IOException("Export unavailable. Please try again.");
                    try (InputStream in = new FileInputStream(new File(a.getCacheDir(), pending));
                         OutputStream out = a.getContentResolver().openOutputStream(uri, "wt")) {
                        if (out == null) throw new IOException("Could not open the destination.");
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                    }
                    a.runOnUiThread(() -> Toast.makeText(a, "Deck saved", Toast.LENGTH_SHORT).show());
                }
            } catch (Exception e) { error(a, e); }
        });
    }

    private static void error(MainActivity a, Exception e) {
        a.runOnUiThread(() -> {
            if (!a.isDestroyed()) a.show("Could not transfer deck", e.getMessage());
        });
    }

    private static void print(MainActivity a, String html) {
        PrintManager manager = (PrintManager)a.getSystemService(Context.PRINT_SERVICE);
        if (manager == null) { a.show("Printing unavailable", "Save the registration sheet as HTML instead."); return; }
        try {
            WebView page = new WebView(a);
            page.getSettings().setAllowFileAccess(false);
            page.getSettings().setAllowContentAccess(false);
            page.getSettings().setBlockNetworkLoads(true);
            page.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView view, String url) {
                    if (a.isDestroyed()) { view.destroy(); return; }
                    view.setWebViewClient(null);
                    String name = "Lock On registration";
                    try { manager.print(name, view.createPrintDocumentAdapter(name), null); }
                    catch (RuntimeException e) { view.destroy(); error(a, e); }
                }
            });
            page.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null);
        } catch (RuntimeException e) { a.show("Printing unavailable", "Save the registration sheet as HTML instead."); }
    }

    private static void render(MainActivity a,JSONObject data,boolean qr,java.util.function.BooleanSupplier active,
            java.util.function.BiConsumer<Bitmap,Bitmap> show,java.util.function.Consumer<String> fail){
        worker.execute(()->{
            if(!active.getAsBoolean())return;
            try{
                Bitmap image=qr?qrBitmap(data.optString("grid"),1024):new Poster(a).draw(data);
                // Avoid texture limits on long previews. Always save the original.
                Bitmap scaled=image.getHeight()>4096?
                    Bitmap.createScaledBitmap(image,image.getWidth()*4096/image.getHeight(),4096,true):image;
                a.runOnUiThread(()->{if(active.getAsBoolean())show.accept(image,scaled);});
            }catch(Exception e){
                a.runOnUiThread(()->{if(active.getAsBoolean())fail.accept(e.getMessage());});
            }
        });
    }
    private static ImageView preview(MainActivity a,Bitmap image,boolean qr){
        ImageView view=new ImageView(a);
        view.setImageBitmap(image);view.setAdjustViewBounds(true);
        view.setContentDescription(qr?"Enlarge deck QR code":"Enlarge deck image");
        return view;
    }
    private static void fullSize(MainActivity a,Bitmap image,boolean qr){
        android.app.Dialog dialog=new android.app.Dialog(a,android.R.style.Theme_Material_NoActionBar);
        LinearLayout root=EditorPages.column(a);root.setBackgroundColor(a.BG);
        LinearLayout controls=a.box(false);controls.setPadding(a.dp(16),0,a.dp(8),0);
        controls.addView(a.heading(qr?"QR code":"Deck image",18),a.flex());
        Zoom zoom=new Zoom(a,image,qr);
        EditorPages.addSpaced(controls,a.iconButton("minus","Zoom out",v->zoom.center(.67f)));
        EditorPages.addSpaced(controls,a.iconButton("plus","Zoom in",v->zoom.center(1.5f)));
        EditorPages.addSpaced(controls,a.iconButton("x","Close full size",v->dialog.dismiss()));
        root.addView(controls,-1,-2);root.addView(zoom,new LinearLayout.LayoutParams(-1,0,1));
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        dialog.setContentView(root);
        dialog.show();
        dialog.getWindow().setLayout(-1,-1);
    }
    private static final class Zoom extends View {
        final Bitmap image;
        final boolean qr;
        final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        final ScaleGestureDetector pinch;
        final GestureDetector swipe;
        float base,scale=1,x,y;
        Zoom(MainActivity a,Bitmap image,boolean qr){
            super(a);this.image=image;this.qr=qr;
            setContentDescription(qr?"Deck QR code":"Deck image");
            pinch=new ScaleGestureDetector(a,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                @Override public boolean onScale(ScaleGestureDetector detector){
                    zoom(detector.getScaleFactor(),detector.getFocusX(),detector.getFocusY());return true;
                }
            });
            swipe=new GestureDetector(a,new GestureDetector.SimpleOnGestureListener(){
                @Override public boolean onDown(MotionEvent event){return true;}
                @Override public boolean onDoubleTap(MotionEvent event){
                    zoom(scale>1?1/scale:2,event.getX(),event.getY());return true;
                }
                @Override public boolean onScroll(MotionEvent start,MotionEvent end,float dx,float dy){
                    if(!pinch.isInProgress()){x-=dx;y-=dy;place();}
                    return true;
                }
            });
        }
        @Override public boolean onTouchEvent(MotionEvent event){
            pinch.onTouchEvent(event);swipe.onTouchEvent(event);return true;
        }
        void center(float factor){zoom(factor,getWidth()/2f,getHeight()/2f);}
        void zoom(float factor,float px,float py){
            float next=Math.max(1,Math.min(5,scale*factor));
            x=px-(px-x)*next/scale;y=py-(py-y)*next/scale;
            scale=next;place();
        }
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
            base=(float)w/image.getWidth();
            if(qr)base=Math.min(base,(float)h/image.getHeight());
            scale=1;x=y=0;place();
        }
        void place(){
            float dx=getWidth()-image.getWidth()*base*scale,dy=getHeight()-image.getHeight()*base*scale;
            x=dx>=0?dx/2:Math.max(dx,Math.min(0,x));
            y=dy>=0?dy/2:Math.max(dy,Math.min(0,y));
            invalidate();
        }
        @Override protected void onDraw(Canvas c){
            c.save();c.translate(x,y);c.scale(scale*base,scale*base);
            c.drawBitmap(image,0,0,paint);c.restore();
        }
    }

    // A dismissed preview never needs a file. Encode the original bitmap once
    // on demand and keep its unique URI valid for the picker or receiving app.
    private static void exportPng(MainActivity a, Bitmap image, boolean sharing) {
        worker.execute(() -> {
            File file = cacheFile(a, "png");
            try (OutputStream out = new FileOutputStream(file)) {
                if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("Could not encode PNG.");
            } catch (IOException e) { error(a, e); return; }
            a.runOnUiThread(() -> {
                if (a.isDestroyed() || a.isFinishing()) return;
                if (!sharing) { save(a, file, "image/png"); return; }
                Uri uri = new Uri.Builder().scheme("content").authority(ExchangeProvider.AUTHORITY)
                        .appendPath(file.getName()).build();
                Intent intent = new Intent(Intent.ACTION_SEND).setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                intent.setClipData(ClipData.newRawUri("Deck", uri));
                share(a, intent);
            });
        });
    }

    private static Bitmap qrBitmap(String grid, int pixels) {
        int width = (int)Math.sqrt(grid.length());
        int scale = pixels / (width + 8);
        int size = scale * (width + 8);
        Bitmap image = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(Color.WHITE);
        drawModules(canvas, grid, width, scale, 4 * scale, 4 * scale);
        return image;
    }

    private static void drawModules(Canvas canvas, String grid, int width, int scale, int left, int top) {
        Paint ink = new Paint();
        ink.setColor(Color.BLACK);
        for (int i = 0; i < grid.length(); i++) {
            if (grid.charAt(i) == '0') continue;
            int x = left + i % width * scale, y = top + i / width * scale;
            canvas.drawRect(x, y, x + scale, y + scale, ink);
        }
    }

    /** Draw in desktop poster coordinates except for the integer-pixel QR modules. */
    private static final class Poster {
        private static final int WIDTH = 1200, HEADER = 428, ROW = 646, FOOTER = 464;
        private static final float SCALE = WIDTH / 2160f;
        private static final int BG = 0xff0d131e, PANEL = 0xff1e2c40, ACCENT = 0xff96cdff,
                MUTED = 0xffb6c8df, INK = 0xfff7faff;
        private final MainActivity owner;
        private final Typeface heading;
        private final Canvas canvas = new Canvas();
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);

        Poster(MainActivity owner) {
            this.owner = owner;
            heading = Typeface.createFromAsset(owner.getAssets(), "quicksand-bold.ttf");
        }

        Bitmap draw(JSONObject data) throws Exception {
            JSONArray cards = data.getJSONArray("cards");
            int bottom = HEADER + (cards.length() + 4) / 5 * ROW;
            Bitmap image = Bitmap.createBitmap(WIDTH, Math.round((bottom + FOOTER) * SCALE), Bitmap.Config.ARGB_8888);
            canvas.setBitmap(image);
            canvas.drawColor(BG);
            canvas.save();
            canvas.scale(SCALE, SCALE);
            header(data);
            for (int i = 0; i < cards.length(); i++) {
                int cols = Math.min(5, cards.length() - i / 5 * 5);
                float x = 72 + ((5 - cols) / 2f + i % 5) * 409;
                card(cards.getJSONObject(i), x, HEADER + i / 5 * ROW);
            }
            curve(data, bottom);
            canvas.restore();
            String grid = data.optString("grid");
            if (!grid.isEmpty()) {
                int width = (int)Math.sqrt(grid.length()), size = Math.round(392 * SCALE);
                int scale = size / (width + 8), pad = (size - width * scale) / 2;
                int x = Math.round(1696 * SCALE), y = Math.round((bottom + 38) * SCALE);
                brush.setColor(Color.WHITE);
                canvas.drawRoundRect(x, y, x + size, y + size, 10, 10, brush);
                drawModules(canvas, grid, width, scale, x + pad, y + pad);
            }
            return image;
        }

        private Bitmap art(String key, int sample) {
            if (key.isEmpty()) return null;
            try (InputStream stream = owner.artStream(key)) {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sample;
                return BitmapFactory.decodeStream(stream, null, opts);
            } catch (IOException missing) { return null; }
        }

        // Size by cap height so Quicksand and system labels can share the same grid.
        private float line(String value, float x, float y, float width, float cap, int color, boolean centered) {
            text.setTypeface(Typeface.DEFAULT_BOLD);
            text.setTextSize(cap / .71f);
            text.setColor(color);
            float natural = text.measureText(value);
            // Leave room for glyph advances to round at the new size, especially on alt IDs.
            if (natural > width) text.setTextSize(text.getTextSize() * Math.max(.4f, (width - 4) / natural));
            String label = TextUtils.ellipsize(value, text, width, TextUtils.TruncateAt.END).toString();
            float measured = text.measureText(label);
            canvas.drawText(label, centered ? x - measured / 2 : x, y + text.getTextSize() * .355f, text);
            return measured;
        }

        private int color(String name) {
            switch (name) {
                case "BLUE": return 0xff3b7be8;
                case "GREEN": return 0xff2e9e5b;
                case "RED": return 0xffd9443b;
                case "PURPLE": return 0xffa36dee;
                case "WHITE": return 0xffd9dde6;
                default: return 0xff7a8296;
            }
        }

        private String countLabel(int total) {
            return total + (total == 1 ? " card" : " cards");
        }

        // Follow the library's focal strip (src/art.rs). The pilot or unit can
        // be high on one printing and close to the middle on another.
        private static float coverCenter(Bitmap image) {
            int w = image.getWidth(), h = image.getHeight();
            if (w < 200 || h < 200) return .30f;
            int[] rows = new int[2 * w], detail = new int[102];
            for (int y = 19; y < detail.length; y++) {
                image.getPixels(rows, 0, w, 0, y * h / 200, w, 2);
                for (int region = 36; region < 164; region += 32) {
                    int sum = 0;
                    for (int col = region; col < region + 32; col++) {
                        int x = col * w / 200;
                        for (int shift = 0; shift <= 16; shift += 8) {
                            int value = (rows[x] >> shift) & 255;
                            sum += Math.abs(value - ((rows[x + 1] >> shift) & 255))
                                    + Math.abs(value - ((rows[x + w] >> shift) & 255));
                        }
                    }
                    detail[y] = Math.max(detail[y], sum);
                }
            }
            int best = 0, center = 30;
            for (int percent = 18; percent <= 42; percent++) {
                int score = 0;
                for (int dy = -17; dy <= 17; dy++) score += detail[2 * percent + dy] * (18 - Math.abs(dy));
                score *= 118 - percent;
                if (score > best) { best = score; center = percent; }
            }
            return center / 100f;
        }

        private void header(JSONObject data) throws Exception {
            brush.setColor(0xff172538);
            canvas.drawRect(0, 0, 2160, HEADER, brush);
            Bitmap cover = art(data.optString("cover"), 1);
            if (cover != null) {
                int w = cover.getWidth(), h = cover.getHeight();
                int height = Math.min(h, Math.max(1, Math.round(.76f * w * HEADER / 1480)));
                int top = Math.max(0, Math.min(h - height, Math.round(coverCenter(cover) * h - height / 2f)));
                Rect src = new Rect((int)(w * .17f), top, Math.round(w * .93f), top + height);
                canvas.drawBitmap(cover, src, new Rect(680, 0, 2160, HEADER), brush);
                cover.recycle();
                brush.setShader(new LinearGradient(680, 0, 1820, 0,
                        new int[]{0xff172538, 0x8c172538, 0x00172538}, new float[]{0, 800f/1140, 1}, Shader.TileMode.CLAMP));
                canvas.drawRect(0, 0, 2160, HEADER, brush);
            }
            brush.setShader(new LinearGradient(0, 90, 0, HEADER, 0x000d131e, BG, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, 2160, HEADER, brush);
            brush.setShader(null);
            brush.setColor(ACCENT);
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeWidth(7);
            canvas.drawCircle(102, 92, 19, brush);
            canvas.drawLines(new float[]{72,92,81,92, 123,92,132,92, 102,62,102,71, 102,113,102,122}, brush);
            brush.setStyle(Paint.Style.FILL);
            canvas.drawCircle(102, 92, 7, brush);
            float split = 154 + line("LOCK ON", 154, 92, 260, 34, ACCENT, false) + 32;
            brush.setColor(0xff54657b);
            canvas.drawRect(split, 72, split + 3, 112, brush);
            line("DECK LIST", split + 35, 92, 300, 34, MUTED, false);

            String name = data.getString("name").replace('\n', ' ').replace('\r', ' ');
            text.setTypeface(heading);
            text.setColor(INK);
            text.setTextSize(156);
            float natural = text.measureText(name);
            if (natural > 1400) text.setTextSize(Math.max(78, 156 * 1394 / natural));
            name = TextUtils.ellipsize(name, text, 1400, TextUtils.TruncateAt.END).toString();
            Rect bounds = new Rect();
            text.getTextBounds(name, 0, name.length(), bounds);
            canvas.drawText(name, 72, 209 - bounds.exactCenterY(), text);

            JSONArray colors = data.getJSONArray("colors");
            float x = 72;
            for (int i = 0; i < colors.length(); i++, x += 58) {
                brush.setColor(color(colors.getString(i)));
                canvas.drawCircle(x + 22, 334, 22, brush);
            }
            if (colors.length() > 0) x += 16;
            x += line(countLabel(data.getInt("total")), x, 334, 300, 38, INK, false);
            JSONArray types = data.getJSONArray("types");
            if (types.length() > 0) {
                brush.setColor(0xff54657b);
                canvas.drawRect(x + 32, 309, x + 35, 359, brush);
                x += 67;
                StringBuilder list = new StringBuilder();
                for (int i = 0; i < types.length(); i++) {
                    if (i != 0) list.append("   ");
                    list.append(types.getString(i));
                }
                line(list.toString(), x, 334, 1650 - x, 38, 0xffd5e5f7, false);
            }
        }

        private void card(JSONObject card, float x, float y) throws Exception {
            Bitmap face = art(card.optString("art"), 2);
            RectF frame = new RectF(x, y, x + 380, y + 531);
            brush.setColor(PANEL);
            if (face != null) {
                BitmapShader shader = new BitmapShader(face, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                Matrix fit = new Matrix();
                fit.setRectToRect(new RectF(0, 0, face.getWidth(), face.getHeight()), frame, Matrix.ScaleToFit.FILL);
                shader.setLocalMatrix(fit);
                brush.setShader(shader);
                canvas.drawRoundRect(frame, 18, 18, brush);
                brush.setShader(null);
                face.recycle();
            } else {
                canvas.drawRoundRect(frame, 18, 18, brush);
                String name = card.optString("name");
                text.setTypeface(heading);
                text.setTextSize(46);
                text.setColor(INK);
                StaticLayout lines = StaticLayout.Builder.obtain(name, 0, name.length(), text, 332)
                        .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false)
                        .setMaxLines(6).setEllipsize(TextUtils.TruncateAt.END).build();
                canvas.save();
                canvas.translate(x + 24, frame.centerY() - lines.getHeight() / 2f);
                lines.draw(canvas);
                canvas.restore();
            }
            canvas.drawRoundRect(x, y + 543, x + 380, y + 615, 14, 14, brush);
            brush.setColor(ACCENT);
            canvas.drawRoundRect(x, y + 543, x + 98, y + 615, 14, 14, brush);
            line(card.getInt("qty") + "×", x + 49, y + 579, 84, 42, BG, true);
            line(card.getString("printing"), x + 239, y + 579, 258, 33, INK, true);
        }

        private void curve(JSONObject data, int y) throws Exception {
            brush.setColor(0xff344358);
            canvas.drawRect(72, y + 4, 2088, y + 7, brush);
            JSONArray levels = data.getJSONArray("levels");
            if (levels.length() == 0) {
                line("Main deck", 72, y + 101, 1200, 46, INK, false);
                line("Level data unavailable", 72, y + 208, 1200, 38, MUTED, false);
                return;
            }
            line("Level curve", 72, y + 101, 1200, 46, INK, false);
            int max = 1;
            for (int i = 0; i < levels.length(); i++) max = Math.max(max, levels.getJSONArray(i).getInt(1));
            brush.setColor(0xff54657b);
            canvas.drawRect(72, y + 340, 1600, y + 343, brush);
            float step = 1528f / levels.length(), half = Math.min(57, step * .3f);
            for (int i = 0; i < levels.length(); i++) {
                JSONArray bin = levels.getJSONArray(i);
                int count = bin.getInt(1);
                float x = 72 + (i + .5f) * step, base = y + 340, top = base - Math.max(2, 128f * count / max);
                if (count > 0) {
                    brush.setColor(ACCENT);
                    float r = Math.min(10, (base - top) / 2);
                    canvas.drawRoundRect(x - half, top, x + half, base, r, r, brush);
                    canvas.drawRect(x - half, base - r, x + half, base, brush);
                    line(String.valueOf(count), x, top - 36, step - 8, 34, INK, true);
                }
                line("Lv. " + bin.getInt(0), x, y + 390, step - 8, 30, MUTED, true);
            }
        }
    }
}
