package app.lockon.rustlab;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.view.View;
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
        choose("Accent",new String[]{"Teal","Blue","Violet","Coral","System","Custom color"},j->{
            if(j<ACCENT.length){accent(ACCENT[j]);return;}
            if(j==ACCENT.length){accent(null);return;}
            EditText field=new EditText(a);field.setSingleLine();field.setHint("#357FE3");
            field.setText(a.pref("settings.themeColor","357FE3"));field.selectAll();
            AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Custom accent").setView(field)
                .setNegativeButton("Cancel",null).setPositiveButton("Apply",null).show();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                String hex=field.getText().toString().trim().replaceFirst("^#","");
                if(!hex.matches("[a-fA-F0-9]{6}")){field.setError("Enter six hex digits");return;}
                dialog.dismiss();accent(hex.toUpperCase(Locale.ROOT));
            });
        });
    }
    void start(){
        setFilters(defaults());
        String start=a.pref("settings.start","CARDS");
        if(start.equals("EDITOR")||start.equals("LAST")&&local().getBoolean("editor",false))a.select(true);
        else if(current.optBoolean("deck_colors")||current.optInt("sort")!=0)a.send("filters",filterText(),0);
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
            else a.notice("Setting saved");
        });
    }
    void choose(String title,String[] choices,Consumer<Integer> use){
        new AlertDialog.Builder(a).setTitle(title).setItems(choices,(d,i)->use.accept(i)).setNegativeButton("Cancel",null).show();
    }
    String on(String key,boolean fallback){return a.enabled(key,fallback)?"On":"Off";}
    void toggle(String key,boolean fallback,boolean restart){change(key,""+!a.enabled(key,fallback),restart);}
    void settings(){
        choose("Settings",new String[]{"Backups & migration","Card database · "+a.syncCatalog().optJSONArray("cards").length(),
            "Rules · "+a.pref("ruleset","standard"),"Artwork · "+on("showArtwork",true),
            "Theme · "+a.pref("settings.theme","DARK"),"Pure black · "+on("settings.pureBlack",false),
            "Accent color","Interface size · "+a.pref("settings.size","DEFAULT"),
            "Open on · "+a.pref("settings.start","CARDS"),"Deck colors only · "+on("settings.autoDeckColors",false),
            "Check weekly · "+on("settings.catalogChecks",false),"About Lock On"},i->{
            switch(i){
                case 0:a.backups();break;
                case 1:database();break;
                case 2:
                    try{
                        JSONArray rules=rules(a.syncCatalog());String[] labels=new String[rules.length()];
                        for(int j=0;j<labels.length;j++)labels[j]=rules.getJSONObject(j).optString("name")+" · "+rules.getJSONObject(j).optInt("mainDeckSize",50)+" cards";
                        choose("Rules",labels,j->change("ruleset",rules.optJSONObject(j).optString("id"),false));
                    }catch(Exception e){a.notice(e.getMessage());}
                    break;
                case 3:toggle("showArtwork",true,false);break;
                case 4:options("Theme","settings.theme",new String[]{"LIGHT","DARK","SYSTEM"},true);break;
                case 5:toggle("settings.pureBlack",false,true);break;
                case 6:chooseAccent();break;
                case 7:options("Interface size","settings.size",new String[]{"SMALL","DEFAULT","LARGE","LARGER"},true);break;
                case 8:options("Open on","settings.start",new String[]{"DECKS","CARDS","EDITOR","SYNC","SETTINGS","LAST"},false);break;
                case 9:toggle("settings.autoDeckColors",false,false);break;
                case 10:toggle("settings.catalogChecks",false,false);break;
                default:a.show("Lock On 26.12.19","Rust for Android · Local storage\n\nData from gcg-api (gcgapi.com), ODbL 1.0. Card images and text © Bandai. Unaffiliated with Bandai.");
            }
        });
    }
    void options(String label,String key,String[] items,boolean restart){choose(label,items,j->change(key,items[j],restart));}
    JSONObject currentFilters(){return current;}
    void setFilters(JSONObject f){
        current=f;
        boolean active=f.optBoolean("deck_colors")||!f.optString("traits").isEmpty();
        for(String key:KEYS)if(f.optJSONArray(key)!=null&&f.optJSONArray(key).length()>0)active=true;
        a.filterButton.setText(active?"Filters •":"Filters");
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
        new AlertDialog.Builder(a).setTitle("Filter & sort").setView(scroll)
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
        new AlertDialog.Builder(a).setTitle(LABELS[j]).setMultiChoiceItems(vals,check,(d,i,b)->check[i]=b)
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
                    new AlertDialog.Builder(a).setTitle("Catalog URL").setView(input).setNegativeButton("Cancel",null)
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
            AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle(archive==null?"Review catalog":"Restore archive").setMessage(summary.toString()).setNegativeButton("Cancel",null);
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
                            if(!a.isDestroyed())new AlertDialog.Builder(a).setTitle("New card data available")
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
