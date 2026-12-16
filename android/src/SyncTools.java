package app.lockon.rustlab;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.net.nsd.*;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.*;

/** Phone side of the Windows v1 local sync protocol. All library mutations
 * are handed back to the activity's serial Rust queue and saved before ACK. */
final class SyncTools {
    private static final int SCAN = 5601;
    private static final String SERVICE = "_lockon._tcp.";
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
        field.setText(name(a));field.setSingleLine();field.selectAll();
        LinearLayout form=EditorPages.column(a);
        form.setPadding(a.dp(20),0,a.dp(20),0);form.addView(field,-1,-2);
        AlertDialog dialog=a.alert("Device name").setView(form)
            .setPositiveButton("Save",null).setNegativeButton("Cancel",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String value=field.getText().toString().trim();
            if(value.isEmpty()||value.codePointCount(0,value.length())>60) {
                field.setError("Enter a name of up to 60 characters.");return;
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
                    error(ex);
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
    private static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i=0;i<kv.length;i+=2) o.put((String)kv[i],kv[i+1]); }
        catch (JSONException e) { throw new IllegalArgumentException(e); }
        return o;
    }
    private static String uuid() { return UUID.randomUUID().toString(); }
    private static JSONObject call(SyncTransport client,String path,String token,JSONObject body) throws Exception {
        String text = client.request(path,token,body==null ? null : body.toString());
        if (text == null) {
            if (path.endsWith("/answer") || path.startsWith("shares?")
                    || path.startsWith("mirror/requests?")) return null;
            throw new IOException("Desktop did not return a response.");
        }
        return new JSONObject(text);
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
            a.show("No QR scanner","Choose a nearby computer or enter its address and pairing code.");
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
        final ScrollView scroll=new ScrollView(a);
        final List<NsdServiceInfo> devices=new ArrayList<>();
        final LinkedHashSet<String> chosen=new LinkedHashSet<>();
        JSONArray rows;
        String status="Looking for nearby computers…";
        boolean loading,loadFailed;

        final SettingsPanel.Segments tabs;

        Screen() {
            int inset=Math.max(0,(a.getResources().getDisplayMetrics().widthPixels-a.dp(760))/2);
            root.setPadding(inset,0,inset,0);
            LinearLayout header=a.box(false);
            header.setPadding(a.dp(16),a.dp(8),a.dp(12),a.dp(4));
            TextView title=a.heading("Sync",26);
            title.setMinHeight(a.dp(44));
            if(Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);
            header.addView(title,a.flex());
            header.addView(a.iconButton("info","Troubleshoot",v->a.show("Troubleshoot",
                "Some guest networks block connections between devices. Check the computer’s private network firewall settings. You can also enter its address from Devices.")),
                a.dp(44),a.dp(44));
            root.addView(header,a.F,a.W);
            tabs=new SettingsPanel.Segments(a,"Sync",new String[]{"Devices","Send decks"},
                ()->sending?1:0,index->selectTab(index==1),true);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.F,a.W);
            lp.setMargins(a.dp(16),a.dp(4),a.dp(16),a.dp(4));
            root.addView(tabs,lp);
            scroll.setScrollBarSize(a.dp(3));
            scroll.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
            content.setPadding(a.dp(16),a.dp(10),a.dp(16),a.dp(28));
            scroll.addView(content,a.F,a.W);
            root.addView(scroll,new LinearLayout.LayoutParams(a.F,0,1));
            root.addOnAttachStateChangeListener(this);
        }
        void selectTab(boolean send){
            sending=send;
            redraw();
            scroll.scrollTo(0,0);
            a.arrive(scroll,sending?8:-8);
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
            status=nsd==null?"Discovery unavailable. Enter the computer address.":"Looking for nearby computers…";
            redraw();
            if(nsd!=null)discover(this);
        }
        ImageView badge(String symbol,int surface){
            ImageView icon=new ImageView(a);
            icon.setImageDrawable(a.icon(symbol,a.MINT));
            icon.setBackground(a.pill(surface,24));
            int p=a.dp(9);
            icon.setPadding(p,p,p,p);
            return icon;
        }
        LinearLayout deviceRow(String symbol,String name,String detail,String action,Runnable tap){
            boolean local=symbol.equals("phone");
            LinearLayout row=a.box(false),copy=EditorPages.column(a);
            row.setPadding(a.dp(14),a.dp(13),a.dp(16),a.dp(13));
            row.setMinimumHeight(a.dp(68));
            row.setBackground(a.pill(a.PANEL,16));
            row.addView(badge(symbol,a.BLUE),a.dp(40),a.dp(40));
            copy.setPadding(a.dp(12),0,a.dp(8),0);
            if(local)EditorPages.add(copy,a.text(detail,13,a.SUB,false),0);
            EditorPages.add(copy,a.text(name,15,a.INK,true),3);
            if(!local&&!detail.isEmpty())EditorPages.add(copy,a.text(detail,13,a.SUB,false),3);
            row.addView(copy,a.flex());
            TextView link=a.text(action,14,a.MINT,true);
            link.setMaxWidth((a.getResources().getDisplayMetrics().widthPixels-a.dp(100))/2);
            if(action.isEmpty())link.setCompoundDrawablesRelative(null,null,a.inlineIcon(local?"edit":"chev",local?a.MINT:a.SUB),null);
            row.addView(link);
            row.setContentDescription(name+", "+detail+", "+(local?"Rename":action.isEmpty()?"Manage":action));
            row.setFocusable(true);
            row.setOnClickListener(v->tap.run());a.interactive(row,16);
            return row;
        }
        void section(LinearLayout parent,String text){
            TextView title=a.heading(text,17);
            if(Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);
            EditorPages.add(parent,title,20);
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
                        sending?"Send":"",()->{
                            if(!sending)paired(p);
                            else if(chosen.isEmpty())chooseDecks(p);
                            else sendChosen(p);
                        }),8);
                }
            }
            EditorPages.add(content,nearby,20);
            updateNearby();
            if(!sending){
                EditorPages.add(content,a.primary("Scan QR code",v->scan()),16);
                EditorPages.add(content,a.button("Enter address or pairing link",v->manual("")),8);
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
                    if(current==this&&sending){redraw();a.notice(message);}
                });
            }
            if(loadFailed){
                section(content,"Couldn’t load your decks");
                EditorPages.add(content,a.button("Try again",v->{rows=null;redraw();}),12);
                return;
            }
            boolean empty=rows!=null&&rows.length()==0;
            String title=empty?"No saved decks":chosen.isEmpty()?"Send a copy":
                chosen.size()==1?"1 deck selected":chosen.size()+" decks selected";
            section(content,title);
            String message=empty?"Create or import a deck in Decks to send it to your computer.":
                "Copies include cards, notes and tags. Folders and match logs stay on this device.";
            EditorPages.add(content,a.text(message,14,a.SUB,false),6);
            if(empty)return;
            if(rows==null){
                EditorPages.add(content,a.text("Loading decks…",14,a.SUB,false),12);
            }else{
                TextView choose=chosen.isEmpty()?a.primary("Choose decks",v->chooseDecks(null)):
                    a.button("Change selection",v->chooseDecks(null));
                EditorPages.add(content,choose,12);
            }
        }
        void chooseDecks(JSONObject peer){
            if(rows==null||rows.length()==0){a.notice("Create a deck first.");return;}
            LinkedHashSet<String> draft=new LinkedHashSet<>(chosen);
            LinearLayout form=EditorPages.column(a),list=EditorPages.column(a);
            form.setPadding(a.dp(18),0,a.dp(18),0);
            EditText field=new EditText(a);field.setSingleLine();
            a.searchHint(field,"Search decks and folders","Search decks");
            form.addView(field,-1,-2);
            LinearLayout controls=a.box(false);
            TextView count=a.text("",13,a.SUB,true);
            controls.addView(count,a.flex());
            TextView all=a.button("All",null),clear=a.button("Clear",null);
            controls.addView(all);controls.addView(clear);
            form.addView(controls,-1,-2);
            ScrollView choices=new ScrollView(a);choices.addView(list,-1,-2);
            form.addView(choices,new LinearLayout.LayoutParams(-1,0,1));
            AlertDialog dialog=a.alert(peer==null?"Choose decks":"Send to "+peer.optString("name"))
                .setView(form).setPositiveButton(peer==null?"Done":"Continue",null)
                .setNegativeButton("Cancel",null).create();
            Runnable selection=()->{
                count.setText(draft.size()+" of 50");
                count.setTextColor(draft.size()>50?a.DANGER:a.SUB);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(draft.size()<=50&&(peer==null||!draft.isEmpty()));
            };
            Runnable refresh=()->{
                list.removeAllViews();
                String query=field.getText().toString().trim().toLowerCase(Locale.ROOT);
                Map<String,List<JSONObject>> groups=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                for(int i=0;i<rows.length();i++){
                    JSONObject deck=rows.optJSONObject(i);
                    String folder=deck.isNull("folder")?"":deck.optString("folder");
                    if((folder+" "+deck.optString("name")).toLowerCase(Locale.ROOT).contains(query))
                        groups.computeIfAbsent(folder,k->new ArrayList<>()).add(deck);
                }
                for(Map.Entry<String,List<JSONObject>> group:groups.entrySet()){
                    List<JSONObject> decks=group.getValue();
                    CheckBox folder=check(group.getKey().isEmpty()?"No folder":group.getKey(),true);
                    boolean checked=true;
                    for(JSONObject deck:decks)checked&=draft.contains(deck.optString("id"));
                    folder.setChecked(checked);list.addView(folder,-1,-2);
                    List<CheckBox> boxes=new ArrayList<>();
                    for(JSONObject deck:decks){
                        String id=deck.optString("id");
                        CheckBox tick=check(deck.optString("name")+"   ·   "+deck.optInt("main"),false);
                        tick.setChecked(draft.contains(id));boxes.add(tick);
                        tick.setOnClickListener(v->{
                            if(tick.isChecked())draft.add(id);else draft.remove(id);
                            boolean full=true;
                            for(CheckBox item:boxes)full&=item.isChecked();
                            folder.setChecked(full);
                            selection.run();
                        });
                        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMarginStart(a.dp(14));
                        list.addView(tick,lp);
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
                if(groups.isEmpty())EditorPages.add(list,a.text("No decks match.",14,a.SUB,false),0);
                all.setOnClickListener(v->{
                    for(List<JSONObject> group:groups.values())for(JSONObject deck:group)draft.add(deck.optString("id"));
                    for(int i=0;i<list.getChildCount();i++)if(list.getChildAt(i) instanceof CheckBox)((CheckBox)list.getChildAt(i)).setChecked(true);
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
            dialog.getWindow().setLayout(-1,(int)(a.getResources().getDisplayMetrics().heightPixels*.82f));
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                chosen.clear();chosen.addAll(draft);
                dialog.dismiss();redraw();
                if(peer!=null)sendChosen(peer);
            });
            refresh.run();
        }
        CheckBox check(String text,boolean group){
            CheckBox b=new CheckBox(a);b.setText(text);b.setTextSize((group?15:14)*a.fontScale);
            b.setTextColor(group?a.MINT:a.INK);b.setMinHeight(a.dp(46));
            b.setButtonTintList(android.content.res.ColorStateList.valueOf(a.MINT));
            return b;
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
                boolean first=paired.isEmpty();
                if(first){
                    LinearLayout illustration=a.box(false);
                    illustration.setGravity(Gravity.CENTER);
                    illustration.setPadding(0,a.dp(6),0,a.dp(6));
                    illustration.addView(badge("phone",a.BLUE),a.dp(46),a.dp(46));
                    ImageView wifi=new ImageView(a);
                    wifi.setImageDrawable(a.icon("wifi",a.SUB));
                    illustration.addView(wifi,a.dp(52),a.dp(20));
                    illustration.addView(badge("desktop",a.BLUE),a.dp(46),a.dp(46));
                    EditorPages.add(nearby,illustration,0);
                    TextView title=a.heading("Connect a computer",18);
                    title.setGravity(Gravity.CENTER);
                    EditorPages.add(nearby,title,10);
                    TextView hint=a.text(sending?"Pair your computer in Devices, then send your selected decks.":
                        "Open Lock On on your computer and connect both devices to the same Wi-Fi.",14,a.SUB,false);
                    hint.setGravity(Gravity.CENTER);
                    hint.setPadding(a.dp(10),0,a.dp(10),0);
                    EditorPages.add(nearby,hint,6);
                }
                TextView state=a.text(status,14,first?a.MINT:a.SUB,false);
                state.setGravity(Gravity.CENTER);
                state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                EditorPages.add(nearby,state,14);
                return;
            }
            section(nearby,paired.isEmpty()?"Available to pair":"Nearby");
            for(NsdServiceInfo info:visible){
                JSONObject known=paired.get(attr(info,"id"));
                boolean reconnect=known!=null&&known.optString("pin").equals(attr(info,"fp"));
                EditorPages.add(nearby,deviceRow("desktop",attr(info,"name"),info.getHost().getHostAddress(),reconnect?"Reconnect":"Pair",()->{
                    try {
                        SyncTransport client=new SyncTransport(info.getHost().getHostAddress(),info.getPort(),attr(info,"fp"));
                        connect(client,"",attr(info,"id"));
                    } catch(Exception e){error(e);}
                }),6);
            }
        }
    }

    private void manual(String value) {
        LinearLayout form = a.box(true);
        form.setPadding(a.dp(20),a.dp(8),a.dp(20),0);
        EditText addr = new EditText(a), code = new EditText(a);
        addr.setHint("192.168.1.5:53340 or pairing link");
        addr.setSingleLine(); addr.setText(value);
        code.setHint("Pairing code for manual address"); code.setSingleLine();
        form.addView(addr); form.addView(code);
        a.alert("Connect to Windows").setView(form)
                .setPositiveButton("Connect",(d,i)-> {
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
                        connect(new SyncTransport(host,port<0?53340:port,pin),pairing,"");
                    } catch (Exception ex) { error(ex); }
                }).setNegativeButton("Cancel",null).show();
    }
    private void connect(SyncTransport client,String code,String expected) {
        run("Connecting","Checking desktop identity…",()->hello(client,expected),h->{
            String hostName=h.optString("deviceName","Desktop"), id=h.optString("deviceId");
            for (JSONObject p:keys.list()) if (id.equals(p.optString("id")) && client.pin().equals(p.optString("pin"))
                    && device.equals(p.optString("device")) && code.isEmpty()) {
                // A changed IP is safe only after verifying the pinned certificate and device ID.
                try { keys.rememberAddress(p,client); } catch(JSONException e) { error(e); return; }
                paired(p);
                return;
            }
            confirm("Pair with " + hostName + "?","Compare the verification number on both devices before accepting on the computer.",
                    "Pair",()->pair(client,code,id,hostName,""),()->{});
        });
    }
    private void pair(SyncTransport client,String code,String id,String name,String inviteId) {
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
                        run("Saving pairing","Protecting the connection key…",()->{ keys.pair(peer,token); return peer; },this::paired);
                    },()->a.show("Pairing discarded","Use Forget on the computer to remove its pending access entry.")));
        } catch (Exception e) { error(e); }
    }
    private void paired(JSONObject p) {
        InvitationWatch watch=watching.remove(p.optString("id"));
        if(watch!=null)watch.cancel();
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
    private final class Connection {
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
        JSONObject post(String path,JSONObject body) throws Exception { return call(client,path,token,body); }

        // Replay immutable history on a manual sync. ID-based deduplication on both
        // sides makes an interrupted exchange safe without a separate cursor file.
        int push(JSONArray rows) throws Exception {
            int sent=0;
            for (int offset=0;offset<rows.length();) {
                JSONArray page=new JSONArray();
                int bytes=0;
                while (offset<rows.length() && page.length()<200) {
                    JSONObject revision=rows.getJSONObject(offset);
                    int n=revision.toString().getBytes(StandardCharsets.UTF_8).length;
                    if (bytes+n>4*1024*1024 && page.length()>0) break;
                    page.put(revision); bytes+=n; offset++;
                }
                String batch=uuid();
                JSONObject ack=post("sync/push",obj("batchId",batch,"revisions",page));
                if (!batch.equals(ack.getString("batchId")) || ack.getInt("received")+ack.getInt("alreadyKnown")!=page.length())
                    throw new IOException("Desktop did not confirm the revision batch.");
                sent+=ack.getInt("received");
            }
            return sent;
        }
        JSONArray pull(Map<String,JSONObject> known) throws Exception {
            JSONArray rows=new JSONArray();
            int bytes=0;
            long cursor=0;
            for (;;) {
                JSONObject page=get("sync/pull?after="+cursor+"&limit=200");
                long next=page.getLong("nextCursor");
                JSONArray batch=page.getJSONArray("revisions");
                boolean more=page.getBoolean("hasMore");
                if (batch.length()>200 || next<cursor || (more && batch.length()==0) || (next==cursor && batch.length()>0))
                    throw new IOException("Desktop returned an invalid cursor.");
                for(int i=0;i<batch.length();i++) {
                    JSONObject revision=batch.getJSONObject(i);
                    // Skip only byte-identical replays. Same-ID differences still go
                    // to Rust for structural comparison and collision detection.
                    JSONObject prior=known.get(revision.getString("revisionId"));
                    String text=revision.toString();
                    if (prior!=null && text.equals(prior.toString())) continue;
                    bytes+=text.getBytes(StandardCharsets.UTF_8).length;
                    if (bytes>32*1024*1024) throw new IOException("Incoming history exceeds the phone library limit.");
                    rows.put(revision);
                }
                if (!more) return rows;
                cursor=next;
            }
        }
    }

    private void transfer(JSONObject peer,String mode,JSONObject offer) {
        if (!Arrays.asList("MERGE","GIVE","TAKE").contains(mode)) { a.show("Unsupported request","Update the computer and try again.");return; }
        boolean merging=mode.equals("MERGE"), taking=mode.equals("GIVE");
        String target=taking ? "phone" : "computer";
        String action=merging ? "Merge" : "Replace on "+target;
        String message=merging ? "Share all deck revisions, including deletion records, with "+peer.optString("name")+". Concurrent edits are kept for review."
                : "Replace the "+target+" library, folders, supported settings and card list with the other device’s data. This can remove decks from view. Back up both devices first.";
        confirm(merging ? "Merge both libraries?" : "Replace data on "+target+"?",message,action,
                ()->a.query("syncState","",0,local->{
                    if (!device.equals(local.optString("deviceId"))) { a.show("Profile changed","Reopen Sync.");return; }
                    JSONObject settings=merging || taking ? null : a.syncSettings();
                    JSONObject catalog=merging || taking ? null : a.syncCatalog();
                    run("Syncing with "+peer.optString("name"),merging || taking ? "Checking revisions…" : "Confirm replacement on the computer.",
                            ()->exchange(peer,mode,local,settings,catalog,offer),result->{
                                Runnable saved=()->{
                                    if(current!=null&&(merging||taking))current.libraryChanged();
                                    if (offer!=null) answer(peer,offer,false,true);
                                    else a.show("Sync complete",result.optString("summary"));
                                };
                                String payload=result.optString("payload");
                                if (merging && !payload.isEmpty()) a.apply("merge",payload,0,saved);
                                else if (taking) a.applyMirror(payload,result.optJSONObject("settings"),result.optJSONObject("catalog"),saved);
                                else saved.run();
                            });
                }),()->{if(offer!=null)answer(peer,offer,false,false);});
    }
    private JSONObject exchange(JSONObject peer,String mode,JSONObject local,JSONObject settings,JSONObject catalog,JSONObject offer) throws Exception {
        Connection c=new Connection(peer);
        JSONArray outbound=local.getJSONArray("revisions");
        if ("MERGE".equals(mode)) {
            int sent=c.push(outbound);
            Map<String,JSONObject> known=new HashMap<>();
            for(int i=0;i<outbound.length();i++) {
                JSONObject row=outbound.getJSONObject(i);
                known.put(row.getString("revisionId"),row);
            }
            JSONArray incoming=c.pull(known);
            int received=0;
            for(int i=0;i<incoming.length();i++) if(!known.containsKey(incoming.getJSONObject(i).getString("revisionId"))) received++;
            String payload=incoming.length()==0 ? "" : obj("revisions",incoming).toString();
            return obj("payload",payload,"summary",sent+" new revisions sent, "+received+" received. Check the library for conflicts.");
        }
        if (!c.identity.optBoolean("mirrors")) throw new IOException("This desktop cannot match devices.");
        JSONObject remote=c.get("mirror/state");
        if (!peer.getString("id").equals(remote.getString("deviceId")) || remote.getInt("dataFormatVersion")!=3)
            throw new IOException("Desktop identity or data version changed.");
        if ("GIVE".equals(mode)) {
            JSONArray incoming=c.pull(Collections.emptyMap());
            JSONObject file=c.get("mirror/catalog").getJSONObject("file");
            if (!remote.getString("catalog").equals(file.getString("catalogId")+"@"+file.getInt("version")))
                throw new IOException("Desktop catalog changed. Try again.");
            JSONObject check=c.get("mirror/state");
            // Reading a revision freezes its autosave and can increment SQLite's generation.
            remote.remove("mirrorGeneration");
            check.remove("mirrorGeneration");
            if (!remote.toString().equals(check.toString()))
                throw new IOException("The computer changed during transfer. Try again.");
            // Encode on the network worker, passing the catalog separately to
            // Android storage instead of duplicating it in the Rust request.
            String payload=obj("revisions",incoming,"state",remote,"expectedRevisions",outbound.length()).toString();
            return obj("payload",payload,
                    "settings",remote.getJSONObject("settings"),"catalog",file,"summary","Phone now matches the computer.");
        }
        if (catalog==null || settings==null) throw new IOException("Open a catalog first.");
        JSONArray decks=local.getJSONArray("decks");
        for(int i=0;i<decks.length();i++) if (decks.getJSONObject(i).getJSONArray("heads").length()!=1)
            throw new IOException("Resolve conflicting versions on your phone before replacing the desktop.");
        local.remove("revisions");
        local.put("settings",settings).put("deviceName",phone).put("catalog",catalog.getString("catalogId")+"@"+catalog.getInt("version"));
        // A separate push would mutate the desktop even if its user declined.
        if (!c.identity.optBoolean("atomicMirror") || !remote.has("mirrorGeneration"))
            throw new IOException("Update Windows Lock On to transfer history with desktop approval.");
        JSONObject payload=obj("state",local,"catalog",obj("file",catalog,"origin","FILE"),
                "revisions",outbound,"expectedGeneration",remote.getLong("mirrorGeneration"));
        if (offer!=null) payload.put("requestId",offer.getString("requestId"));
        JSONObject summary=c.post("mirror",payload);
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
    private void checkOffers(JSONObject peer,boolean shares) {
        run("Waiting for "+peer.optString("name"),shares ? "Choose Send on the computer within 24 seconds." : "Request Merge, Take or Give on the computer within 24 seconds.",
                ()->new Connection(peer).get((shares?"shares":"mirror/requests")+"?device="+Uri.encode(device)),offer->{
                    if (offer==null) { a.show("No request","Try again when the computer is ready."); return; }
                    if (!peer.optString("id").equals(offer.optString(shares?"senderId":"hostDeviceId"))) {
                        a.show("Rejected request","The sender does not match this pairing.");return;
                    }
                    if (!shares) { transfer(peer,offer.optString("mode"),offer); return; }
                    JSONArray decks=offer.optJSONArray("decks");
                    if (decks==null || decks.length()<1 || decks.length()>50 || offer.optInt("dataFormatVersion")!=3) {
                        a.show("Unsupported deck data","Check the sending app version.");return;
                    }
                    JSONArray copies=new JSONArray();
                    for(int i=0;i<decks.length();i++) copies.put(obj("deckId",uuid(),"snapshot",decks.opt(i)));
                    JSONObject backup=obj("format","lock-on-backup","formatVersion",1,"exportedAt",System.currentTimeMillis(),"decks",copies);
                    confirm(decks.length()==1?"Save a deck copy?":"Save "+decks.length()+" deck copies?","Existing decks will remain unchanged.","Save copies",
                            ()->a.apply("receiveCopies",backup.toString(),0,()->{
                                if(current!=null)current.libraryChanged();
                                answer(peer,offer,true,true);
                            }),
                            ()->answer(peer,offer,true,false));
                });
    }
    private void answer(JSONObject peer,JSONObject offer,boolean shares,boolean done) {
        run("Replying","Confirming the result with the computer…",()->{
            JSONObject response=shares ? obj("deviceId",device,"shareId",offer.getString("shareId"),"response",obj("accepted",done,"saved",done?offer.getJSONArray("decks").length():0))
                    : obj("deviceId",device,"requestId",offer.getString("requestId"),"done",done);
            new Connection(peer).post(shares?"shares/answer":"mirror/requests/answer",response);
            return done;
        },ok->a.show(ok?"Transfer complete":"Declined",ok?"Changes saved.":"No changes were applied."));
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
                } catch(RuntimeException ex) { busy=false;page.status="Try entering the computer address."; page.updateNearby(); }
            }
            public void onDiscoveryStarted(String type) { }
            public void onDiscoveryStopped(String type) { }
            public void onStartDiscoveryFailed(String type,int code) {
                a.runOnUiThread(()->{if(discovery==this){page.status="Discovery unavailable. Enter the computer address.";page.updateNearby();}});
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
        catch (RuntimeException ex) { stopDiscovery(); page.status="Discovery unavailable. Enter the computer address.";page.updateNearby(); }
    }
    // Only show invitations for a live, foreground Sync screen. Discovery metadata
    // is a hint. Check the pinned endpoint and device ID before asking the user.
    @SuppressWarnings("deprecation")
    private void watchInvitations(Screen page,NsdServiceInfo info) {
        String hostId=attr(info,"id"), pin=attr(info,"fp"), phoneId=device;
        if (hostId.equals(phoneId) || watching.size()>=12 || !pin.matches("[0-9a-f]{64}")) return;
        for (JSONObject saved:keys.list()) {
            if (hostId.equals(saved.optString("id")) && phoneId.equals(saved.optString("device"))) return;
        }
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
                JSONObject offer=new JSONObject(text);
                String id=offer.optString("inviteId");
                if (id.isEmpty() || id.length()>128 || last.equals(id) || !hostId.equals(offer.optString("hostDeviceId"))) return;
                String hostName=name;
                a.runOnUiThread(()->{
                    if (!foreground || closed || a.isFinishing() || current!=page || !page.root.isAttachedToWindow() || !"SYNC".equals(a.currentPage())
                            || watching.get(hostId)!=this || !phoneId.equals(device) || id.equals(answered.get(hostId))) return;
                    answered.put(hostId,id);
                    stopDiscovery();
                    confirm("Pair with "+hostName+"?", "Compare the verification number on both devices before accepting on the computer.",
                            "Pair",()->{ pair(client,"",hostId,hostName,id);page.start(); },page::start);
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
