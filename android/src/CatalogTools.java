package app.lockon.rustlab;

import android.animation.ValueAnimator;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

final class CatalogTools {
    private final MainActivity a;
    private static final String FEED="https://raw.githubusercontent.com/yzRobo/gcg-api/main/data/";
    private static final String[] SORT={"Number","Level","Cost","Name","AP","HP","Newest"};
    private static final String[] SORT_ID={"NUMBER","LEVEL","COST","NAME","AP","HP","NEWEST"};
    private static final String[] ACCENT={"","00897B","357FE3","8052C7","D4522A"};
    private static final String[] ACCENT_NAMES={"Default","Teal","Blue","Violet","Coral","System","Custom color"};
    private volatile JSONObject current=new JSONObject();
    private volatile JSONArray bundledRules;
    private volatile FilterChoices filterChoices;
    private volatile boolean caching;
    private SettingsPanel settingsPanel;
    private int restoreOffset=-1,restoreCategory;
    private View settingsPage;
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
        if(list!=null&&list.length()>0)return list;
        // Normal startup loads the fallback on the worker before Settings can bind.
        if(bundledRules==null)bundledRules=new JSONObject(MainActivity.read(a.getAssets().open("rulesets.json"))).getJSONArray("rulesets");
        return bundledRules;
    }
    String configured(JSONObject file,JSONObject prefs)throws Exception{
        return configured(file,prefs,null);
    }
    JSONObject selectedRules(JSONObject file,JSONObject prefs)throws Exception{
        JSONArray rules=rules(file);
        JSONObject rule=rules.getJSONObject(0);
        for(int i=0;i<rules.length();i++)if(rules.getJSONObject(i).getString("id").equals(prefs.optString("ruleset")))rule=rules.getJSONObject(i);
        return rule;
    }
    String configured(JSONObject file,JSONObject prefs,String rawCatalog)throws Exception{
        JSONObject rule=selectedRules(file,prefs);
        // Only startup supplies the exact bundled JSON or our own normalized save.
        // Append the runtime field without re-encoding every card and printing.
        if(rawCatalog!=null&&!file.has("rules")&&file.length()>0&&rawCatalog.startsWith("{")){
            int end=rawCatalog.lastIndexOf('}');
            if(end>0&&rawCatalog.substring(end+1).trim().isEmpty()){
                String encoded=rule.toString();
                return new StringBuilder(end+encoded.length()+10).append(rawCatalog,0,end)
                    .append(",\"rules\":").append(encoded).append('}').toString();
            }
        }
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
        if("".equals(hex))prefs.remove("settings.themeColor");
        else if(hex!=null)put(prefs,"settings.themeColor",hex);
        a.configure(prefs,null,()->{cachePalette();a.recreate();});
    }
    private void chooseAccent(View anchor){
        ChoiceMenu choices=new ChoiceMenu(a,anchor,"Accent color");
        String current=accentLabel();
        for(int i=0;i<ACCENT_NAMES.length;i++){
            boolean custom=i==ACCENT_NAMES.length-1,system=i==ACCENT.length;
            boolean selected=custom?current.startsWith("#"):current.equals(ACCENT_NAMES[i]);
            String hex=custom?a.pref("settings.themeColor",""):system?"":ACCENT[i];
            int color=custom&&!selected?0:a.accentColor(hex,system);
            choices.choice(ACCENT_NAMES[i],selected,color,()->{
                if(custom)customAccent();
                else if(!selected)accent(system?null:hex);
            });
        }
        choices.show();
    }
    private void customAccent(){
        EditText field=new EditText(a);field.setSingleLine();field.setHint("#357FE3");
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setText(a.pref("settings.themeColor",""));field.setSelectAllOnFocus(true);
        field.setContentDescription("Hex color");
        MainActivity.InputPanel form=a.new InputPanel(field);
        AlertDialog dialog=a.alert("Custom accent").setView(form)
            .setNegativeButton("Cancel",null).setPositiveButton("Apply",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String hex=field.getText().toString().trim().replaceFirst("^#","");
            if(!hex.matches("[a-fA-F0-9]{6}")){form.invalid("Enter six hex digits");return;}
            dialog.dismiss();accent(hex.toUpperCase(Locale.ROOT));
        });
    }
    void savePanel(android.os.Bundle state){
        if(settingsPanel!=null){
            state.putInt("settingsCategory",settingsPanel.category());
            state.putInt("settingsOffset",settingsPanel.offset());
        }
    }
    void restorePanel(android.os.Bundle state){
        restoreCategory=state.getInt("settingsCategory",0);
        restoreOffset=state.getInt("settingsOffset",-1);
    }
    void closePanel(){
        if(filterSheet!=null)filterSheet.drawer.dismiss();
    }
    void refreshPanel(){
        if(settingsPanel!=null)settingsPanel.refresh();
    }
    void start(){
        a.calls.execute(this::choices);
        if(a.enabled("settings.catalogChecks",false)&&System.currentTimeMillis()-local().getLong("checked",0)>604800000L)download("",true);
    }
    JSONObject defaults(boolean editor){
        return put(put(new JSONObject(),"sort",index(SORT_ID,a.pref("settings.cardSort","NUMBER"))),
            "deck_colors",editor&&a.enabled("settings.autoDeckColors",true));
    }
    String filterText(){return current.toString();}
    void change(String key,String value,boolean restart){
        JSONObject prefs=put(clean(a.syncSettings()),key,value);
        a.configure(prefs,null,()->{
            if(restart){cachePalette();a.recreate();}
            else {
                if(key.equals("settings.autoDeckColors")||key.equals("settings.cardSort")||key.equals("settings.deckAsCards"))
                    a.editorState.defaultsChanged(key);
                if(settingsPanel!=null)refreshPanel();
                else a.saved("Setting saved");
            }
        });
    }
    void choose(String title,String[] choices,Consumer<Integer> use){
        a.alert(title).setItems(choices,(d,i)->use.accept(i)).setNegativeButton("Cancel",null).show();
    }
    void chooseOption(View anchor,String title,String[] labels,int selected,Consumer<Integer> use){
        ChoiceMenu choices=new ChoiceMenu(a,anchor,title);
        for(int i=0;i<labels.length;i++){
            int index=i;
            choices.choice(labels[i],i==selected,0,()->{if(index!=selected)use.accept(index);});
        }
        choices.show();
    }
    private void toggle(SettingsPanel panel,String label,String detail,String key,boolean fallback,boolean restart){
        panel.toggle(label,detail,()->a.enabled(key,fallback),()->change(key,""+!a.enabled(key,fallback),restart));
    }
    private static String display(String code){
        if(code.isEmpty())return "";
        if("LAST".equals(code))return "Last screen";
        return code.substring(0,1).toUpperCase(Locale.ROOT)+code.substring(1).toLowerCase(Locale.ROOT).replace('_',' ');
    }
    private String accentLabel(){
        if(a.enabled("settings.systemColors",false))return "System";
        String hex=a.pref("settings.themeColor","");
        for(int i=0;i<ACCENT.length;i++)if(ACCENT[i].equalsIgnoreCase(hex))return ACCENT_NAMES[i];
        return "#"+hex;
    }
    private void chooseRules(View anchor){
        try{
            JSONArray rules=rules(a.syncCatalog());String[] labels=new String[rules.length()];
            for(int j=0;j<labels.length;j++)labels[j]=rules.getJSONObject(j).optString("name")+"\n"+rules.getJSONObject(j).optInt("mainDeckSize",50)+" cards";
            chooseOption(anchor,"Rules",labels,ruleIndex(rules),j->change("ruleset",rules.optJSONObject(j).optString("id"),false));
        }catch(Exception e){a.problem(e.getMessage());}
    }
    private int ruleIndex(JSONArray rules){
        for(int i=0;i<rules.length();i++)
            if(rules.optJSONObject(i).optString("id").equals(a.pref("ruleset","")))return i;
        return 0;
    }
    private String ruleName(){
        try{
            JSONArray rules=rules(a.syncCatalog());
            return rules.getJSONObject(ruleIndex(rules)).getString("name");
        }catch(Exception e){return display(a.pref("ruleset","standard"));}
    }
    private static final String[] START={"DECKS","CARDS","LAST","EDITOR","SYNC","SETTINGS"};
    private static final String[] START_LABELS={"Decks","Cards","Last screen","Editor","Sync","Settings"};
    private static final String[] THEMES={"SYSTEM","LIGHT","DARK"};
    private static final String[] SIZES={"SMALL","DEFAULT","LARGE","LARGER"};
    private static final String[] MOTION={"SYSTEM","REDUCED","FULL"};


    private void navToggle(SettingsPanel panel,String label,String detail,String key){
        panel.toggle(label,detail,()->local().getBoolean(key,true),()->{
            local().edit().putBoolean(key,!local().getBoolean(key,true)).apply();
            a.navigationChanged();refreshPanel();
        });
    }
    private void editorSettings(SettingsPanel panel){
        String[] orderLabels=new String[PhoneShell.ORDERS.length];
        for(int i=0;i<orderLabels.length;i++){
            String[] names=PhoneShell.ORDERS[i].split("_");
            orderLabels[i]=display(names[0])+", "+display(names[1])+", "+display(names[2]);
        }
        java.util.function.IntSupplier order=()->index(PhoneShell.ORDERS,local().getString("editorBar",PhoneShell.ORDERS[0]));
        panel.item("Bar order","list",()->orderLabels[order.getAsInt()],anchor->
            chooseOption(anchor,"Bar order",orderLabels,order.getAsInt(),i->{
                local().edit().putString("editorBar",PhoneShell.ORDERS[i]).apply();
                a.navigationChanged();refreshPanel();
            }));
        panel.toggle("Pin Analysis and Test to the bar",null,
            ()->local().getBoolean("barExtras",false),()->{
                local().edit().putBoolean("barExtras",!local().getBoolean("barExtras",false)).apply();
                a.navigationChanged();refreshPanel();
            });
        panel.editorSections(id->!local().getStringSet("moreHidden",Collections.emptySet()).contains(id),id->{
            Set<String> hidden=new HashSet<>(local().getStringSet("moreHidden",Collections.emptySet()));
            if(!hidden.remove(id))hidden.add(id);
            if(hidden.size()>=PhoneShell.PAGES.length-2){
                a.notice("Keep at least one editor section visible");
                return;
            }
            local().edit().putStringSet("moreHidden",hidden).apply();
            a.navigationChanged();refreshPanel();
        });
    }
    View settingsView(){
        if(settingsPage!=null){refreshPanel();return settingsPage;}
        SettingsPanel panel=new SettingsPanel(a,restoreCategory);
        settingsPanel=panel;

        panel.group(0,"General");
        java.util.function.IntSupplier start=()->{
            int i=index(START,a.pref("settings.start","DECKS"));
            return START[i].equals("SYNC")&&!a.phone.syncShown()?0:i;
        };
        panel.item("Open on","navigation",()->START_LABELS[start.getAsInt()],anchor->{
            ChoiceMenu choices=new ChoiceMenu(a,anchor,"Open on");
            for(int i=0;i<START.length;i++){
                if("SYNC".equals(START[i])&&!a.phone.syncShown())continue;
                int n=i;
                choices.choice(START_LABELS[i],i==start.getAsInt(),0,()->{
                    if(!START[n].equals(a.pref("settings.start","DECKS")))change("settings.start",START[n],false);
                });
            }
            choices.show();
        });
        panel.item("Sort cards by","sort",()->SORT[defaultSort()],anchor->sortMenu(anchor,defaultSort(),i->change("settings.cardSort",SORT_ID[i],false)));
        panel.action("Device name","phone",()->SyncTools.name(a),"Rename",()->SyncTools.rename(a));
        panel.action("Welcome tour","play",null,"Show again",a::showTour);

        panel.group(0,"Navigation bar");
        navToggle(panel,"Show Sync","Hiding Sync keeps your paired devices.","syncShown");
        View sync=panel.action("Sync","sync",null,null,()->a.showPage("SYNC"));
        panel.visibleWhen(sync,()->!local().getBoolean("syncShown",true));
        navToggle(panel,"Show labels",null,"navLabels");

        panel.group(1,"Appearance");
        panel.segments("Theme",new String[]{"System","Sky","Twilight"},()->index(THEMES,a.pref("settings.theme","DARK")),
            i->change("settings.theme",THEMES[i],true));
        panel.item("Theme color","palette",this::accentLabel,this::chooseAccent);
        if(!"LIGHT".equals(a.pref("settings.theme","DARK")))
            toggle(panel,"Pure black","Use a black background in dark mode.","settings.pureBlack",false,true);

        panel.group(1,"Display");
        panel.segments("Interface size",new String[]{"Small","Default","Large","Larger"},()->index(SIZES,a.pref("settings.size","DEFAULT")),
            i->change("settings.size",SIZES[i],true));
        panel.segments("Animations",new String[]{"System","Reduced","Full"},()->index(MOTION,a.pref("settings.motion","SYSTEM")),
            i->change("settings.motion",MOTION[i],false));
        toggle(panel,"Card artwork",null,"showArtwork",true,false);

        panel.group(2,"Deck editor");
        if(!a.phone.wide())editorSettings(panel);
        toggle(panel,"Open decks in grid view",null,"settings.deckAsCards",!a.shortLandscape(),false);
        toggle(panel,"Match deck colors","Show cards that fit the deck’s color limit.","settings.autoDeckColors",true,false);
        panel.item("Ruleset","cards",this::ruleName,this::chooseRules);

        panel.group(3,"Updates");
        panel.action("Lock On","download",a.updates::summary,null,()->a.updates.show(a));
        panel.action("Card list","database",()->a.syncCatalog()==null?"":cardCount(a.syncCatalog().optJSONArray("cards").length()),null,this::database);
        toggle(panel,"Check for card updates weekly",null,"settings.catalogChecks",false,false);
        panel.group(3,"Backups");
        panel.action("Backups & migration","folder",null,null,a::backups);
        panel.action("About Lock On","info",null,null,()->a.show("Lock On "+a.updates.version,"Decks are stored on this device.\n\nData from gcg-api (gcgapi.com), ODbL 1.0. Card images and text © Bandai. Unaffiliated with Bandai."));
        panel.group(3,"Reset Lock On");
        panel.destructiveAction("Delete all data",this::confirmDeleteData);
        settingsPage=panel.page(restoreOffset);
        restoreOffset=-1;
        return settingsPage;
    }
    private void confirmDeleteData(){
        MainActivity.InputDialog dialog=a.new InputDialog("Delete all data?","Delete all data",true);
        LinearLayout body=dialog.body;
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
        dialog.styleField(field,a.DANGER);
        LinearLayout.LayoutParams input=new LinearLayout.LayoutParams(a.F,a.W);
        input.topMargin=a.dp(10);
        body.addView(field,input);
        TextView delete=dialog.accept;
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
        dialog.show();
    }
    private int defaultSort(){return index(SORT_ID,a.pref("settings.cardSort","NUMBER"));}
    private void sortMenu(View anchor,int selected,Consumer<Integer> use){
        int[] order={0,6,1,2,4,5,3};
        String[] labels=new String[order.length];
        int at=0;
        for(int i=0;i<order.length;i++){
            labels[i]=SORT[order[i]];
            if(order[i]==selected)at=i;
        }
        chooseOption(anchor,"Sort cards by",labels,at,i->use.accept(order[i]));
    }
    void chooseSort(View anchor){
        sortMenu(anchor,current.optInt("sort",defaultSort()),i->{
            JSONObject next=copyFilters();
            apply(put(next,"sort",i));
        });
    }
    String sortLabel(){
        int index=current.optInt("sort",defaultSort());
        return SORT[index>=0&&index<SORT.length?index:defaultSort()];
    }
    JSONObject copyFilters(){
        try{return new JSONObject(filterText());}
        catch(JSONException unexpected){throw new IllegalStateException(unexpected);}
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
        if(a.filterButton.view.isSelected()!=active)a.filterButton.setActive(active);
        a.filtersChanged();
    }
    void apply(JSONObject f){
        setFilters(f);
        a.refreshResults();
    }
    static final String[] KEYS={"colors","types","sets","rarities","level","cost","ap","hp"};
    static final String[] FIELDS={"colors","type","setCode","rarity","level","cost","ap","hp"};
    static final String[] LABELS={"Colors","Types","Sets","Rarities","Level","Cost","AP","HP"};
    // The installed catalog is immutable. A mirror or restore can replace it even
    // when the version number stays the same. Avoid retaining the previous cards.
    private FilterChoices choices(){
        JSONArray cards=a.syncCatalog().optJSONArray("cards");
        FilterChoices cached=filterChoices;
        if(cached==null||cached.source.get()!=cards)filterChoices=cached=new FilterChoices(cards);
        return cached;
    }
    private static final class FilterChoices {
        final WeakReference<JSONArray> source;
        final String[][] labels=new String[4][];
        final List<List<Integer>> stats=new ArrayList<>();
        FilterChoices(JSONArray cards){
            source=new WeakReference<>(cards);
            List<SortedSet<String>> text=new ArrayList<>();
            List<SortedSet<Integer>> numbers=new ArrayList<>();
            for(int i=0;i<4;i++){
                text.add(new TreeSet<>(String.CASE_INSENSITIVE_ORDER));
                numbers.add(new TreeSet<>());
            }
            for(int i=0;i<cards.length();i++){
                JSONObject card=cards.optJSONObject(i);
                for(int j=0;j<4;j++){
                    Object value=card.opt(FIELDS[j]);
                    SortedSet<String> all=text.get(j);
                    if(value instanceof JSONArray){
                        JSONArray list=(JSONArray)value;
                        for(int n=0;n<list.length();n++)all.add(list.optString(n));
                    }else if(!card.isNull(FIELDS[j])&&!value.toString().isEmpty())all.add(value.toString());
                    String field=FIELDS[j+4];
                    if(!card.isNull(field))numbers.get(j).add(card.optInt(field));
                }
            }
            for(int j=0;j<4;j++){
                labels[j]=text.get(j).toArray(new String[0]);
                stats.add(new ArrayList<>(numbers.get(j)));
            }
        }
    }
    private FilterSheet filterSheet;
    boolean filterSheetClosed(){return filterSheet==null;}
    void resultsChanged(){
        if(filterSheet!=null)filterSheet.showCount();
    }
    void filters(){
        if(filterSheet!=null||!a.ready)return;
        new FilterSheet().show();
    }

    /** The sheet stays open while Rust filters the live catalog. Each request gets its own snapshot. */
    private final class FilterSheet {
        int field=-1,resultCount;
        final Dialog drawer=new Dialog(a){
            @Override public void onBackPressed(){
                if(field>=0)showFilters();
                else super.onBackPressed();
            }
        };
        final LinearLayout body=a.box(true);
        final ScrollView scroll=new MobileScroll.Panel(a);
        final ScrollView checklist=new MobileScroll.Panel(a);
        final LinearLayout rows=a.box(true);
        final TextView heading=a.heading("Filters",22);
        final TextView back=a.iconButton("back","Back to filters",v->showFilters());
        final TextView clear=a.button("Reset",v->reset());
        final TextView resultsButton=a.primary("",v->{if(field>=0)showFilters();else drawer.dismiss();});
        final TextView resultLabel=a.text("",14,a.ON_FILL,true);
        final boolean editor="EDITOR".equals(a.currentPage());
        final JSONObject options=copyFilters();
        final ArrayList<Runnable> refresh=new ArrayList<>();
        final EditText trait=new EditText(a);
        final Runnable search=this::commit;
        boolean resetting;

        void show(){
            drawer.requestWindowFeature(Window.FEATURE_NO_TITLE);
            drawer.setCanceledOnTouchOutside(true);
            LinearLayout sheet=a.box(true);
            sheet.setPadding(a.dp(16),a.dp(8),a.dp(16),a.dp(16));
            LinearLayout header=a.box(false);
            back.setVisibility(View.GONE);
            header.addView(back,a.dp(48),a.dp(48));
            heading.setMinHeight(a.dp(48));
            if(android.os.Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
            header.addView(heading,a.flex());
            sheet.addView(header,a.F,a.W);
            body.setPadding(0,0,0,a.dp(4));
            // The catalog bar already exposes every type and the five standard colors.
            // Imported catalogs can still offer colors without a quick swatch.
            for(String color:choices().labels[0])if(!BrowserPage.hasSwatch(color)){
                pickers(0);break;
            }
            android.content.res.Configuration config=a.getResources().getConfiguration();
            float scale=config.fontScale*a.fontScale;
            boolean large=scale>1.25f&&config.screenWidthDp<400;
            // Let a short phone use its full width before wrapping the range.
            boolean stack=config.screenWidthDp<380||large;
            boolean compact=stack&&config.screenHeightDp<=680;
            TextView guide=a.text("Tap values or drag across a range",13,a.SUB,false);
            guide.setPadding(0,a.dp(4),0,a.dp(compact?8:12));body.addView(guide,a.F,a.W);
            List<List<Integer>> stats=choices().stats;
            for(int k=0;k<stats.size();k++){
                if(stats.get(k).isEmpty())continue;
                String label=LABELS[k+4];
                LinearLayout line=a.box(stack);
                TextView caption=a.text(label,14,a.INK,true);
                caption.setPadding(0,0,a.dp(6),stack?a.dp(compact?2:4):0);
                int labelWidth=Math.max(a.dp(48),(int)Math.ceil(caption.getPaint().measureText("Level"))+a.dp(8));
                LinearLayout legend=a.box(!stack);
                TextView range=a.text("",12,a.MINT,true);
                range.setSingleLine();
                range.setAutoSizeTextTypeUniformWithConfiguration(9,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                legend.addView(caption,a.W,a.W);legend.addView(range,stack?a.W:a.F,a.W);
                line.addView(legend,stack?a.F:labelWidth,a.W);
                NumberStrip numbers=new NumberStrip(k+4,stats.get(k),range);
                if(stack)line.addView(numbers,a.F,a.W);
                else line.addView(numbers,a.flex());
                LinearLayout.LayoutParams strip=new LinearLayout.LayoutParams(a.F,a.W);
                strip.bottomMargin=a.dp(compact?4:8);body.addView(line,strip);
            }
            if(large){pickers(2);pickers(3);}
            else pickers(2,3);
            trait.setHint("Search traits");
            trait.setContentDescription("Trait");
            trait.setTextSize(15*a.fontScale);
            trait.setTextColor(a.INK);trait.setHintTextColor(a.SUB);
            trait.setCompoundDrawablesRelative(a.inlineIcon("search",a.SUB),null,null,null);
            trait.setCompoundDrawablePadding(a.dp(8));
            android.graphics.drawable.GradientDrawable focus=a.pill(Color.TRANSPARENT,12);
            focus.setStroke(a.dp(2),a.MINT);
            a.stateSurface(trait,a.pill(a.BG,12),focus,android.R.attr.state_focused);
            trait.setPadding(a.dp(12),a.dp(8),a.dp(8),a.dp(8));
            trait.setSingleLine();trait.setMinHeight(a.dp(48));trait.setText(options.optString("traits"));
            trait.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            trait.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){}
                public void afterTextChanged(Editable text){
                    if(resetting)return;
                    put(options,"traits",text.toString().trim());
                    trait.removeCallbacks(search);trait.postDelayed(search,120);
                }
            });
            body.addView(trait,a.F,a.W);
            scroll.setClipToPadding(true);
            scroll.addView(body,a.F,a.W);
            // Give excess height to the scrollable middle, keeping both actions above the IME.
            MobileScroll.addInGutter(sheet,scroll,a.W);
            checklist.addView(rows,a.F,a.W);
            checklist.setVisibility(View.GONE);
            MobileScroll.addInGutter(sheet,checklist,a.W);
            LinearLayout footer=a.box(false);
            footer.setPadding(0,a.dp(8),0,0);
            clear.setBackground(a.pill(a.BG,15));clear.setTextColor(a.INK);
            footer.addView(clear,a.dp(86),a.W);
            // The live label moves within a fixed, immediately tappable surface.
            FrameLayout confirm=new FrameLayout(a);
            confirm.addView(resultsButton,a.F,a.F);
            resultLabel.setGravity(Gravity.CENTER);
            resultLabel.setFontFeatureSettings("tnum");
            resultLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            resultLabel.setPadding(a.dp(8),0,a.dp(8),0);
            resultLabel.setMinimumHeight(a.dp(48));
            confirm.addView(resultLabel,a.F,a.W);
            LinearLayout.LayoutParams lp=a.flex();lp.setMarginStart(a.dp(8));
            footer.addView(confirm,lp);
            sheet.addView(footer,a.F,a.W);
            updateControls();showCount();

            drawer.setContentView(sheet);
            drawer.create();
            Window window=drawer.getWindow();
            window.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            window.setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(a.pill(a.PANEL,24),a.dp(8)));
            window.setLayout(a.getResources().getConfiguration().screenWidthDp<=496?a.F:a.dp(496),a.W);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                |WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            window.setWindowAnimations(a.motion()?android.R.style.Animation_InputMethod:0);
            filterSheet=this;
            drawer.setOnDismissListener(d->{
                trait.removeCallbacks(search);
                filterSheet=null;
                if(!a.isFinishing()&&!a.isDestroyed()&&a.ready)commit();
            });
            drawer.show();
        }

        void showCount(){
            if(a.phone.browser.resultsUnavailable()){
                String label=field<0?"Show results":"Done";
                resultsButton.setContentDescription(label);
                resultLabel.setText(label);
                return;
            }
            int count=a.cards.length();
            String matches=java.text.NumberFormat.getIntegerInstance().format(count)+(count==1?" card":" cards");
            String label=field<0?"Show "+matches:"Done ("+matches+")";
            if(label.contentEquals(resultLabel.getText()))return;
            resultsButton.setContentDescription(label);
            resultLabel.setText(label);
            if(resultLabel.isShown()&&resultLabel.isLaidOut()&&count!=resultCount)a.roll(resultLabel,count-resultCount);
            resultCount=count;
        }
        void pickers(int... fields){
            LinearLayout line=a.box(false);
            for(int choice:fields){
                TextView row=a.button("",v->showChoices(choice));
                row.setCompoundDrawablesRelative(null,null,a.inlineIcon("chev",a.SUB),null);
                a.selectionSurface(row,a.BG,14,true);
                row.setTextSize(13*a.fontScale);
                row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                row.setPaddingRelative(a.dp(10),a.dp(6),a.dp(6),a.dp(6));
                row.setMaxLines(2);row.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.setMinHeight(a.dp(48));
                LinearLayout.LayoutParams p=a.flex();
                if(line.getChildCount()>0)p.setMarginStart(a.dp(8));
                line.addView(row,p);
                refresh.add(()->{
                    boolean active=hasValues(KEYS[choice]);
                    String label=summary(options,choice);
                    if(row.isSelected()==active&&label.contentEquals(row.getText()))return;
                    row.setSelected(active);
                    row.setText(label);
                    row.setTextColor(active?a.MINT:a.INK);
                });
            }
            LinearLayout.LayoutParams space=new LinearLayout.LayoutParams(a.F,a.W);
            space.setMargins(0,a.dp(4),0,a.dp(8));
            body.addView(line,space);
        }
        // Keep the original scroll view attached so Back and Done restore the same position.
        void showChoices(int choice){
            if(trait.hasFocus()){
                a.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(trait.getWindowToken(),0);
                trait.clearFocus();
            }
            commit();
            String[] values=choices().labels[choice];
            boolean[] checked=checkedChoices(options,choice,values);
            rows.removeAllViews();
            for(int i=0;i<values.length;i++){
                CheckBox box=new CheckBox(a);
                box.setText(optionName(choice,values[i]));
                box.setTextSize(15*a.fontScale);
                box.setTextColor(a.INK);
                box.setMinHeight(a.dp(48));
                box.setPaddingRelative(a.dp(8),0,a.dp(8),0);
                box.setButtonTintList(android.content.res.ColorStateList.valueOf(a.MINT));
                box.setChecked(checked[i]);
                box.setOnClickListener(v->{
                    JSONArray chosen=new JSONArray();
                    for(int k=0;k<values.length;k++)if(((CheckBox)rows.getChildAt(k)).isChecked())chosen.put(values[k]);
                    put(options,KEYS[choice],chosen);
                    if(choice==0&&chosen.length()>0)put(options,"deck_colors",false);
                    commit();
                });
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.F,a.W);
                if(i>0)lp.topMargin=a.dp(8);
                rows.addView(box,lp);
            }
            checklist.scrollTo(0,0);
            page(choice);
        }
        void showFilters(){
            updateControls();
            page(-1);
        }
        void page(int choice){
            field=choice;
            boolean picking=choice>=0;
            heading.setText(picking?LABELS[choice]:"Filters");
            drawer.setTitle(heading.getText());
            back.setVisibility(picking?View.VISIBLE:View.GONE);
            scroll.setVisibility(picking?View.GONE:View.VISIBLE);
            checklist.setVisibility(picking?View.VISIBLE:View.GONE);
            a.enterSection(picking?checklist:scroll,picking?1:-1);
            clear.setText(picking?"All":"Reset");
            showCount();
        }
        boolean hasValues(String key){
            JSONArray values=options.optJSONArray(key);
            return values!=null&&values.length()>0;
        }
        void updateControls(){
            resetting=true;
            for(Runnable r:refresh)r.run();
            resetting=false;
        }
        void reset(){
            if(field>=0){
                options.remove(KEYS[field]);
                for(int k=0;k<rows.getChildCount();k++)((CheckBox)rows.getChildAt(k)).setChecked(false);
                commit();
                return;
            }
            for(String key:KEYS)options.remove(key);
            options.remove("traits");
            put(options,"deck_colors",editor&&a.enabled("settings.autoDeckColors",true));
            resetting=true;
            trait.setText("");resetting=false;
            update();
        }
        void update(){
            updateControls();commit();
        }
        void commit(){
            trait.removeCallbacks(search);
            String state=options.toString();
            if(state.equals(filterText()))return;
            try{apply(new JSONObject(state));}
            catch(JSONException unexpected){throw new IllegalStateException(unexpected);}
        }

        /** Let the scroll view keep vertical drags. A horizontal drag selects a contiguous run. */
        private final class NumberStrip extends LinearLayout {
            final String key;
            final List<Integer> values;
            final Paint highlight=new Paint(Paint.ANTI_ALIAS_FLAG);
            final int slop=ViewConfiguration.get(a).getScaledTouchSlop();
            int anchor,end,columns;
            final int rowHeight=a.dp(48);
            float downX,downY;
            final TextView readout;
            JSONArray beforeDrag;
            final float[] amount,from;
            final ValueAnimator band=ValueAnimator.ofFloat(0,1);
            NumberStrip(int field,List<Integer> numbers,TextView readout){
                super(a);
                this.readout=readout;
                key=KEYS[field];values=numbers;
                amount=new float[values.size()];from=new float[values.size()];
                band.setDuration(120);band.setInterpolator(a.ease);
                band.addUpdateListener(v->shade(v.getAnimatedFraction()));
                setBackground(a.pill(a.BG,12));
                highlight.setColor(a.FILL);
                setPadding(a.dp(4),0,a.dp(4),0);
                setGravity(Gravity.CENTER_VERTICAL);
                setBaselineAligned(false);
                for(int number:values){
                    TextView chip=a.text(Integer.toString(number),13,a.INK,true);
                    chip.setGravity(Gravity.CENTER);
                    chip.setMaxLines(1);
                    chip.setMinimumHeight(a.dp(48));
                    chip.setFontFeatureSettings("tnum");
                    chip.setAutoSizeTextTypeUniformWithConfiguration(11,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                    chip.setContentDescription(LABELS[field]+" "+number);
                    chip.setOnClickListener(v->{
                        JSONArray list=options.optJSONArray(key);
                        if(list==null)list=new JSONArray();
                        int index=find(list,number);
                        if(index>=0)list.remove(index);else list.put(number);
                        put(options,key,list);paint();commit();
                    });
                    a.interactive(chip,7);
                    addView(chip,a.flex());
                }
                refresh.add(this::paint);
            }
            // Spread the range across balanced rows. A drag may continue onto
            // the next row once it has started moving horizontally.
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                int width=MeasureSpec.getSize(widthSpec);
                int room=width-getPaddingLeft()-getPaddingRight();
                int fit=Math.max(1,room/a.dp(48)),size=values.size();
                int lines=(size+fit-1)/fit;
                columns=(size+lines-1)/lines;
                for(int i=0;i<size;i++){
                    int col=i%columns;
                    int w=(col+1)*room/columns-col*room/columns;
                    getChildAt(i).measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(rowHeight,MeasureSpec.EXACTLY));
                }
                setMeasuredDimension(width,lines*rowHeight);
            }
            @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
                int room=getWidth()-getPaddingLeft()-getPaddingRight();
                for(int i=0;i<getChildCount();i++){
                    View cell=getChildAt(i);
                    int x=getPaddingLeft()+(i%columns)*room/columns;
                    if(getLayoutDirection()==LAYOUT_DIRECTION_RTL)x=getWidth()-x-cell.getMeasuredWidth();
                    int y=i/columns*rowHeight;
                    cell.layout(x,y,x+cell.getMeasuredWidth(),y+rowHeight);
                }
            }
            int find(JSONArray list,int number){
                if(list!=null)for(int i=0;i<list.length();i++)if(number==list.optInt(i))return i;
                return -1;
            }
            void paint(){
                JSONArray list=options.optJSONArray(key);
                int first=-1,last=-1,count=0;
                boolean changed=false;
                for(int i=0;i<values.size();i++){
                    TextView cell=(TextView)getChildAt(i);
                    boolean selected=find(list,values.get(i))>=0;
                    if(selected){if(first<0)first=i;last=i;count++;}
                    if(cell.isSelected()==selected)continue;
                    cell.setSelected(selected);
                    changed=true;
                }
                // Keep the readout outside the touch area. Distinguish a pair
                // of discrete choices from a continuous run of numbers.
                String summary="";
                if(count==1)summary=String.valueOf(values.get(first));
                else if(count>1){
                    int low=values.get(first),high=values.get(last);
                    if(high-low+1==count)summary=low+"–"+high;
                    else if(count==2)summary=low+", "+high;
                    else summary="×"+count;
                }
                readout.setText(summary);readout.setVisibility(count==0?INVISIBLE:VISIBLE);
                if(!changed)return;
                band.cancel();
                System.arraycopy(amount,0,from,0,amount.length);
                if(isShown()&&isLaidOut()&&a.motion())band.start();
                else shade(1);
            }
            // Retarget from the painted values when the finger reverses. The
            // choice and hit area change immediately, independent of the tint.
            void shade(float progress){
                for(int i=0;i<amount.length;i++){
                    TextView chip=(TextView)getChildAt(i);
                    float next=chip.isSelected()?1:0;
                    amount[i]=from[i]+(next-from[i])*progress;
                    int ink=amount[i]>=.5f?a.ON_FILL:a.INK;
                    if(chip.getCurrentTextColor()!=ink)chip.setTextColor(ink);
                }
                invalidate();
            }
            @Override protected void onDetachedFromWindow(){
                band.cancel();shade(1);
                super.onDetachedFromWindow();
            }
            // Adjacent cells share a single rounded band. Only changing
            // segments need separate clips while the band grows or recedes.
            @Override protected void onDraw(Canvas canvas){
                super.onDraw(canvas);
                int radius=a.dp(8);
                for(int i=0;i<getChildCount();i++){
                    float alpha=amount[i];
                    if(alpha==0)continue;
                    int first=i;
                    while(i+1<amount.length&&(i+1)%columns!=0&&amount[i+1]==alpha)i++;
                    View start=getChildAt(first),end=getChildAt(i);
                    int left=Math.min(start.getLeft(),end.getLeft());
                    int right=Math.max(start.getRight(),end.getRight());
                    boolean before=first%columns!=0&&amount[first-1]>0;
                    boolean after=i+1<amount.length&&(i+1)%columns!=0&&amount[i+1]>0;
                    boolean rtl=getLayoutDirection()==LAYOUT_DIRECTION_RTL;
                    float inset=a.dp(4)+a.dp(3)*(1-alpha);
                    int save=canvas.save();
                    canvas.clipRect(left,start.getTop(),right,start.getBottom());
                    highlight.setAlpha(Math.round(255*alpha));
                    canvas.drawRoundRect(left-((rtl?after:before)?radius:0),start.getTop()+inset,
                        right+((rtl?before:after)?radius:0),start.getBottom()-inset,radius,radius,highlight);
                    canvas.restoreToCount(save);
                }
            }
            int at(float x,float y){
                int width=getWidth()-getPaddingLeft()-getPaddingRight();
                int col=(int)((x-getPaddingLeft())*columns/Math.max(1,width));
                col=Math.max(0,Math.min(columns-1,col));
                if(getLayoutDirection()==View.LAYOUT_DIRECTION_RTL)col=columns-1-col;
                return Math.max(0,Math.min(values.size()-1,(int)(y/rowHeight)*columns+col));
            }
            void range(MotionEvent event){
                int pos=at(event.getX(),event.getY());
                if(end==pos)return;
                end=pos;
                JSONArray run=new JSONArray();
                for(int i=Math.min(anchor,pos);i<=Math.max(anchor,pos);i++)run.put(values.get(i));
                put(options,key,run);paint();trait.removeCallbacks(search);trait.postDelayed(search,40);
            }
            @Override public boolean onInterceptTouchEvent(MotionEvent e){
                if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
                    downX=e.getX();downY=e.getY();anchor=at(downX,downY);end=-1;
                    beforeDrag=options.optJSONArray(key);
                }else if(e.getActionMasked()==MotionEvent.ACTION_MOVE){
                    float x=Math.abs(e.getX()-downX);
                    if(x>slop&&x>Math.abs(e.getY()-downY)){
                        requestDisallowInterceptTouchEvent(true);
                        range(e);
                        return true;
                    }
                }
                return false;
            }
            @Override public boolean onTouchEvent(MotionEvent e){
                if(e.getActionMasked()==MotionEvent.ACTION_UP&&end<0&&Math.abs(e.getX()-downX)<slop)
                    getChildAt(anchor).performClick();
                else if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_MOVE&&Math.abs(e.getX()-downX)>slop)
                    range(e);
                if(e.getActionMasked()==MotionEvent.ACTION_CANCEL||e.getActionMasked()==MotionEvent.ACTION_UP){
                    requestDisallowInterceptTouchEvent(false);
                    if(end>=0){
                        if(e.getActionMasked()==MotionEvent.ACTION_CANCEL){
                            if(beforeDrag==null)options.remove(key);else put(options,key,beforeDrag);
                            paint();
                        }
                        commit();
                    }
                }
                return true;
            }
        }
    }

    static String optionName(int field,String value){
        if(field>1||value.isEmpty())return value;
        StringBuilder result=new StringBuilder();
        for(String word:value.split("_")){
            if(word.isEmpty())continue;
            if(result.length()>0)result.append(' ');
            result.append(word.equals("EX")?word:word.substring(0,1)+word.substring(1).toLowerCase(Locale.ROOT));
        }
        return result.toString();
    }
    String summary(JSONObject f,int j){
        JSONArray selected=f.optJSONArray(KEYS[j]);int count=selected==null?0:selected.length();
        return LABELS[j]+"\n"+(count==0?"All":count==1?optionName(j,selected.optString(0)):count+" selected");
    }
    boolean[] checkedChoices(JSONObject f,int j,String[] vals){
        boolean[] check=new boolean[vals.length];
        JSONArray old=f.optJSONArray(KEYS[j]);
        for(int k=0;old!=null&&k<old.length();k++){
            String value=old.optString(k);
            int ix=Arrays.binarySearch(vals,value,String.CASE_INSENSITIVE_ORDER);
            if(ix>=0&&vals[ix].equals(value))check[ix]=true;
        }
        return check;
    }
    void values(JSONObject f,int j,Runnable changed){
        String[] vals=choices().labels[j];
        boolean[] check=checkedChoices(f,j,vals);
        String[] names=new String[vals.length];
        for(int k=0;k<vals.length;k++)names[k]=optionName(j,vals[k]);
        a.alert(LABELS[j]).setMultiChoiceItems(names,check,(d,i,b)->check[i]=b)
            .setNeutralButton("All",(d,i)->{f.remove(KEYS[j]);changed.run();})
            .setNegativeButton("Cancel",null).setPositiveButton("Done",(d,i)->{
                JSONArray chosen=new JSONArray();
                for(int k=0;k<check.length;k++)if(check[k])chosen.put(vals[k]);
                put(f,KEYS[j],chosen);changed.run();
            }).show();
    }
    private static String cardCount(int count){
        return java.text.NumberFormat.getIntegerInstance().format(count)+(count==1?" card":" cards");
    }
    void database(){
        JSONObject file=a.syncCatalog();
        String installed=file.optString("name")+"\n"+cardCount(file.optJSONArray("cards").length())+", version "+file.optString("version");
        ChoiceMenu.actions(a,"Card list",installed,
            new ChoiceMenu.Action("Update card list","sync","Review the latest list from gcg-api.",()->download("",false)),
            caching
                ?new ChoiceMenu.Action("Stop artwork download","x","Keep the images already saved.",()->caching=false)
                :new ChoiceMenu.Action("Download artwork","download","Save missing images for offline use.",this::cacheArt),
            new ChoiceMenu.Action("Import from file","folder","Preview a Lock On card list (.json).",()->a.pick(a.CATALOG_IMPORT)),
            new ChoiceMenu.Action("Import from link","wifi","Preview a card list from an HTTPS link.",this::catalogLink),
            new ChoiceMenu.Action("Export card list","export","Save just the card list as JSON.",()->a.pick(a.CATALOG_EXPORT)),
            new ChoiceMenu.Action("Restore original list","undo","Review the list included with Lock On.",()->openFile(null,false)));
    }
    private void catalogLink(){
        EditText input=new EditText(a);
        input.setHint("https://…");input.setText(local().getString("catalogUrl",""));input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        input.setContentDescription("Card list link");
        MainActivity.InputPanel form=a.new InputPanel(input);
        AlertDialog urlDialog=a.alert("Import from link").setView(form).setNegativeButton("Cancel",null)
            .setPositiveButton("Preview",null).show();
        urlDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{
            String url=input.getText().toString().trim();
            if(!url.startsWith("https://")||android.text.TextUtils.isEmpty(android.net.Uri.parse(url).getHost())){
                form.invalid("Enter an HTTPS address");return;
            }
            urlDialog.dismiss();download(url,false);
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
        int sets=rules(file).length();
        StringBuilder summary=new StringBuilder(file.optString("name")+" · v"+file.optString("version")+"\n"+cardCount(checked.optInt("count"))+" · "+sets+(sets==1?" ruleset":" rulesets"));
        if(missing.length()>0){
            summary.append("\n\n").append(missing.length()).append(" cards in your current library are missing. Their entries stay saved.");
            for(int i=0;i<Math.min(6,missing.length());i++)summary.append("\n").append(missing.optString(i));
        }
        if(archive!=null)summary.append("\n\nAdd decks, versions and folders as copies. You can also use the archived catalog and settings on this device.");
        else summary.append("\n\nUse this card list for all decks? Your saved cards stay intact.");
        a.runOnUiThread(()->{
            if(a.isDestroyed())return;
            AlertDialog.Builder b=a.alert(archive==null?"Review card list":"Restore archive").setMessage(summary.toString()).setNegativeButton("Cancel",null);
            if(archive!=null)b.setNeutralButton("Decks only",(d,w)->a.send("archive",archive,0));
            b.setPositiveButton(archive==null?"Install":"Include settings",(d,w)->{
                Runnable done=()->{
                    if(url!=null)local().edit().putString("catalogUrl",url).apply();
                    // The replacement activity has no page to host an in-app message yet.
                    cachePalette();Toast.makeText(a,"Card list installed",Toast.LENGTH_SHORT).show();a.recreate();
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
        if(!weekly)a.notice("Checking card list…");
        a.images.execute(()->{
            try{
                String raw;int version=0;
                if(url.isEmpty()){
                    version=Integer.parseInt(new JSONObject(fetch(FEED+"manifest.json")).getString("dataset_version").split("-")[0]);
                    local().edit().putLong("checked",System.currentTimeMillis()).apply();
                    if(weekly){
                        if(version>a.syncCatalog().optLong("version"))a.runOnUiThread(()->{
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
        if(list==null){a.notice("No artwork in this card list");return;}
        caching=true;a.notice("Downloading card artwork…");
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
            boolean complete=failed==0;
            a.runOnUiThread(()->{
                if(a.isDestroyed())return;
                if(complete)a.saved(message);else a.problem(message);
                a.adapter.notifyDataSetChanged();
            });
        });
    }
}
