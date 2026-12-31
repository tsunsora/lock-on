package app.lockon.rustlab;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.net.nsd.*;
import android.os.Build;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import static app.lockon.rustlab.SyncMerge.obj;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.*;
import static app.lockon.rustlab.SyncTransport.Outcome.*;

/** Phone side of the Windows v1 local sync protocol. All library mutations
 * are handed back to the activity's serial Rust queue and saved before ACK. */
final class SyncTools {
    private static final int SCAN = 5601;
    private static final String SERVICE = "_lockon._tcp.";
    private static final String SEARCHING = "Looking for computers…";
    private static final String UNAVAILABLE = "Discovery unavailable. Scan a QR code or pair manually.";
    private static final Map<MainActivity,SyncTools> owners = new IdentityHashMap<>();
    private final MainActivity a;
    private final SyncKeys keys;
    private final NsdManager nsd;
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private NsdManager.RegistrationListener registration;
    private NsdManager.DiscoveryListener discovery;
    // Long polls must never occupy the serial queue that pairs and saves decks.
    private final ScheduledThreadPoolExecutor invitations = new ScheduledThreadPoolExecutor(3);
    private final Map<String,InvitationWatch> watching = new HashMap<>();
    private final Map<String,String> answered = new HashMap<>();
    private Screen current;
    private boolean sending;
    private String device;
    private boolean closed, foreground;
    private volatile String phone;

