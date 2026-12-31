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
    private static final Object FOOTER=new Object();
    private static final int BOTTOM_PADDING=24;
    static int noticeInset(MainActivity a,View host){
        View actions=host.findViewWithTag(FOOTER);
        return actions==null?0:a.dp(BOTTOM_PADDING)+Math.max(a.dp(48),actions.getHeight());
    }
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
        int bottom=a.shortLandscape()?8:BOTTOM_PADDING;
        body.setPadding(a.dp(16),a.dp(8),a.dp(16),a.dp(bottom));
        if("TEXT".equals(section))editor(a,body);
        else new Export(a,body);
        return body;
    }
    private static void editor(MainActivity a,LinearLayout body) {
        String deck=a.editorState.key;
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
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        LinearLayout actions=a.box(false);
        actions.setTag(FOOTER);
        TextView undo=a.button("Undo edits",null),apply=a.primary("Apply to deck",null);
        if(a.shortLandscape()){
            body.setOrientation(LinearLayout.HORIZONTAL);
            body.addView(field,new LinearLayout.LayoutParams(0,-1,1));
            actions.setOrientation(LinearLayout.VERTICAL);
            EditorPages.add(actions,undo,0);EditorPages.add(actions,apply,6);
            ScrollView rail=new MobileScroll.Panel(a);
            rail.addView(actions);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(152),-1);
            lp.setMarginStart(a.dp(8));body.addView(rail,lp);
            // A landscape keyboard can leave only 64 dp above it. Spend that
            // height on two lines of text and put both actions in a single row.
            body.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                boolean tight=b-t<a.dp(118);
                if(undo.getParent()!=actions||tight==(actions.getOrientation()==LinearLayout.HORIZONTAL))return;
                int inset=a.dp(tight?0:8),inner=a.dp(tight?3:12);
                body.setPadding(a.dp(16),inset,a.dp(16),inset);
                field.setPadding(a.dp(12),inner,a.dp(12),inner);
                actions.setOrientation(tight?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
                undo.setLayoutParams(tight?a.flex():new LinearLayout.LayoutParams(-1,-2));
                LinearLayout.LayoutParams second=tight?a.flex():new LinearLayout.LayoutParams(-1,-2);
                if(tight)second.setMarginStart(a.dp(6));else second.topMargin=a.dp(6);
                apply.setLayoutParams(second);
                lp.width=a.dp(tight?310:152);
                rail.setLayoutParams(lp);
            });
        }else{
            body.addView(field,new LinearLayout.LayoutParams(-1,0,1));
            EditorPages.split(actions,undo,0);EditorPages.split(actions,apply,8);
            EditorPages.add(body,actions,12);
        }
        enable(undo,false);enable(apply,false);
        a.query("exchange","text",0,reply->{
            if(!body.isAttachedToWindow()||!deck.equals(a.editorState.key))return;
            String original=reply.optString("text"),source=reply.optString("source");
            field.setText(original);
            field.setEnabled(a.editable);
            if(!a.editable){
                actions.removeAllViews();
                EditorPages.add(actions,a.text("This deck is read-only.",14,a.SUB,false),0);
                return;
            }
            DeckDrafts.Entry draft=a.drafts.open(deck,source,original);
            if(draft.text!=null){
                field.setText(draft.text);
                field.setSelection(draft.start,draft.end);
                field.post(()->{
                    if(field.getLayout()==null)return;
                    int limit=field.getLayout().getHeight()+field.getCompoundPaddingTop()+field.getCompoundPaddingBottom()-field.getHeight();
                    field.scrollTo(0,Math.max(0,Math.min(draft.scroll,limit)));
                });
                enable(undo,true);enable(apply,true);
            }
            field.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
                public void onViewAttachedToWindow(View v){}
                public void onViewDetachedFromWindow(View v){
                    draft.position(field.getSelectionStart(),field.getSelectionEnd(),field.getScrollY());
                }
            });
            field.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){}
                public void afterTextChanged(android.text.Editable s){
                    boolean dirty=!TextUtils.equals(s,original);
                    if(dirty)draft.edit(s.toString());else draft.clear();
                    enable(undo,dirty);enable(apply,dirty);
                }
            });
            undo.setOnClickListener(v->{
                if(!a.ready||!deck.equals(a.editorState.key))return;
                draft.clear();
                a.phone.showEditor("TEXT",false);
            });
            apply.setOnClickListener(v->review(a,field,draft));
        });
    }
    private static void review(MainActivity a,EditText field,DeckDrafts.Entry draft){
        if(!a.ready||draft.text==null||!draft.deck.equals(a.editorState.key))return;
        String edited=draft.text;
        java.util.function.BooleanSupplier active=()->field.isAttachedToWindow()
            &&draft.deck.equals(a.editorState.key)&&edited.equals(draft.text);
        // Review against the current deck. Rust checks this exact revision
        // again on Save, even if another update arrives during confirmation.
        a.query("exchange","text",0,current->{
            if(!active.getAsBoolean())return;
            String now=current.optString("source");
            String change=DeckTools.obj("source",now,"text",edited).toString();
            a.query("exchange",change,6,result->{
                if(!active.getAsBoolean())return;
                boolean changed=!draft.source.equals(now);
                String before=changed?"Saved deck\n"+current.optString("text")+"\n\nYour draft\n":"";
                a.alert(changed?"Deck changed. Replace the saved list?":"Replace name, tags and card list?")
                    .setMessage(before+result.optString("preview"))
                    .setNegativeButton("Keep editing",null)
                    .setPositiveButton("Save changes",(d,i)->{
                        if(!a.ready||!active.getAsBoolean())return;
                        a.apply("replaceList",change,0,()->{
                            draft.applied(edited);
                            if(a.phone.editor()&&a.phone.section().equals("TEXT")&&draft.deck.equals(a.editorState.key))
                                a.phone.showEditor("TEXT",false);
                            a.saved("Deck updated from the list");
                        });
                    }).show();
            },error->{
                if(active.getAsBoolean())a.show("Check the deck list",error);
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
            actions.setTag(FOOTER);
            LinearLayout bar=body;
            boolean compact=a.shortLandscape();
            if(compact){
                // Keep the whole preview tappable on landscape phones, including at large text.
                body.setOrientation(LinearLayout.HORIZONTAL);
                body.addView(pane,new LinearLayout.LayoutParams(0,-1,1));
                bar=EditorPages.column(a);
                ScrollView rail=new MobileScroll.Panel(a);
                rail.addView(bar);
                LinearLayout.LayoutParams split=new LinearLayout.LayoutParams(a.dp(276),-1);
                split.setMarginStart(a.dp(12));
                body.addView(rail,split);
            }
            EditorPages.add(bar,EditorPages.tabs(a,new String[]{"List","Image","QR code"},null,0,i->{
                if(tab!=i){tab=i;show();}
            }),0);
            pane.setBackground(a.pill(a.PANEL,12));pane.setClipToOutline(true);
            EditorPages.add(bar,tools,compact?4:8);
            if(!compact){
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,0,1);
                lp.topMargin=a.dp(8);
                body.addView(pane,lp);
            }
            EditorPages.add(bar,actions,compact?4:12);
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
                ScrollView empty=new MobileScroll.Panel(a);empty.setFillViewport(true);
                empty.addView(EditorPages.empty(a,"No cards to export",qr?"Add main or resource cards.":"Add cards to the main deck."));
                pane.addView(empty,-1,-1);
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
        field.setHint("Paste a deck list");
        field.setMinLines(5);
        field.setMaxLines(12);
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setPadding(a.dp(20), a.dp(12), a.dp(20), a.dp(12));
        AlertDialog dialog=a.alert("Import a deck").setView(field)
            .setNeutralButton("Open file",(d,i)->openFile(a))
            .setPositiveButton("Review",null)
            .setNegativeButton("Cancel",null).show();
        a.query("exchange","example",0,reply->{
            String sample=reply.optString("text");
            if(dialog.isShowing()&&!sample.isEmpty())field.setHint("# Deck name\n"+sample);
        });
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
                    a.runOnUiThread(() -> a.saved("Deck saved"));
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
        private static final int WIDTH = 1200, HEADER = 428, BANNER = 376, ROW = 646, FOOTER = 464;
        private static final float SCALE = WIDTH / 2160f;
        private static final int BG = 0xff0c1019, PANEL = 0xff1d2738,
                MUTED = 0xffb0bdd2, INK = 0xfff6f9ff, RULE = 0xff3c4a61;
        private final MainActivity owner;
        private final Typeface heading;
        private final Canvas canvas = new Canvas();
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private final Path quantity = new Path();

        Poster(MainActivity owner) {
            this.owner = owner;
            heading = Typeface.createFromAsset(owner.getAssets(), "quicksand-bold.ttf");
            // Only the two outside corners of the quantity tab are round.
            quantity.moveTo(12, 0);
            quantity.lineTo(120, 0);
            quantity.lineTo(94, 72);
            quantity.arcTo(0, 48, 24, 72, 90, 90, false);
            quantity.arcTo(0, 0, 24, 24, 180, 90, false);
            quantity.close();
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
            footer(data, bottom);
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

        private void reticle(float x, float y, float radius, int color) {
            canvas.save();
            canvas.translate(x, y);
            canvas.scale(radius / 28f, radius / 28f);
            brush.setColor(color);
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeWidth(6);
            canvas.drawCircle(0, 0, 18, brush);
            canvas.drawLines(new float[]{-28,0,-18,0, 18,0,28,0, 0,-28,0,-18, 0,18,0,28}, brush);
            brush.setStyle(Paint.Style.FILL);
            canvas.drawCircle(0, 0, 6, brush);
            canvas.restore();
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

        private void stripe(float offset, float width, int color) {
            Path stripe = new Path();
            stripe.moveTo(1304 - offset, 0);
            stripe.lineTo(1304 - offset + width, 0);
            stripe.lineTo(1120 - offset + width, BANNER);
            stripe.lineTo(1120 - offset, BANNER);
            stripe.close();
            brush.setColor(color);
            canvas.drawPath(stripe, brush);
        }

        private void banner(JSONObject data, int primary) throws Exception {
            brush.setShader(new LinearGradient(0, 0, 1304, 0, 0xff182337, 0xff101725, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, 2160, BANNER, brush);
            brush.setShader(null);
            stripe(50, 10, 0xff000000 | data.getInt("secondary"));
            stripe(32, 22, primary);

            Path frame = new Path();
            frame.moveTo(1304, 0);
            frame.lineTo(2160, 0);
            frame.lineTo(2160, BANNER);
            frame.lineTo(1120, BANNER);
            frame.close();
            Bitmap cover = art(data.optString("cover"), 1);
            if (cover == null) {
                brush.setColor(primary);
                brush.setAlpha(24);
                canvas.drawPath(frame, brush);
                reticle(1686, BANNER / 2f, 138, RULE);
            } else {
                float w = cover.getWidth(), h = cover.getHeight();
                float height = Math.min(h, .76f * w * BANNER / 1040);
                float top = Math.max(0, Math.min(h - height, coverCenter(cover) * h - height / 2));
                RectF src = new RectF(w * .17f, top, w * .93f, top + height);
                // A shader lets Canvas antialias the diagonal at the final output scale.
                brush.setShader(bitmapShader(cover, src, new RectF(1120, 0, 2160, BANNER)));
                canvas.drawPath(frame, brush);
                brush.setShader(null);
                cover.recycle();
            }
            brush.setColor(RULE);
            canvas.drawRect(0, BANNER, 2160, BANNER + 3, brush);
        }

        private static BitmapShader bitmapShader(Bitmap bitmap, RectF source, RectF frame) {
            BitmapShader shader = new BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix fit = new Matrix();
            fit.setRectToRect(source, frame, Matrix.ScaleToFit.FILL);
            shader.setLocalMatrix(fit);
            return shader;
        }

        private void title(String name) {
            // Quicksand's capitals occupy 700 of its 1,000 design units.
            final int width = 1050;
            text.setTypeface(heading);
            text.setColor(INK);
            text.setTextSize(96 / .7f);
            float cap = 96 * Math.min(1, width / Math.max(1, text.measureText(name)));
            if (cap >= 64) {
                text.setTextSize(cap / .7f);
                canvas.drawText(name, 72, 185 + cap / 2, text);
                return;
            }
            text.setTextSize(49 / .7f);
            // A title just below the one-line size threshold can fit on a single
            // small line. Split it near the visual midpoint if it has a word break.
            if (cap >= 49) {
                int middle = text.breakText(name, true, text.measureText(name) / 2, null);
                int left = name.lastIndexOf(' ', middle), right = name.indexOf(' ', middle);
                int split = left < 0 || (right >= 0 && right - middle < middle - left) ? right : left;
                if (split > 0) name = name.substring(0, split) + '\n' + name.substring(split + 1);
            }
            // Keep both lines at the same size and shrink before adding an
            // ellipsis. Stop while the words are still legible in the preview.
            StaticLayout lines;
            int height = 49;
            while (true) {
                text.setTextSize(height / .7f);
                lines = StaticLayout.Builder.obtain(name, 0, name.length(), text, width)
                        .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                        .setLineSpacing(74 - (text.descent() - text.ascent()), 1)
                        .setIncludePad(false).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).build();
                if (height == 36 || lines.getEllipsisCount(lines.getLineCount() - 1) == 0) break;
                height = Math.max(36, Math.min(height - 1, (int)(cap * 2)));
            }
            canvas.save();
            float first = lines.getLineCount() == 1 ? 185 : 144;
            canvas.translate(72, first + height / 2f - lines.getLineBaseline(0));
            lines.draw(canvas);
            canvas.restore();
        }

        private void header(JSONObject data) throws Exception {
            int primary = 0xff000000 | data.getInt("rgb");
            banner(data, primary);
            reticle(101, 72, 28, primary);
            float split = 150 + line("LOCK ON", 150, 72, 260, 31, INK, false) + 30;
            brush.setColor(RULE);
            canvas.drawRect(split, 53, split + 3, 91, brush);
            line("DECK LIST", split + 33, 72, 300, 27, MUTED, false);
            title(data.getString("name").replace('\n', ' ').replace('\r', ' '));

            JSONArray colors = data.getJSONArray("colors");
            float x = 72;
            for (int i = 0; i < colors.length(); i++, x += 62) {
                JSONObject swatch = colors.getJSONObject(i);
                String name = swatch.getString("name");
                brush.setColor(0xff000000 | swatch.getInt("rgb"));
                canvas.drawCircle(x + 25, 308, 25, brush);
                line(name.isEmpty() ? "?" : name.substring(0, 1), x + 25, 308, 37, 25, Color.BLACK, true);
            }
            if (colors.length() > 0) x += 18;
            int total = data.getInt("total");
            x += line(total + (total == 1 ? " card" : " cards"), x, 308, 300, 36, INK, false);
            brush.setColor(RULE);
            canvas.drawRect(x + 29, 285, x + 32, 331, brush);
            line(data.getJSONArray("cards").length() + " unique", x + 60, 308, 300, 34, MUTED, false);
        }

        private void card(JSONObject card, float x, float y) throws Exception {
            int accent = 0xff000000 | card.getInt("rgb");
            Bitmap face = art(card.optString("art"), 2);
            RectF frame = new RectF(x, y, x + 380, y + 531);
            brush.setColor(PANEL);
            if (face != null) {
                brush.setShader(bitmapShader(face, new RectF(0, 0, face.getWidth(), face.getHeight()), frame));
                canvas.drawRoundRect(frame, 18, 18, brush);
                brush.setShader(null);
                face.recycle();
            } else {
                canvas.drawRoundRect(frame, 18, 18, brush);
                brush.setColor(RULE);
                brush.setStyle(Paint.Style.STROKE);
                brush.setStrokeWidth(3);
                frame.inset(1.5f, 1.5f);
                canvas.drawRoundRect(frame, 17, 17, brush);
                brush.setStyle(Paint.Style.FILL);
                brush.setColor(accent);
                canvas.drawRoundRect(x + 156, y + 57, x + 224, y + 64, 3, 3, brush);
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
            canvas.save();
            canvas.translate(x, y + 543);
            brush.setColor(PANEL);
            canvas.drawRoundRect(0, 0, 380, 72, 12, 12, brush);
            brush.setColor(accent);
            canvas.drawPath(quantity, brush);
            line(card.getInt("qty") + "×", 53, 36, 84, 41, BG, true);
            line(card.getString("printing"), 242, 36, 246, 33, INK, true);
            canvas.restore();
        }

        private void footer(JSONObject data, int y) throws Exception {
            brush.setColor(RULE);
            canvas.drawRect(72, y + 4, 2088, y + 7, brush);
            canvas.drawRect(770, y + 60, 773, y + 406, brush);
            line("Card types", 72, y + 82, 645, 42, INK, false);
            line("Level curve", 810, y + 82, 808, 42, INK, false);
            types(data.getJSONArray("types"), data.getInt("total"), y);
            curve(data.getJSONArray("levels"), 0xff000000 | data.getInt("rgb"), y);
        }

        private void types(JSONArray types, int total, int y) throws Exception {
            RectF ring = new RectF(90, y + 155, 320, y + 385);
            float angle = -90, spacing = Math.min(71, 280f / types.length());
            for (int i = 0; i < types.length(); i++) {
                JSONObject type = types.getJSONObject(i);
                int count = type.getInt("count");
                brush.setColor(count == 0 ? RULE : 0xff000000 | type.getInt("rgb"));
                if (count > 0) {
                    float sweep = 360f * count / total;
                    float gap = count == total ? 0 : Math.min(2, sweep / 2);
                    brush.setStyle(Paint.Style.STROKE);
                    brush.setStrokeWidth(34);
                    canvas.drawArc(ring, angle + gap / 2, sweep - gap, false, brush);
                    brush.setStyle(Paint.Style.FILL);
                    angle += sweep;
                }
                float cy = y + 270 + (i - (types.length() - 1) / 2f) * spacing;
                canvas.drawCircle(396, cy, 13, brush);
                int ink = count == 0 ? MUTED : INK;
                line(type.getString("label"), 429, cy, 227, 30, ink, false);
                line(String.valueOf(count), 700, cy, 83, 33, ink, true);
            }
            line(String.valueOf(total), 205, y + 248, 170, 50, INK, true);
            line(total == 1 ? "card" : "cards", 205, y + 314, 145, 25, MUTED, true);
        }

        private void curve(JSONArray levels, int accent, int y) throws Exception {
            if (levels.length() == 0) {
                line("No level data", 1214, y + 270, 808, 36, MUTED, true);
                return;
            }
            int max = 1;
            for (int i = 0; i < levels.length(); i++) max = Math.max(max, levels.getJSONArray(i).getInt(1));
            brush.setColor(RULE);
            canvas.drawRect(810, y + 341, 1618, y + 344, brush);
            float step = 808f / levels.length(), half = Math.min(41.5f, step * .29f);
            // Dense custom ranges still show every bar. Space labels far enough apart to read.
            int stride = (int)Math.ceil(40 / step);
            for (int i = 0; i < levels.length(); i++) {
                JSONArray bin = levels.getJSONArray(i);
                int count = bin.getInt(1);
                float x = 810 + (i + .5f) * step, base = y + 341, top = base - Math.max(2, 162f * count / max);
                if (count > 0) {
                    brush.setColor(accent);
                    float r = Math.min(half, Math.min(10, (base - top) / 2));
                    canvas.drawRoundRect(x - half, top, x + half, base, r, r, brush);
                    canvas.drawRect(x - half, base - r, x + half, base, brush);
                }
                if (i % stride != 0) continue;
                float width = step * stride - 8;
                if (count > 0) line(String.valueOf(count), x, top - 36, width, 34, INK, true);
                line(String.valueOf(bin.getInt(0)), x, y + 392, width, 31, MUTED, true);
            }
        }
    }
}
