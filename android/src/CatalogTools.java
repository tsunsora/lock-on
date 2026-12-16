package app.lockon.rustlab;

import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

final class CatalogTools {
    private final MainActivity a;
    private static final String FEED="https://raw.githubusercontent.com/yzRobo/gcg-api/main/data/";
    private static final String[] SORT={"Release order","Level","Cost","Name","AP · high first","HP · high first","Newest first"};
    private static final String[] SORT_ID={"NUMBER","LEVEL","COST","NAME","AP","HP","NEWEST"};
    private static final String[] ACCENT={"00897B","357FE3","8052C7","D4522A"};
    private static final String[] ACCENT_NAMES={"Teal","Blue","Violet","Coral","System","Custom color"};
    private volatile JSONObject current=new JSONObject();
    private volatile boolean caching;
    CatalogTools(MainActivity owner){a=owner;}
    private SharedPreferences local(){return a.getPreferences(0);}
    private static int index(String[] options,String s){return Math.max(0,Arrays.asList(options).indexOf(s));}
    static JSONObject put(JSONObject o,String key,Object value){
        try{return o.put(key,value);}catch(JSONException e){throw new IllegalArgumentException(e);}
    }
    JSONObject clean(JSONObject source){
        JSONObject result=new JSONObject();
        for(Iterator<String> it=source.keys();it.hasNext();){
            String k=it.next();
            if((k.startsWith("settings.")||k.equals("ruleset")||k.equals("showArtwork"))&&source.opt(k) instanceof String)
                put(result,k,source.opt(k));
        }
        return result;
    }
    JSONArray rules(JSONObject file)throws Exception{
        JSONArray list=file.optJSONArray("rulesets");
        if(list==null||list.length()==0)list=new JSONObject(MainActivity.read(a.getAssets().open("rulesets.json"))).getJSONArray("rulesets");
        return list;
    }
    String configured(JSONObject file,JSONObject prefs)throws Exception{
        JSONArray rules=rules(file);
        JSONObject rule=rules.getJSONObject(0);
        for(int i=0;i<rules.length();i++)if(rules.getJSONObject(i).getString("id").equals(prefs.optString("ruleset")))rule=rules.getJSONObject(i);
        // Do not put runtime-only rules into catalog exports or sync.
        JSONObject copy=new JSONObject();
        for(Iterator<String> it=file.keys();it.hasNext();){String k=it.next();copy.put(k,file.get(k));}
        return copy.put("rules",rule).toString();
    }
    void cachePalette(){
        float scale=new float[]{1,.9f,1.12f,1.25f}[index(new String[]{"DEFAULT","SMALL","LARGE","LARGER"},a.pref("settings.size","DEFAULT"))];
        local().edit().putString("theme",a.pref("settings.theme","DARK"))
            .putBoolean("reduced","REDUCED".equals(a.pref("settings.motion","SYSTEM")))
            .putBoolean("black",a.enabled("settings.pureBlack",false)).putFloat("scale",scale)
            .putString("accentHex",a.pref("settings.themeColor",""))
            .putBoolean("systemColors",a.enabled("settings.systemColors",false)).apply();
    }
    private void accent(String hex){
        JSONObject prefs=put(clean(a.syncSettings()),"settings.systemColors",String.valueOf(hex==null));
        if(hex!=null)put(prefs,"settings.themeColor",hex);
        a.configure(prefs,null,()->{cachePalette();a.recreate();});
    }
    private void chooseAccent(){
        choose("Accent",ACCENT_NAMES,j->{
            if(j<ACCENT.length){accent(ACCENT[j]);return;}
            if(j==ACCENT.length){accent(null);return;}
            EditText field=new EditText(a);field.setSingleLine();field.setHint("#357FE3");
            field.setText(a.pref("settings.themeColor","357FE3"));field.selectAll();
            AlertDialog dialog=a.alert("Custom accent").setView(field)
                .setNegativeButton("Cancel",null).setPositiveButton("Apply",null).show();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                String hex=field.getText().toString().trim().replaceFirst("^#","");
                if(!hex.matches("[a-fA-F0-9]{6}")){field.setError("Enter six hex digits");return;}
                dialog.dismiss();accent(hex.toUpperCase(Locale.ROOT));
            });
        });
    }
    boolean startsInEditor(){
        String start=a.pref("settings.start","CARDS");
        return start.equals("EDITOR")||start.equals("LAST")&&local().getBoolean("editor",false);
    }
    void start(){
        String start=a.pref("settings.start","CARDS");
        if(start.equals("DECKS"))DeckTools.browse(a);
        else if(start.equals("SYNC"))SyncTools.menu(a);
        else if(start.equals("SETTINGS"))settings();
        if(a.enabled("settings.catalogChecks",false)&&System.currentTimeMillis()-local().getLong("checked",0)>604800000L)download("",true);
    }
    JSONObject defaults(){
        return put(put(new JSONObject(),"sort",index(SORT_ID,a.pref("settings.cardSort","NUMBER"))),
            "deck_colors",a.enabled("settings.autoDeckColors",false));
    }
    String filterText(){return current.toString();}
    void change(String key,String value,boolean restart){
        JSONObject prefs=put(clean(a.syncSettings()),key,value);
        a.configure(prefs,null,()->{
            if(restart){cachePalette();a.recreate();}
            else if(key.equals("settings.autoDeckColors")){put(current,"deck_colors",Boolean.valueOf(value));apply(current);}
            else {
                if(key.equals("settings.motion"))cachePalette();
                a.notice("Setting saved");
            }
        });
    }
    void choose(String title,String[] choices,Consumer<Integer> use){
        a.alert(title).setItems(choices,(d,i)->use.accept(i)).setNegativeButton("Cancel",null).show();
    }
    String on(String key,boolean fallback){return a.enabled(key,fallback)?"On":"Off";}
    void toggle(String key,boolean fallback,boolean restart){change(key,""+!a.enabled(key,fallback),restart);}
    private static String display(String code){
        if(code.isEmpty())return "";
        if("LAST".equals(code))return "Last screen";
        return code.substring(0,1).toUpperCase(Locale.ROOT)+code.substring(1).toLowerCase(Locale.ROOT).replace('_',' ');
    }
    private String accentLabel(){
        if(a.enabled("settings.systemColors",false))return "System";
        String hex=a.pref("settings.themeColor","");
        if(hex.isEmpty())return "Default";
        for(int i=0;i<ACCENT.length;i++)if(ACCENT[i].equalsIgnoreCase(hex))return ACCENT_NAMES[i];
        return "#"+hex;
    }
    private void chooseRules(){
        try{
            JSONArray rules=rules(a.syncCatalog());String[] labels=new String[rules.length()];
            for(int j=0;j<labels.length;j++)labels[j]=rules.getJSONObject(j).optString("name")+" · "+rules.getJSONObject(j).optInt("mainDeckSize",50)+" cards";
            choose("Rules",labels,j->change("ruleset",rules.optJSONObject(j).optString("id"),false));
        }catch(Exception e){a.notice(e.getMessage());}
    }
    void settings(){
        SettingsPanel panel=new SettingsPanel(a,"Settings");
        panel.section("General");
        options(panel,"Open on","settings.start","CARDS",false,"DECKS","CARDS","EDITOR","SYNC","SETTINGS","LAST");
        panel.section("Appearance");
        options(panel,"Theme","settings.theme","DARK",true,"LIGHT","DARK","SYSTEM");
        panel.item("Accent color",accentLabel(),this::chooseAccent);
        panel.item("Pure black",on("settings.pureBlack",false),()->toggle("settings.pureBlack",false,true));
        options(panel,"Interface size","settings.size","DEFAULT",true,"SMALL","DEFAULT","LARGE","LARGER");
        options(panel,"Animations","settings.motion","SYSTEM",false,"SYSTEM","REDUCED","FULL");
        panel.item("Artwork",on("showArtwork",true),()->toggle("showArtwork",true,false));
        panel.section("Deck editor");
        panel.item("Rules",display(a.pref("ruleset","standard")),this::chooseRules);
        panel.item("Deck colors only",on("settings.autoDeckColors",false),()->toggle("settings.autoDeckColors",false,false));
        panel.section("Data & updates");
        panel.item("App updates",a.updates.summary(),()->a.updates.show(a));
        panel.item("Card database",a.syncCatalog().optJSONArray("cards").length()+" cards",this::database);
        panel.item("Check weekly",on("settings.catalogChecks",false),()->toggle("settings.catalogChecks",false,false));
        panel.item("Backups & migration","",a::backups);
        panel.item("About Lock On",a.updates.version,()->a.show("Lock On "+a.updates.version,"Rust for Android · Local storage\n\nData from gcg-api (gcgapi.com), ODbL 1.0. Card images and text © Bandai. Unaffiliated with Bandai."));
        panel.destructiveAction("Delete all data",this::confirmDeleteData);
        panel.show();
    }
    private void confirmDeleteData(){
        ScrollView scroll=new ScrollView(a);
        LinearLayout body=a.box(true);
        body.setPadding(a.dp(22),a.dp(4),a.dp(22),a.dp(8));
        scroll.addView(body,a.F,a.W);
        String warning="This permanently deletes all Lock On data on this device, including decks, history, settings, sync pairings and cached downloads."
            +"\n\nBackups saved outside the app and data on other devices stay safe. Lock On will close. Reopen it to start fresh.";
        body.addView(a.text(warning,15,a.INK,false),a.F,a.W);
        TextView prompt=a.text("Type DELETE to confirm",15,a.INK,true);
        prompt.setPadding(0,a.dp(18),0,0);
        body.addView(prompt,a.F,a.W);
        EditText field=new EditText(a);
        field.setId(View.generateViewId());
        prompt.setLabelFor(field.getId());
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setSaveEnabled(false);
        field.setMinHeight(a.dp(48));
        field.setTextColor(a.INK);
        body.addView(field,a.F,a.W);
        AlertDialog dialog=a.alert("Delete all data?",a.DANGER).setView(scroll)
            .setNegativeButton("Cancel",null).setPositiveButton("Delete all data",null).create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
        Button delete=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        delete.setFilterTouchesWhenObscured(true);
        delete.setEnabled(false);
        delete.setAlpha(.45f);
        field.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable text){
                boolean confirmed="DELETE".contentEquals(text);
                delete.setEnabled(confirmed);
                delete.setAlpha(confirmed?1f:.45f);
            }
        });
        delete.setOnClickListener(v->{
            if(!"DELETE".contentEquals(field.getText()))return;
            delete.setEnabled(false);
            // Android stops this process and clears only this installation's private data.
            ActivityManager manager=a.getSystemService(ActivityManager.class);
            try{
                if(manager!=null&&manager.clearApplicationUserData())return;
            }catch(SecurityException denied){
                // A device policy may prevent clearing app storage.
            }
            dialog.dismiss();
            a.show("Couldn’t delete data","Android declined the request. Check Lock On’s storage in Android Settings.");
        });
    }
    private void options(SettingsPanel panel,String label,String key,String fallback,boolean restart,String... items){
        String selected=a.pref(key,fallback);
        panel.item(label,display(selected),()->{
            SettingsPanel choices=new SettingsPanel(a,label);
            choices.section("");
            for(String code:items){
                choices.item(display(code),code.equals(selected)?"Selected":"",()->change(key,code,restart));
            }
            choices.show();
        });
    }
    JSONObject currentFilters(){return current;}
    void setFilters(JSONObject f){
        current=f;
        // Deck color matching and sort are defaults, independent of manual color picks.
        boolean active=!f.optString("traits").trim().isEmpty();
        for(String key:KEYS){
            JSONArray values=f.optJSONArray(key);
            if(values!=null&&values.length()>0){active=true;break;}
        }
        a.filterButton.setActive(active);
    }
    void apply(JSONObject f){
        setFilters(f);
        a.send("filters",filterText(),0);
    }
    static final String[] KEYS={"colors","types","sets","rarities","level","cost","ap","hp"};
    static final String[] FIELDS={"colors","type","setCode","rarity","level","cost","ap","hp"};
    static final String[] LABELS={"Colors","Types","Sets","Rarities","Level","Cost","AP","HP"};
    void filters(){
        JSONObject f;
        try{f=new JSONObject(filterText());}catch(Exception ignored){return;}
        LinearLayout box=a.box(true);box.setPadding(a.dp(18),0,a.dp(18),0);
        ScrollView scroll=new ScrollView(a);scroll.addView(box);
        Spinner order=new Spinner(a);
        order.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,SORT));
        order.setSelection(f.optInt("sort"));box.addView(order,a.F,a.dp(50));
        CheckBox deck=new CheckBox(a);deck.setText("Only colors that fit this deck");deck.setChecked(f.optBoolean("deck_colors"));box.addView(deck);
        EditText traits=new EditText(a);traits.setHint("Trait contains…");traits.setSingleLine();traits.setText(f.optString("traits"));box.addView(traits,a.F,a.W);
        for(int k=0;k<KEYS.length;k++){
            final int j=k;
            TextView row=a.button(summary(f,j),v->values(f,j,(TextView)v));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.F,a.W);lp.topMargin=a.dp(5);box.addView(row,lp);
        }
        a.alert("Filter & sort").setView(scroll)
            .setOnDismissListener(d->a.filterButton.setOpen(false))
            .setNegativeButton("Cancel",null).setNeutralButton("Reset",(d,i)->apply(defaults()))
            .setPositiveButton("Apply",(d,i)->{
                int sort=order.getSelectedItemPosition();
                put(f,"sort",sort);put(f,"deck_colors",deck.isChecked());put(f,"traits",traits.getText().toString().trim());
                if(SORT_ID[sort].equals(a.pref("settings.cardSort","NUMBER")))apply(f);
                else{
                    setFilters(f);
                    change("settings.cardSort",SORT_ID[sort],false);
                }
            }).show();
        a.filterButton.setOpen(true);
    }
    String summary(JSONObject f,int j){
        JSONArray selected=f.optJSONArray(KEYS[j]);int count=selected==null?0:selected.length();
        return LABELS[j]+"   ·   "+(count==0?"All":count==1?selected.optString(0):count+" selected");
    }
    void values(JSONObject f,int j,TextView row){
        JSONArray cards=a.syncCatalog().optJSONArray("cards");
        SortedSet<String> all=new TreeSet<>(j>=4?(x,y)->Integer.compare(Integer.parseInt(x),Integer.parseInt(y)):String.CASE_INSENSITIVE_ORDER);
        for(int k=0;k<cards.length();k++){
            JSONObject card=cards.optJSONObject(k);Object v=card.opt(FIELDS[j]);
            if(v instanceof JSONArray){JSONArray colors=(JSONArray)v;for(int n=0;n<colors.length();n++)all.add(colors.optString(n));}
            else if(!card.isNull(FIELDS[j])&&!v.toString().isEmpty())all.add(v.toString());
        }
        String[] vals=all.toArray(new String[0]);boolean[] check=new boolean[vals.length];
        JSONArray old=f.optJSONArray(KEYS[j]);
        for(int k=0;old!=null&&k<old.length();k++){int ix=Arrays.asList(vals).indexOf(old.optString(k));if(ix>=0)check[ix]=true;}
        a.alert(LABELS[j]).setMultiChoiceItems(vals,check,(d,i,b)->check[i]=b)
            .setNeutralButton("All",(d,i)->{f.remove(KEYS[j]);row.setText(summary(f,j));})
            .setNegativeButton("Cancel",null).setPositiveButton("Done",(d,i)->{
                JSONArray chosen=new JSONArray();
                for(int k=0;k<check.length;k++)if(check[k])chosen.put(j>=4?(Object)Integer.valueOf(vals[k]):vals[k]);
                put(f,KEYS[j],chosen);row.setText(summary(f,j));
            }).show();
    }
    void database(){
        JSONObject file=a.syncCatalog();
        choose(file.optString("name")+" · v"+file.optString("version"),new String[]{
            "Import catalog file","Update from HTTPS link","Download gcg-api database",
            "Restore bundled database","Export catalog",caching?"Stop artwork download":"Download offline artwork"},i->{
            switch(i){
                case 0:a.pick(a.CATALOG_IMPORT);break;
                case 1:
                    EditText input=new EditText(a);input.setHint("https://…");input.setText(local().getString("catalogUrl",""));input.setSingleLine();
                    a.alert("Catalog URL").setView(input).setNegativeButton("Cancel",null)
                        .setPositiveButton("Preview",(d,w)->{
                            String url=input.getText().toString().trim();
                            if(!url.startsWith("https://"))a.notice("Use an HTTPS URL");else download(url,false);
                        }).show();break;
                case 2:download("",false);break;
                case 3:openFile(null,false);break;
                case 4:a.pick(a.CATALOG_EXPORT);break;
                default:if(caching)caching=false;else cacheArt();
            }
        });
    }
    void openFile(Uri uri,boolean archive){
        a.calls.execute(()->{
            try{
                String raw=MainActivity.read(uri==null?a.getAssets().open("catalog.json"):a.getContentResolver().openInputStream(uri));
                JSONObject data=new JSONObject(raw);
                if(archive){
                    if(!"lock-on-archive".equals(data.optString("format")))throw new IOException("Choose a private Lock On archive");
                    preview(data.getJSONObject("catalog"),raw,data.getJSONObject("settings"),null);
                }else preview(data,null,a.syncSettings(),null);
            }catch(Exception e){error(e);}
        });
    }
    void preview(JSONObject file,String archive,JSONObject prefs,String url)throws Exception{
        JSONObject checked=a.call("catalogCheck",configured(file,prefs),0);
        JSONArray missing=checked.getJSONArray("missing");
        StringBuilder summary=new StringBuilder(file.optString("name")+" · v"+file.optString("version")+"\n"+checked.optInt("count")+" cards · "+rules(file).length()+" rulesets");
        if(missing.length()>0){
            summary.append("\n\n").append(missing.length()).append(" cards in your current library are missing. Their entries stay saved.");
            for(int i=0;i<Math.min(6,missing.length());i++)summary.append("\n").append(missing.optString(i));
        }
        if(archive!=null)summary.append("\n\nAdd decks, versions and folders as copies. You can also use the archived catalog and settings on this device.");
        else summary.append("\n\nUse this catalog for all decks? Your saved cards stay intact.");
        a.runOnUiThread(()->{
            if(a.isDestroyed())return;
            AlertDialog.Builder b=a.alert(archive==null?"Review catalog":"Restore archive").setMessage(summary.toString()).setNegativeButton("Cancel",null);
            if(archive!=null)b.setNeutralButton("Decks only",(d,w)->a.send("archive",archive,0));
            b.setPositiveButton(archive==null?"Install":"Include settings",(d,w)->{
                Runnable done=()->{
                    if(url!=null)local().edit().putString("catalogUrl",url).apply();
                    cachePalette();a.notice("Catalog installed");a.recreate();
                };
                if(archive!=null)a.execute("archive",archive,0,done,prefs,file);
                else a.configure(prefs,file,done);
            }).show();
        });
    }
    void error(Exception e){
        a.runOnUiThread(()->{if(!a.isDestroyed())a.show("Could not load catalog",String.valueOf(e.getMessage()));});
    }
    static HttpsURLConnection connect(String url)throws Exception{
        URL address=new URL(url);
        if(!address.getProtocol().equals("https")||address.getUserInfo()!=null)throw new IOException("Use an HTTPS URL without sign-in details");
        HttpsURLConnection c=(HttpsURLConnection)address.openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(30000);
        if(c.getResponseCode()!=200){int code=c.getResponseCode();c.disconnect();throw new IOException("Server returned "+code);}
        return c;
    }
    static String fetch(String url)throws Exception{
        HttpsURLConnection c=connect(url);
        try{return MainActivity.read(c.getInputStream());}finally{c.disconnect();}
    }
    void download(String url,boolean weekly){
        if(!weekly)a.notice("Checking catalog…");
        a.images.execute(()->{
            try{
                String raw;int version=0;
                if(url.isEmpty()){
                    version=Integer.parseInt(new JSONObject(fetch(FEED+"manifest.json")).getString("dataset_version").split("-")[0]);
                    local().edit().putLong("checked",System.currentTimeMillis()).apply();
                    if(weekly){
                        if(version>a.syncCatalog().optInt("version"))a.runOnUiThread(()->{
                            if(!a.isDestroyed())a.alert("New card data available")
                                .setMessage("Review the latest gcg-api catalog?").setPositiveButton("Review",(d,i)->download("",false))
                                .setNegativeButton("Later",null).show();
                        });
                        return;
                    }
                    raw=fetch(FEED+"cards.json");
                }else raw=fetch(url);
                final int v=version;
                a.calls.execute(()->{
                    try{
                        JSONObject file=url.isEmpty()?a.call("catalogConvert",raw,v):new JSONObject(raw);
                        preview(file,null,a.syncSettings(),url);
                    }catch(Exception e){error(e);}
                });
            }catch(Exception e){if(!weekly)error(e);}
        });
    }
    void cacheArt(){
        JSONArray list=a.syncCatalog().optJSONArray("printings");
        if(list==null){a.notice("No artwork in this database");return;}
        caching=true;a.notice("Caching official card images…");
        a.images.execute(()->{
            int added=0,failed=0;
            for(int i=0;caching&&!a.isDestroyed()&&i<list.length();i++){
                String url=list.optJSONObject(i).optString("artworkUrl","");
                if(!url.startsWith("https://www.gundam-gcg.com/"))continue;
                try{
                    StringBuilder hash=new StringBuilder();
                    for(byte b:MessageDigest.getInstance("SHA-256").digest(url.getBytes("UTF-8")))hash.append(String.format(Locale.ROOT,"%02x",b&255));
                    String key=hash.toString();
                    try(InputStream cached=a.artStream(key)){continue;}catch(FileNotFoundException absent){}
                    HttpsURLConnection c=connect(url);
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                    try(InputStream input=c.getInputStream()){
                        byte[] buf=new byte[16384];int n;
                        while((n=input.read(buf))!=-1){if(bytes.size()+n>4194304)throw new IOException();bytes.write(buf,0,n);}
                    }finally{c.disconnect();}
                    byte[] data=bytes.toByteArray();
                    BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;
                    BitmapFactory.decodeByteArray(data,0,data.length,opt);
                    if(opt.outWidth<1||opt.outHeight<1||opt.outWidth>4096||opt.outHeight>4096)throw new IOException();
                    File temp=File.createTempFile("art-",".pending",a.getFilesDir());
                    try(FileOutputStream out=new FileOutputStream(temp)){out.write(data);out.getFD().sync();}
                    if(!temp.renameTo(new File(a.getFilesDir(),key)))throw new IOException();
                    added++;
                }catch(Exception e){failed++;}
            }
            caching=false;
            String message=added+" images added · "+failed+" failed";
            a.runOnUiThread(()->{if(!a.isDestroyed()){a.notice(message);a.adapter.notifyDataSetChanged();}});
        });
    }
}