    private SyncTools(MainActivity a) {
        this.a = a;
        phone=name(a);
        invitations.setRemoveOnCancelPolicy(true);
        keys = new SyncKeys(a);
        nsd = (NsdManager)a.getSystemService(Context.NSD_SERVICE);
    }
    static void resume(MainActivity a) {
        SyncTools s=owners.computeIfAbsent(a,SyncTools::new);
        s.foreground=true;
        if (s.device!=null && !s.device.isEmpty()) s.announce();
        if(s.current!=null)s.current.start();
    }
    static void ready(MainActivity a) {
        if (a.isDestroyed() || a.isFinishing()) return;
        SyncTools s=owners.computeIfAbsent(a,SyncTools::new);
        a.query("syncId","",0,v -> {
            s.device = v.optString("deviceId");
            if (!s.device.isEmpty() && !s.closed) s.announce();
            if(s.current!=null)s.current.start();
        });
    }
    static void background(MainActivity a) {
        SyncTools s=owners.get(a);
        if (s==null) return;
        s.foreground=false;
        s.stopAnnouncing();
        s.stopDiscovery();
    }
    static void close(MainActivity a) {
        SyncTools s = owners.remove(a);
        if (s == null) return;
        s.closed = true;
        s.current=null;
        s.stopDiscovery();
        s.stopAnnouncing();
        s.invitations.shutdownNow();
        s.network.shutdownNow();
    }
    static String name(MainActivity a) {
        return a.getPreferences(0).getString("deviceName",Build.MODEL+" · Lock On");
    }
    static void rename(MainActivity a) {
        EditText field=new EditText(a);
        field.setText(name(a));field.setSelectAllOnFocus(true);
        field.setContentDescription("Device name");
        MainActivity.InputPanel form=a.new InputPanel(field);
        AlertDialog dialog=a.alert("Device name").setView(form)
            .setPositiveButton("Save",null).setNegativeButton("Cancel",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=field.getText().toString().trim();
            if(value.isEmpty()||value.codePointCount(0,value.length())>60) {
                form.invalid("Enter a name of up to 60 characters.");return;
            }
            a.getPreferences(0).edit().putString("deviceName",value).apply();
            SyncTools owner=owners.get(a);
            if(owner!=null&&!value.equals(owner.phone)) {
                owner.phone=value;
                owner.stopAnnouncing();
                if(owner.device!=null&&!owner.device.isEmpty())owner.announce();
                owner.home();
            }
            a.tools.refreshPanel();
            dialog.dismiss();
        });
    }
    static View page(MainActivity a) {
        SyncTools owner=owners.computeIfAbsent(a,SyncTools::new);
        return owner.new Screen().root;
    }

    static boolean result(MainActivity a, int request, int status, Intent data) {
        if (request != SCAN) return false;
        if (status == Activity.RESULT_OK && data != null) {
            String link = data.getStringExtra("SCAN_RESULT");
            if (link != null && link.startsWith("lockon://pair?")) {
                resume(a);
                SyncTools s = owners.get(a);
                a.query("syncId","",0,v -> { s.device=v.optString("deviceId"); s.manual(link); });
            } else a.show("Invalid QR code","Scan the pairing code shown on the computer.");
        }
        return true;
    }
    private void stopAnnouncing() {
        if (registration == null) return;
        try { nsd.unregisterService(registration); } catch (RuntimeException ignored) { }
        registration=null;
    }
    private void announce() {
        if (!foreground || registration != null || nsd == null || closed) return;
        try {
            NsdServiceInfo info = new NsdServiceInfo();
            info.setServiceType(SERVICE);
            info.setServiceName("lockon-phone-" + device.substring(0, Math.min(8,device.length())));
            info.setPort(53340); // Discovery record only. The phone initiates every connection.
            info.setAttribute("role","phone"); info.setAttribute("name",phone);
            info.setAttribute("id",device); info.setAttribute("df","3"); info.setAttribute("pv","1");
            registration = new NsdManager.RegistrationListener() {
                public void onRegistrationFailed(NsdServiceInfo i,int code) { a.runOnUiThread(() -> { if(registration==this)registration=null; }); }
                public void onUnregistrationFailed(NsdServiceInfo i,int code) {}
                public void onServiceRegistered(NsdServiceInfo i) {}
                public void onServiceUnregistered(NsdServiceInfo i) {}
            };
            nsd.registerService(info,NsdManager.PROTOCOL_DNS_SD,registration);
        } catch (RuntimeException unsupported) { registration=null; }
    }

    private interface Work<T> { T run() throws Exception; }
    private <T> void run(String title,String message,Work<T> work,Consumer<T> done) {
        run(title,message,work,done,this::error);
    }
    private <T> void run(String title,String message,Work<T> work,Consumer<T> done,Consumer<Exception> failed) {
        if (closed) return;
        AlertDialog progress = a.alert(title).setMessage(message).setCancelable(false).show();
        network.execute(() -> {
            try {
                T result = work.run();
                a.runOnUiThread(() -> {
                    if (!closed && !a.isFinishing()) { progress.dismiss(); done.accept(result); }
                });
            } catch (Exception ex) {
                a.runOnUiThread(() -> {
                    if (closed || a.isFinishing()) return;
                    progress.dismiss();
                    failed.accept(ex);
                });
            }
        });
    }
    private void error(Exception ex) {
        String reason = ex instanceof javax.net.ssl.SSLException ? "Could not verify the desktop certificate. Check the address and pair again."
                : ex instanceof IOException && ex.getMessage()!=null ? ex.getMessage() : "Check the desktop, pairing and Wi-Fi connection.";
        a.show("Sync stopped",reason);
    }
    private void confirm(String title,String body,String action,Runnable accept,Runnable decline) {
        a.alert(title).setMessage(body)
                .setPositiveButton(action,(d,i)->accept.run())
                .setNegativeButton("Cancel",(d,i)->decline.run()).setOnCancelListener(d->decline.run()).show();
    }
    private static String uuid() { return UUID.randomUUID().toString(); }
    private static JSONObject call(SyncTransport client,String path,String token,JSONObject body) throws Exception {
        String text = client.request(path,token,body==null ? null : body.toString());
        return SyncTransport.reply(path,text);
    }
    private static JSONObject hello(SyncTransport client,String id) throws Exception {
        JSONObject h = call(client,"hello","",null);
        if (!"lock-on".equals(h.getString("app")) || h.getInt("protocolVersion")!=1
                || h.getInt("minProtocolVersion")>1 || h.getInt("dataFormatVersion")!=3
                || h.getString("deviceId").isEmpty() || (!id.isEmpty() && !id.equals(h.getString("deviceId"))))
            throw new IOException("A different or incompatible computer answered.");
        return h;
    }
    private void scan() {
        try {
            a.startActivityForResult(new Intent("com.google.zxing.client.android.SCAN")
                    .putExtra("SCAN_MODE","QR_CODE_MODE"),SCAN);
        } catch (ActivityNotFoundException e) {
            a.show("No QR scanner","Choose a nearby computer or tap Pair manually to enter its address and code.");
        }
    }
    private List<JSONObject> peers() {
        List<JSONObject> peers=new ArrayList<>();
        for(JSONObject p:keys.list())if(device!=null&&device.equals(p.optString("device")))peers.add(p);
        return peers;
    }
    private void home() {
        if(current!=null)current.redraw();
    }
    private final class Screen implements View.OnAttachStateChangeListener {
        final LinearLayout root=EditorPages.column(a);
        final LinearLayout content=EditorPages.column(a);
        final LinearLayout nearby=EditorPages.column(a);
        final ScrollView scroll=new MobileScroll.Panel(a);
        final List<NsdServiceInfo> devices=new ArrayList<>();
        final LinkedHashSet<String> chosen=new LinkedHashSet<>();
        JSONArray rows;
        String status=SEARCHING;
        boolean loading,loadFailed;

        final SettingsPanel.Segments tabs;
        final boolean shortWindow=a.getResources().getConfiguration().screenHeightDp<=640;

        Screen() {
            int inset=Math.max(0,(a.phone.pageWidth()-a.dp(760))/2);
            root.setPadding(inset,0,inset,0);
            LinearLayout header=SettingsPanel.header(a,"Sync");
            TextView help=a.iconButton("info","Troubleshoot",v->a.show("Troubleshoot",
                "Some guest networks block connections between devices. Check the computer’s private network firewall settings. In Devices, tap Pair manually to enter an address or link."));
            help.setBackground(a.pill(a.PANEL,14));
            header.addView(help,a.dp(48),a.dp(48));
            root.addView(header,a.F,a.W);
            tabs=new SettingsPanel.Segments(a,"Sync",new String[]{"Devices","Send decks"},
                ()->sending?1:0,index->selectTab(index==1),true);
            root.addView(tabs);
            scroll.setFillViewport(true);
            content.setPadding(a.dp(16),a.dp(shortWindow?12:16),a.dp(16),a.dp(shortWindow?12:24));
            scroll.addView(content,a.F,a.W);
            root.addView(scroll,new LinearLayout.LayoutParams(a.F,0,1));
            root.addOnAttachStateChangeListener(this);
        }
        void selectTab(boolean send){
            if(send==sending)return;
            sending=send;
            redraw();
            scroll.scrollTo(0,0);
            a.enterSection(scroll,send?1:-1);
        }
        @Override public void onViewAttachedToWindow(View v) {
            if(current!=null&&current!=this)stopDiscovery();
            current=this;
            if(device==null||device.isEmpty()){redraw();ready(a);}
            else if(!foreground)redraw();else start();
        }
        @Override public void onViewDetachedFromWindow(View v) {
            if(current==this){
                current=null;
                stopDiscovery();
            }
        }
        void start() {
            if(closed||!foreground||current!=this||device==null||device.isEmpty()||discovery!=null)return;
            devices.clear();
            status=nsd==null?UNAVAILABLE:SEARCHING;
            redraw();
            if(nsd!=null)discover(this);
        }
        LinearLayout deviceRow(String symbol,String name,String detail,String action,Runnable tap){
            boolean local=symbol.equals("phone");
            LinearLayout row=a.box(false),copy=EditorPages.column(a);
            int padding=a.dp(shortWindow?8:12);
            row.setPadding(a.dp(16),padding,a.dp(16),padding);
            row.setMinimumHeight(a.dp(72));
            row.setBackground(a.pill(a.PANEL,14));
            ImageView icon=new ImageView(a);
            icon.setImageDrawable(a.icon(symbol,a.SUB));
            row.addView(icon,a.dp(24),a.dp(24));
            copy.setPaddingRelative(a.dp(12),0,a.dp(8),0);
            if(local)EditorPages.add(copy,a.text(detail,13,a.SUB,false),0);
            EditorPages.add(copy,a.text(name,15,a.INK,true),4);
            if(!local&&!detail.isEmpty())EditorPages.add(copy,a.text(detail,13,a.SUB,false),4);
            row.addView(copy,a.flex());
            TextView link=a.text(action,14,a.MINT,true);
            if(action.isEmpty())link.setCompoundDrawablesRelative(null,null,a.inlineIcon(local?"edit":"chev",local?a.MINT:a.SUB),null);
            // A long action such as Reconnect must not crowd the computer name.
            if(!action.isEmpty()&&a.phone.pageWidth()<a.dp(352)*a.fontScale*a.getResources().getConfiguration().fontScale)
                EditorPages.add(copy,link,8);
            else row.addView(link);
            row.setContentDescription(name+", "+detail+", "+(local?"Rename":action.isEmpty()?"Manage":action));
            row.setFocusable(true);
            row.setOnClickListener(v->tap.run());a.interactive(row,14);
            return row;
        }
        void section(LinearLayout parent,String text){
            TextView title=a.heading(text,18);
            if(Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);
            EditorPages.add(parent,title,shortWindow?16:24);
        }
        void redraw() {
            if(current!=this)return;
            tabs.refresh();
            content.removeAllViews();
            if(device==null||device.isEmpty()){
                TextView busy=a.text("Starting Sync…",14,a.SUB,false);
                busy.setGravity(Gravity.CENTER);busy.setMinHeight(a.dp(72));
                EditorPages.add(content,busy,0);
                return;
            }
            if(sending){
                sendPanel();
                if(rows==null||rows.length()==0)return;
            }else EditorPages.add(content,deviceRow("phone",phone,"This device","",()->rename(a)),0);
            List<JSONObject> paired=peers();
            if(!paired.isEmpty()){
                section(content,"Paired devices");
                for(JSONObject p:paired) {
                    EditorPages.add(content,deviceRow("desktop",p.optString("name"),p.optString("host"),
                        sending?"Send":"",()->openPeer(p)),8);
                }
            }
            // Keep setup and discovery together while the spare space above
            // the pairing actions puts them within thumb reach on tall phones.
            if(!sending&&paired.isEmpty()){
                section(content,"Pair a computer");
                EditorPages.add(content,a.text("On the same Wi-Fi, open Sync on your computer.",14,a.SUB,false),8);
            }
            LinearLayout.LayoutParams space=new LinearLayout.LayoutParams(a.F,a.W,sending?0:1);
            space.topMargin=a.dp(!sending&&paired.isEmpty()?16:24);
            content.addView(nearby,space);
            updateNearby();
            if(!sending){
                EditorPages.add(content,a.primary("Scan QR code",v->scan()),16);
                EditorPages.add(content,a.button("Pair manually",v->manual("")),8);
            }
        }
        void libraryChanged(){
            rows=null;chosen.clear();
            redraw();
        }
        void sendPanel(){
            if(rows==null&&!loading){
                loading=true;loadFailed=false;
                a.query("library","",0,library->{
                    rows=library.optJSONArray("rows");
                    loading=false;
                    if(current==this&&sending)redraw();
                },message->{
                    loading=false;
                    rows=new JSONArray();loadFailed=true;
                    if(current==this&&sending){redraw();a.problem(message);}
                });
            }
            if(loadFailed){
                section(content,"Couldn’t load your decks");
                EditorPages.add(content,a.button("Try again",v->{rows=null;redraw();}),12);
                return;
            }
            boolean empty=rows!=null&&rows.length()==0;
            if(empty){
                section(content,"No decks to send");
                EditorPages.add(content,a.primary("Open Decks",v->a.showPage("DECKS")),16);
                return;
            }
            String title=chosen.isEmpty()?"Send a copy":
                chosen.size()==1?"1 deck selected":chosen.size()+" decks selected";
            section(content,title);
            EditorPages.add(content,a.text("Copies include cards, notes and tags. Folders and match logs stay here.",14,a.SUB,false),8);
            TextView choose=chosen.isEmpty()?a.primary("Choose decks",v->chooseDecks(null)):
                a.button("Change selection",v->chooseDecks(null));
            if(rows==null){
                choose.setText("Loading decks…");choose.setEnabled(false);
                choose.setBackground(a.pill(a.PANEL,14));choose.setTextColor(a.SUB);
            }
            EditorPages.add(content,choose,16);
        }
        void chooseDecks(JSONObject peer){
            if(rows==null||rows.length()==0){a.notice("Create a deck first.");return;}
            LinkedHashSet<String> draft=new LinkedHashSet<>(chosen);
            // Match library search without normalizing every deck on every keystroke.
            JSONArray choicesAtOpen=rows;
            String[] terms=new String[choicesAtOpen.length()];
            for(int i=0;i<terms.length;i++){
                JSONObject deck=choicesAtOpen.optJSONObject(i);
                String folder=deck.isNull("folder")?"":deck.optString("folder");
                terms[i]=DeckLibrary.fold(folder+" "+deck.optString("name"));
            }
            MainActivity.InputDialog dialog=a.new InputDialog(peer==null?"Choose decks":"Send to "+peer.optString("name"),
                peer==null?"Apply":"Review",false);
            LinearLayout form=dialog.body,list=EditorPages.column(a);
            EditText field=new EditText(a);field.setSingleLine();field.setMinHeight(a.dp(48));
            field.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            field.setOnEditorActionListener((v,action,event)->{
                if(action!=EditorInfo.IME_ACTION_DONE)return false;
                a.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(v.getWindowToken(),0);
                return true;
            });
            field.setTextSize(15*a.fontScale);field.setBackground(null);
            field.setTextColor(a.INK);field.setHintTextColor(a.SUB);
            field.setPadding(a.dp(12),0,a.dp(8),0);
            a.searchHint(field,"Search decks and folders","Search");
            LinearLayout search=a.box(false);
            a.searchSurface(search,field);
            search.addView(field,a.flex());
            TextView reset=a.iconButton("x","Clear search",v->field.setText(""));
            search.addView(reset,a.dp(48),a.dp(48));
            // On short screens one row for search and bulk actions leaves
            // space for the first complete result. Scroll the whole form
            // together so a short keyboard viewport never collapses the list.
            boolean inline=a.getResources().getConfiguration().screenWidthDp>=540;
            LinearLayout filters=a.box(!inline);
            if(inline)filters.addView(search,a.flex());else filters.addView(search,a.F,a.W);
            form.addView(filters,a.F,a.W);
            LinearLayout controls=a.box(false);
            TextView count=a.text("",13,a.SUB,true);
            count.setFontFeatureSettings("tnum");
            count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            dialog.footer.addView(count,0,a.flex());
            TextView all=a.button("All matches",null),clear=a.button("Clear all",null);
            all.setContentDescription("Select all matching decks");
            clear.setContentDescription("Clear all selections");
            controls.addView(all);controls.addView(clear);
            dialog.secondary=controls;
            filters.addView(controls,a.W,a.W);
            EditorPages.add(form,list,4);
            Runnable selection=()->{
                count.setText(draft.size()+" of 50");
                count.setTextColor(draft.size()>50?a.DANGER:a.SUB);
                clear.setEnabled(!draft.isEmpty());clear.setAlpha(clear.isEnabled()?1:.45f);
                dialog.accept.setEnabled(draft.size()<=50&&(peer==null||!draft.isEmpty()));
            };
            Runnable refresh=()->{
                list.removeAllViews();
                String query=DeckLibrary.fold(field.getText().toString().trim());
                reset.setVisibility(field.length()==0?View.GONE:View.VISIBLE);
                ArrayList<CheckBox> visible=new ArrayList<>();
                Map<String,List<JSONObject>> groups=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                for(int i=0;i<terms.length;i++){
                    if(!terms[i].contains(query))continue;
                    JSONObject deck=choicesAtOpen.optJSONObject(i);
                    String folder=deck.isNull("folder")?"":deck.optString("folder");
                    groups.computeIfAbsent(folder,k->new ArrayList<>()).add(deck);
                }
                for(Map.Entry<String,List<JSONObject>> group:groups.entrySet()){
                    List<JSONObject> decks=group.getValue();
                    boolean grouped=groups.size()>1||!group.getKey().isEmpty();
                    CheckBox folder=check(group.getKey().isEmpty()?"No folder":group.getKey(),true);
                    boolean checked=true;
                    for(JSONObject deck:decks)checked&=draft.contains(deck.optString("id"));
                    folder.setChecked(checked);
                    if(grouped)EditorPages.add(list,folder,8);
                    visible.add(folder);
                    List<CheckBox> boxes=new ArrayList<>();
                    for(JSONObject deck:decks){
                        String id=deck.optString("id");
                        String name=deck.optString("name");
                        int cards=deck.optInt("main");
                        CheckBox tick=check(name,false);
                        tick.setContentDescription(name+", "+cards+(cards==1?" card":" cards"));
                        visible.add(tick);
                        tick.setChecked(draft.contains(id));boxes.add(tick);
                        tick.setOnClickListener(v->{
                            if(tick.isChecked())draft.add(id);else draft.remove(id);
                            boolean full=true;
                            for(CheckBox item:boxes)full&=item.isChecked();
                            folder.setChecked(full);
                            selection.run();
                        });
                        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
                        lp.setMarginStart(grouped?a.dp(16):0);lp.topMargin=a.dp(8);
                        LinearLayout row=a.box(false);
                        row.addView(tick,a.flex());
                        TextView size=a.text(cards+"/"+deck.optInt("limit",50),13,a.SUB,false);
                        size.setFontFeatureSettings("tnum");size.setPadding(a.dp(8),0,0,0);
                        size.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                        row.addView(size,a.W,a.W);
                        row.setOnClickListener(v->tick.performClick());
                        row.setFocusable(false);row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                        list.addView(row,lp);
                    }
                    folder.setOnClickListener(v->{
                        for(int i=0;i<decks.size();i++){
                            String id=decks.get(i).optString("id");
                            if(folder.isChecked())draft.add(id);else draft.remove(id);
                            boxes.get(i).setChecked(folder.isChecked());
                        }
                        selection.run();
                    });
                }
                all.setEnabled(!groups.isEmpty());all.setAlpha(all.isEnabled()?1:.45f);
                if(groups.isEmpty())EditorPages.add(list,a.text("No matching decks",14,a.SUB,false),0);
                all.setOnClickListener(v->{
                    for(List<JSONObject> group:groups.values())for(JSONObject deck:group)draft.add(deck.optString("id"));
                    for(CheckBox box:visible)box.setChecked(true);
                    selection.run();
                });
                selection.run();
            };
            field.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){}
                public void afterTextChanged(android.text.Editable s){refresh.run();}
            });
            clear.setOnClickListener(v->{draft.clear();refresh.run();});
            dialog.show();
            dialog.accept.setOnClickListener(v->{
                if(rows!=choicesAtOpen){
                    dialog.dismiss();
                    a.notice("Your decks changed. Choose decks again.");
                    return;
                }
                chosen.clear();chosen.addAll(draft);
                dialog.dismiss();redraw();
                if(peer!=null)sendChosen(peer);
            });
            refresh.run();
        }
        CheckBox check(String text,boolean group){
            CheckBox b=new CheckBox(a);b.setText(text);b.setTextSize((group?15:14)*a.fontScale);
            b.setTextColor(group?a.MINT:a.INK);b.setMinHeight(a.dp(48));
            b.setButtonTintList(android.content.res.ColorStateList.valueOf(a.MINT));
            return b;
        }
        void openPeer(JSONObject peer){
            if(current!=this)return;
            if(!sending)paired(peer);
            else if(chosen.isEmpty())chooseDecks(peer);
            else sendChosen(peer);
        }
        void sendChosen(JSONObject peer){
            if(chosen.isEmpty()||chosen.size()>50)return;
            a.query("shareCopies",new JSONArray(chosen).toString(),0,result->{
                if(current==this&&sending)confirmCopies(peer,result.optJSONArray("decks"));
            });
        }
        @SuppressWarnings("deprecation")
        void updateNearby(){
            if(current!=this)return;
            nearby.removeAllViews();
            Map<String,JSONObject> paired=new HashMap<>();
            for(JSONObject p:peers())paired.put(p.optString("id"),p);
            List<NsdServiceInfo> visible=new ArrayList<>();
            for(NsdServiceInfo info:devices){
                JSONObject known=paired.get(attr(info,"id"));
                // A different address or certificate must be checked, never silently adopted.
                if(known==null||!known.optString("host").equals(info.getHost().getHostAddress())
                        ||known.optInt("port")!=info.getPort()||!known.optString("pin").equals(attr(info,"fp")))visible.add(info);
            }
            if(visible.isEmpty()){
                if(sending&&paired.isEmpty()){
                    section(nearby,"No paired computers");
                    EditorPages.add(nearby,a.button("Pair a computer",v->selectTab(false)),12);
                }
                boolean searching=SEARCHING.equals(status);
                int tint=searching?a.SUB:a.DANGER;
                String message=!searching&&sending?"Discovery unavailable. Pair manually in Devices.":status;
                TextView state=a.text(message,14,tint,false);
                state.setCompoundDrawablesRelative(a.inlineIcon(searching?"wifi":"alert",tint),null,null,null);
                state.setCompoundDrawablePadding(a.dp(8));
                state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                EditorPages.add(nearby,state,16);
                return;
            }
            if(sending||!paired.isEmpty())section(nearby,paired.isEmpty()?"Available to pair":"Nearby");
            for(NsdServiceInfo info:visible){
                JSONObject known=paired.get(attr(info,"id"));
                boolean reconnect=known!=null&&known.optString("pin").equals(attr(info,"fp"));
                EditorPages.add(nearby,deviceRow("desktop",attr(info,"name"),info.getHost().getHostAddress(),reconnect?"Reconnect":"Pair",()->{
                    try {
                        SyncTransport client=new SyncTransport(info.getHost().getHostAddress(),info.getPort(),attr(info,"fp"));
                        connect(client,"",attr(info,"id"));
                    } catch(Exception e){error(e);}
                }),8);
            }
        }
    }

    private void manual(String value) {
        MainActivity.InputDialog dialog=a.new InputDialog(value.isEmpty()?"Pair manually":"Connect to Windows","Connect",false);
        LinearLayout form=dialog.body;
        EditorPages.add(form,a.text("Paste a pairing link or enter the address and code shown on your computer.",14,a.SUB,false),0);
        EditText addr = new EditText(a), code = new EditText(a);
        dialog.styleField(addr,a.MINT);dialog.styleField(code,a.MINT);
        addr.setHint("Address or link");addr.setText(value);
        addr.setImeOptions(EditorInfo.IME_ACTION_NEXT|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        code.setHint("Pairing code");
        EditorPages.add(form,addr,12);EditorPages.add(form,code,8);
        dialog.accept.setOnClickListener(v->{
            try {
                String raw = addr.getText().toString().trim();
                boolean link = raw.startsWith("lockon://pair?");
                Uri uri = Uri.parse(link ? raw : "https://" + raw);
                String host = link ? uri.getQueryParameter("host") : uri.getHost();
                int port = link ? Integer.parseInt(uri.getQueryParameter("port")) : uri.getPort();
                String pin = link ? uri.getQueryParameter("fp") : "";
                String pairing = link ? uri.getQueryParameter("code") : code.getText().toString().trim();
                if (host == null || pin == null || (link && pin.length()!=64)
                        || pairing == null || !pairing.matches("[a-zA-Z0-9]{6,8}"))
                    throw new IOException("Enter the address and code shown on the computer.");
                SyncTransport client=new SyncTransport(host,port<0?53340:port,pin);
                dialog.dismiss();
                connect(client,pairing,"");
            } catch (Exception ex) { error(ex); }
        });
        dialog.show();
    }
    private void connect(SyncTransport client,String code,String expected) {
        // A connection started from Send decks should continue with that
        // selection. A desktop invitation always opens the management menu.
        Screen origin=sending?current:null;
        Consumer<JSONObject> connected=peer->{
            if (origin!=null && current==origin && sending) {
                origin.redraw();
                origin.openPeer(peer);
            } else paired(peer);
        };
        run("Connecting","Checking desktop identity…",()->hello(client,expected),h->{
            String hostName=h.optString("deviceName","Desktop"), id=h.optString("deviceId");
            Runnable offerPairing=()->confirm("Pair with " + hostName + "?","Compare the verification number on both devices before accepting on the computer.",
                    "Pair",()->pair(client,code,id,hostName,"",connected),()->{});
            for (JSONObject p:keys.list()) if (id.equals(p.optString("id")) && client.pin().equals(p.optString("pin"))
                    && device.equals(p.optString("device")) && code.isEmpty()) {
                // Only send a saved token after verifying both the pin and ID.
                run("Reconnecting","Checking the saved pairing…",()->{
                    String token=keys.token(p);
                    if (h.has("pairedDeviceId") && !device.equals(call(client,"hello",token,null).optString("pairedDeviceId"))) return false;
                    keys.rememberAddress(p,client);
                    return true;
                },valid->{ if (valid) connected.accept(p); else offerPairing.run(); });
                return;
            }
            offerPairing.run();
        });
    }
    private void pair(SyncTransport client,String code,String id,String name,String inviteId,Consumer<JSONObject> connected) {
        try {
            String nonce=uuid(), number=client.number(nonce);
            JSONObject body=obj("deviceId",device,"deviceName",phone,"protocolVersion",1,"nonce",nonce);
            if (!inviteId.isEmpty()) body.put("inviteId",inviteId);
            else if (!code.isEmpty()) body.put("pairingCode",code);
            run(number,"Confirm the same number on " + name + ". Decline there if it differs.",()-> {
                JSONObject answer=call(client,"pair","",body);
                if (!answer.optBoolean("accepted") || !id.equals(answer.optString("hostDeviceId")))
                    throw new IOException("Pairing declined or expired.");
                return answer.getString("authToken");
            },token->confirm("Did both devices show " + number + "?","Only confirm if the verification numbers matched.",
                    "Numbers matched",()->{
                        JSONObject peer=obj("name",name,"id",id,"host",client.host,"port",client.port,"pin",client.pin(),"device",device);
                        run("Saving pairing","Protecting the connection key…",()->{ keys.pair(peer,token); return peer; },connected);
                    },()->a.show("Pairing discarded","Use Forget on the computer to remove its pending access entry.")));
        } catch (Exception e) { error(e); }
    }
    private void paired(JSONObject p) {
        home();
        String[] choices={"Merge both libraries","Send current deck as a copy","Receive deck copies",
                "Check computer requests","Make phone match computer","Make computer match phone","Forget computer"};
        a.alert(p.optString("name")).setItems(choices,(d,i)->{
            switch (i) {
                case 0: transfer(p,"MERGE",null); break;
                case 1: share(p); break;
                case 2: checkOffers(p,true); break;
                case 3: checkOffers(p,false); break;
                case 4: transfer(p,"GIVE",null); break;
                case 5: transfer(p,"TAKE",null); break;
                case 6: confirm("Forget this computer?","The phone will lose its access key. Use Forget on Windows to revoke the pairing there too.",
                        "Forget",()->{
                            keys.forget(p);
                            if(current!=null){stopDiscovery();current.start();}
                        },()->{}); break;
            }
        }).setNegativeButton("Close",null).show();
    }
    private final class Connection extends SyncMerge {
        final SyncTransport client;
        final String token;
        final JSONObject identity;
        Connection(JSONObject p) throws Exception {
            if (!device.equals(p.getString("device"))) throw new IOException("The phone profile changed. Pair again.");
            client=new SyncTransport(p.getString("host"),p.getInt("port"),p.getString("pin"));
            identity=hello(client,p.getString("id"));
            token=keys.token(p);
        }
        JSONObject get(String path) throws Exception { return call(client,path,token,null); }
        void requireActive(JSONObject offer,boolean shares) throws Exception {
            if (offer==null) return;
            String key=shares?"shareId":"requestId";
            String path=offerPath(shares)+"&"+key+"="+Uri.encode(offer.getString(key));
            // Older desktops ignore the ID filter and may return the next offer.
            SyncTransport.verifyOffer(offer,get(path),shares);
        }
        // Invitations and share answers may legitimately return HTTP 204.
        JSONObject post(String path,JSONObject body) throws Exception { return call(client,path,token,body); }
        String requestRaw(String path,String body) throws Exception {
            String reply=client.request(path,token,body);
            if(reply==null)throw new IOException("Desktop did not return a response.");
            return reply;
        }

        // Called on the network worker after /hello negotiates the protocol.
        // Rust and profile access stay on the activity's serial queue.
        JSONObject localQuery(String op,String arg) throws Exception {
            try {
                return MainActivity.calls.submit(()->{
                    if (!a.storageReady) throw new IOException("Reopen the app to load your decks.");
                    return a.call(op,arg,0);
                }).get();
            } catch (ExecutionException e) {
                if (e.getCause() instanceof IOException) throw (IOException)e.getCause();
                throw e;
            }
        }
    }

    private void transfer(JSONObject peer,String mode,JSONObject offer) {
        Runnable incomplete=()->incomplete(peer,offer,false);
        if (!Arrays.asList("MERGE","GIVE","TAKE").contains(mode)) {
            incomplete.run();
            a.show("Unsupported request","Update the computer and try again.");return;
        }
        boolean merging=mode.equals("MERGE"), taking=mode.equals("GIVE");
        String target=taking ? "phone" : "computer";
        String action=merging ? "Merge" : "Replace on "+target;
        String message=merging ? "Share all deck revisions, including deletion records, with "+peer.optString("name")+". Concurrent edits are kept for review."
                : "Replace the "+target+" library, folders, supported settings and card list with the other device’s data. This can remove decks from view. Back up both devices first.";
        confirm(merging ? "Merge both libraries?" : "Replace data on "+target+"?",message,action,
                ()->a.query(merging?"syncId":taking?"mirrorId":"mirrorState","",0,local->{
                    if (!device.equals(local.optString("deviceId"))) { incomplete.run();a.show("Profile changed","Reopen Sync.");return; }
                    JSONObject settings=merging || taking ? null : a.syncSettings();
                    JSONObject catalog=merging || taking ? null : a.syncCatalog();
                    run("Syncing with "+peer.optString("name"),merging || taking ? "Checking revisions…" : "Confirm replacement on the computer.",
                            ()->exchange(peer,mode,local,settings,catalog,offer),result->{
                                Runnable saved=()->{
                                    if(current!=null&&(merging||taking))current.libraryChanged();
                                    if (offer!=null) answer(peer,offer,false,SAVED);
                                    else a.show("Sync complete",result.optString("summary"));
                                };
                                String payload=result.optString("payload");
                                if (merging && !payload.isEmpty()) a.execute("merge",payload,0,saved,null,null,incomplete);
                                else if (taking) a.execute("mirror",payload,0,saved,result.optJSONObject("settings"),result.optJSONObject("catalog"),incomplete);
                                else saved.run();
                            },ex->{incomplete.run();error(ex);});
                },reason->{incomplete.run();a.show("Sync stopped",reason);}),
                ()->{if(offer!=null)answer(peer,offer,false,DECLINED);});
    }
    private JSONObject exchange(JSONObject peer,String mode,JSONObject local,JSONObject settings,JSONObject catalog,JSONObject offer) throws Exception {
        Connection c=new Connection(peer);
        if ("MERGE".equals(mode)) {
            c.requireActive(offer,false);
            return c.merge(c.identity,local);
        }
        if (!c.identity.optBoolean("mirrors")) throw new IOException("This desktop cannot match devices.");
        String rawState=c.requestRaw("mirror/state",null);
        JSONObject remote=new JSONObject(rawState);
        if (!peer.getString("id").equals(remote.getString("deviceId")) || remote.getInt("dataFormatVersion")!=3)
            throw new IOException("Desktop identity or data version changed.");
        if ("GIVE".equals(mode)) {
            SyncMerge.Pulled incoming=c.pull(Collections.emptySet());
            JSONObject file=c.get("mirror/catalog").getJSONObject("file");
            if (!remote.getString("catalog").equals(SyncMerge.catalogKey(file)))
                throw new IOException("Desktop catalog changed. Try again.");
            JSONObject check=c.get("mirror/state");
            // Reading a revision freezes its autosave and can increment SQLite's generation.
            remote.remove("mirrorGeneration");
            check.remove("mirrorGeneration");
            if (!remote.toString().equals(check.toString()))
                throw new IOException("The computer changed during transfer. Try again.");
            // Encode on the network worker, passing the catalog separately to
            // Android storage instead of duplicating it in the Rust request.
            String payload=SyncMerge.incomingMirror(rawState,incoming,local.getInt("count"));
            c.requireActive(offer,false);
            return obj("payload",payload,
                    "settings",remote.getJSONObject("settings"),"catalog",file,"summary","Phone now matches the computer.");
        }
        if (catalog==null || settings==null) throw new IOException("Open a catalog first.");
        // A separate push would mutate the desktop even if its user declined.
        if (!c.identity.optBoolean("atomicMirror") || !remote.has("mirrorGeneration"))
            throw new IOException("Update Windows Lock On to transfer history with desktop approval.");
        String payload=SyncMerge.outgoingMirror(local,settings,phone,catalog,remote.getLong("mirrorGeneration"),
                offer==null ? null : offer.getString("requestId"));
        JSONObject summary=new JSONObject(c.requestRaw("mirror",payload));
        return obj("summary","Computer updated. "+summary.getInt("added")+" added, "+summary.getInt("updated")+" updated, "+summary.getInt("removed")+" removed.");
    }
    private void share(JSONObject peer) {
        a.query("shareCopy","",0,snapshot->confirmCopies(peer,new JSONArray().put(snapshot)));
    }
    private void confirmCopies(JSONObject peer,JSONArray copies) {
        if(copies==null || copies.length()<1 || copies.length()>50 || copies.optJSONObject(0)==null) {
            a.show("Cannot send decks","Choose between 1 and 50 decks.");
            return;
        }
        String amount=copies.length()==1?copies.optJSONObject(0).optString("name"):copies.length()+" decks";
        confirm("Send deck copies?",
                "Send "+amount+" and notes to "+peer.optString("name")+"? Your folders and match history stay on this phone.",
                "Send",()->run("Sending decks","Accept the copies on the computer.",()->{
                    JSONObject body=obj("senderId",device,"senderName",phone,"dataFormatVersion",3,"decks",copies);
                    return new Connection(peer).post("share",body).optBoolean("accepted");
                },ok->a.show(ok?"Decks sent":"Decks declined",ok?"Copies were saved on the computer.":"No copies were saved.")),()->{});
    }
    private String offerPath(boolean shares) {
        return (shares?"shares":"mirror/requests")+"?device="+Uri.encode(device);
    }
    private void checkOffers(JSONObject peer,boolean shares) {
        run("Waiting for "+peer.optString("name"),shares ? "Choose Send on the computer within 24 seconds." : "Request Merge, Take or Give on the computer within 24 seconds.",
                ()->new Connection(peer).get(offerPath(shares)),offer->{
                    if (offer==null) { a.show("No request","Try again when the computer is ready."); return; }
                    if (!peer.optString("id").equals(offer.optString(shares?"senderId":"hostDeviceId"))) {
                        a.show("Rejected request","The sender does not match this pairing.");return;
                    }
                    if (!shares) { transfer(peer,offer.optString("mode"),offer); return; }
                    JSONArray decks=offer.optJSONArray("decks");
                    if (decks==null || decks.length()<1 || decks.length()>50 || offer.optInt("dataFormatVersion")!=3) {
                        incomplete(peer,offer,true);
                        a.show("Unsupported deck data","Check the sending app version.");return;
                    }
                    confirm(decks.length()==1?"Save a deck copy?":"Save "+decks.length()+" deck copies?","Existing decks will remain unchanged.","Save copies",
                            ()->receiveCopies(peer,offer,decks),
                            ()->answer(peer,offer,true,DECLINED));
                });
    }
    private void receiveCopies(JSONObject peer,JSONObject offer,JSONArray decks) {
        run("Receiving decks","Checking the request with the computer…",()->{
            new Connection(peer).requireActive(offer,true);
            JSONArray copies=new JSONArray();
            for(int i=0;i<decks.length();i++) copies.put(obj("deckId",uuid(),"snapshot",decks.opt(i)));
            return obj("format","lock-on-backup","formatVersion",1,"exportedAt",System.currentTimeMillis(),"decks",copies).toString();
        },backup->a.execute("receiveCopies",backup,0,()->{
            if(current!=null)current.libraryChanged();
            answer(peer,offer,true,SAVED);
        },null,null,()->incomplete(peer,offer,true)),ex->{incomplete(peer,offer,true);error(ex);});
    }
    private void reply(JSONObject peer,JSONObject offer,boolean shares,SyncTransport.Outcome outcome) throws Exception {
        JSONObject response=SyncTransport.answer(device,offer,shares,outcome);
        new Connection(peer).post(shares?"shares/answer":"mirror/requests/answer",response);
    }
    // Release a failed offer promptly. Preserve the original error if the
    // computer is unreachable or the request has already expired.
    private void incomplete(JSONObject peer,JSONObject offer,boolean shares) {
        if (closed || offer==null) return;
        network.execute(()->{
            try { reply(peer,offer,shares,INCOMPLETE); } catch (Exception ignored) { }
        });
    }
    private void answer(JSONObject peer,JSONObject offer,boolean shares,SyncTransport.Outcome outcome) {
        run("Replying","Confirming the result with the computer…",()->{
            reply(peer,offer,shares,outcome);
            return outcome==SAVED;
        },ok->a.show(ok?"Transfer complete":"Declined",ok?"Changes saved.":"No changes were applied."),
            ex->a.show("Couldn’t confirm with the computer",outcome==SAVED
                    ? "Changes were saved. Check both devices before retrying."
                    : "You declined the transfer. The computer may still be waiting."));
    }
    private void stopDiscovery() {
        for (InvitationWatch watch:watching.values()) watch.cancel();
        watching.clear();
        if (discovery==null) return;
        NsdManager.DiscoveryListener previous=discovery;
        discovery=null;
        try { nsd.stopServiceDiscovery(previous); } catch(RuntimeException ignored) { }
    }
    @SuppressWarnings("deprecation")
    private void discover(Screen page) {
        stopDiscovery();
        List<NsdServiceInfo> devices=page.devices;
        Queue<NsdServiceInfo> pending=new ArrayDeque<>();
        discovery=new NsdManager.DiscoveryListener() {
            boolean busy;
            void next() {
                if (busy || pending.isEmpty() || discovery!=this || closed) return;
                busy=true;
                NsdManager.DiscoveryListener source=this;
                try {
                    nsd.resolveService(pending.remove(),new NsdManager.ResolveListener(){
                        public void onResolveFailed(NsdServiceInfo info,int code) {
                            a.runOnUiThread(()->{busy=false;next();});
                        }
                        public void onServiceResolved(NsdServiceInfo info) {
                            a.runOnUiThread(()->{
                                if (discovery!=source || closed) return;
                                busy=false;
                                if ("desktop".equals(attr(info,"role")) && "3".equals(attr(info,"df"))
                                        && info.getHost()!=null && !attr(info,"id").isEmpty()) {
                                    for (NsdServiceInfo old:devices) if (attr(info,"id").equals(attr(old,"id"))) {next();return;}
                                    devices.add(info);
                                    page.updateNearby();
                                    watchInvitations(page,info);
                                }
                                next();
                            });
                        }
                    });
                } catch(RuntimeException ex) { busy=false;page.status=UNAVAILABLE;page.updateNearby(); }
            }
            public void onDiscoveryStarted(String type) { }
            public void onDiscoveryStopped(String type) { }
            public void onStartDiscoveryFailed(String type,int code) {
                a.runOnUiThread(()->{if(discovery==this){page.status=UNAVAILABLE;page.updateNearby();}});
            }
            public void onStopDiscoveryFailed(String type,int code) {}
            public void onServiceFound(NsdServiceInfo info) {
                a.runOnUiThread(()->{if(discovery==this && pending.size()<48){pending.add(info);next();}});
            }
            public void onServiceLost(NsdServiceInfo info) {
                a.runOnUiThread(()->{
                    if (discovery!=this) return;
                    for (int i=devices.size()-1;i>=0;i--) if (devices.get(i).getServiceName().equals(info.getServiceName())) {
                        InvitationWatch watch=watching.remove(attr(devices.remove(i),"id"));
                        if (watch!=null) watch.cancel();
                    }
                    page.updateNearby();
                });
            }
        };
        try { nsd.discoverServices(SERVICE,NsdManager.PROTOCOL_DNS_SD,discovery); }
        catch (RuntimeException ex) { stopDiscovery(); page.status=UNAVAILABLE;page.updateNearby(); }
    }
    // Only show invitations for a live, foreground Sync screen. Discovery metadata
    // is a hint. Check the pinned endpoint and device ID before asking the user.
    @SuppressWarnings("deprecation")
    private void watchInvitations(Screen page,NsdServiceInfo info) {
        String hostId=attr(info,"id"), pin=attr(info,"fp"), phoneId=device;
        if (watching.size()>=12 || !SyncTransport.canWatch(phoneId,hostId,pin,keys.list())) return;
        try {
            SyncTransport client=new SyncTransport(info.getHost().getHostAddress(),info.getPort(),pin);
            InvitationWatch watch=new InvitationWatch(page,client,hostId);
            watching.put(hostId,watch);
            watch.task=invitations.scheduleWithFixedDelay(watch,0,2,TimeUnit.SECONDS);
        } catch (IOException invalid) {
            // Ignore malformed announcements. Address entry is still available.
        }
    }
    private final class InvitationWatch implements Runnable {
        final Screen page;
        final SyncTransport client;
        final String hostId, phoneId=device, last, path;
        ScheduledFuture<?> task;
        String name;
        InvitationWatch(Screen page,SyncTransport client,String hostId) {
            this.page=page;
            this.client=client;
            this.hostId=hostId;
            last=answered.getOrDefault(hostId,"");
            path="invites?device="+Uri.encode(phoneId)+"&answered="+Uri.encode(last);
        }
        void cancel() {
            task.cancel(true);
            client.disconnectPending(network);
        }
        @Override public void run() {
            try {
                // Revalidate after a failed request. Successful long polls keep the
                // pinned endpoint, so they do not need another /hello every 24 s.
                if (name==null) name=hello(client,hostId).optString("deviceName","Desktop");
                if (Thread.currentThread().isInterrupted()) return;
                String text=client.request(path,"",null);
                if (text==null || Thread.currentThread().isInterrupted()) return;
                JSONObject offer=SyncTransport.reply(path,text);
                String id=offer.optString("inviteId");
                if (id.isEmpty() || id.length()>128 || last.equals(id) || !hostId.equals(offer.optString("hostDeviceId"))) return;
                String hostName=name;
                a.runOnUiThread(()->{
                    if (!foreground || closed || a.isFinishing() || !a.hasWindowFocus() || current!=page || !page.root.isAttachedToWindow() || !"SYNC".equals(a.currentPage())
                            || watching.get(hostId)!=this || !phoneId.equals(device) || id.equals(answered.get(hostId))) return;
                    answered.put(hostId,id);
                    stopDiscovery();
                    confirm("Pair with "+hostName+"?", "Compare the verification number on both devices before accepting on the computer.",
                            "Pair",()->{ pair(client,"",hostId,hostName,id,SyncTools.this::paired);page.start(); },()->{
                                network.execute(()->{
                                    try { call(client,"invites/decline","",obj("deviceId",phoneId,"inviteId",id)); }
                                    catch(Exception ignored) { /* Older hosts let the invitation expire. */ }
                                });
                                page.start();
                            });
                });
            } catch (Exception unavailable) {
                name=null;
            }
        }
    }
    private static String attr(NsdServiceInfo info,String key) {
        byte[] value=info.getAttributes().get(key);
        return value==null ? "" : new String(value,StandardCharsets.UTF_8);
    }
}
