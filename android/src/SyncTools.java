package app.lockon.rustlab;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.net.nsd.*;
import android.os.Build;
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
    private AlertDialog discoveryDialog;
    private String device;
    private boolean closed, foreground;
    private final String phone = Build.MODEL + " · Lock On";

    private SyncTools(MainActivity a) {
        this.a = a;
        invitations.setRemoveOnCancelPolicy(true);
        keys = new SyncKeys(a);
        nsd = (NsdManager)a.getSystemService(Context.NSD_SERVICE);
    }
    static void resume(MainActivity a) {
        SyncTools s=owners.computeIfAbsent(a,SyncTools::new);
        s.foreground=true;
        if (s.device!=null && !s.device.isEmpty()) s.announce();
    }
    static void ready(MainActivity a) {
        if (a.isDestroyed() || a.isFinishing()) return;
        SyncTools s=owners.computeIfAbsent(a,SyncTools::new);
        a.query("syncId","",0,v -> {
            s.device = v.optString("deviceId");
            if (!s.device.isEmpty() && !s.closed) s.announce();
        });
    }
    static void background(MainActivity a) {
        SyncTools s=owners.get(a);
        if (s==null) return;
        s.foreground=false;
        s.stopAnnouncing();
        if (s.discoveryDialog!=null) {
            s.discoveryDialog.dismiss();
            s.stopDiscovery();
        }
    }
    static void close(MainActivity a) {
        SyncTools s = owners.remove(a);
        if (s == null) return;
        s.closed = true;
        s.stopDiscovery();
        s.stopAnnouncing();
        s.invitations.shutdownNow();
        s.network.shutdownNow();
    }
    static void menu(MainActivity a) {
        resume(a);
        SyncTools s = owners.get(a);
        if (s.device == null || s.device.isEmpty()) {
            a.query("syncId","",0,v -> {
                s.device = v.optString("deviceId");
                if (!s.device.isEmpty()) { s.announce(); s.home(); }
                else a.show("Sync unavailable","Open your library first.");
            });
        } else s.home();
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
        AlertDialog progress = new AlertDialog.Builder(a).setTitle(title).setMessage(message).setCancelable(false).show();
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
        new AlertDialog.Builder(a).setTitle(title).setMessage(body)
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
    private void home() {
        ArrayList<JSONObject> peers = new ArrayList<>();
        ArrayList<String> options = new ArrayList<>();
        for (JSONObject p : keys.list()) if (device.equals(p.optString("device"))) {
            peers.add(p); options.add(p.optString("name") + "  ·  " + p.optString("host"));
        }
        int base = peers.size();
        Collections.addAll(options,"Find nearby computers","Enter address or pairing link","Scan pairing QR");
        AlertDialog sync = new AlertDialog.Builder(a).setTitle("Sync over Wi-Fi").setItems(options.toArray(new String[0]),(d,i)->{
            if (i<base) paired(peers.get(i));
            else if (i==base) nearby();
            else if (i==base+1) manual("");
            else {
                try {
                    a.startActivityForResult(new Intent("com.google.zxing.client.android.SCAN")
                            .putExtra("SCAN_MODE","QR_CODE_MODE"),SCAN);
                } catch (ActivityNotFoundException e) {
                    a.show("No QR scanner","Use Find nearby computers or enter the address and pairing code.");
                }
            }
        }).setNegativeButton("Close",null).show();
        if (nsd!=null) discover(sync,new ArrayList<>(),null,null);
    }
    private void manual(String value) {
        LinearLayout form = a.box(true);
        form.setPadding(a.dp(20),a.dp(8),a.dp(20),0);
        EditText addr = new EditText(a), code = new EditText(a);
        addr.setHint("192.168.1.5:53340 or pairing link");
        addr.setSingleLine(); addr.setText(value);
        code.setHint("Pairing code for manual address"); code.setSingleLine();
        form.addView(addr); form.addView(code);
        new AlertDialog.Builder(a).setTitle("Connect to Windows").setView(form)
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
        String[] choices={"Merge both libraries","Send current deck as a copy","Receive deck copies",
                "Check computer requests","Make phone match computer","Make computer match phone","Forget computer"};
        new AlertDialog.Builder(a).setTitle(p.optString("name")).setItems(choices,(d,i)->{
            switch (i) {
                case 0: transfer(p,"MERGE",null); break;
                case 1: share(p); break;
                case 2: checkOffers(p,true); break;
                case 3: checkOffers(p,false); break;
                case 4: transfer(p,"GIVE",null); break;
                case 5: transfer(p,"TAKE",null); break;
                case 6: confirm("Forget this computer?","The phone will lose its access key. Use Forget on Windows to revoke the pairing there too.",
                        "Forget",()->{keys.forget(p); home();},()->{}); break;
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
        a.query("shareCopy","",0,snapshot->confirm("Send a copy?",
                "Send "+snapshot.optString("name")+" and its notes to "+peer.optString("name")+
                "? Your folder and match history stay on this phone.",
                "Send",()->run("Sending deck","Accept the copy on the computer.",()->{
                    JSONObject body=obj("senderId",device,"senderName",phone,"dataFormatVersion",3,"decks",new JSONArray().put(snapshot));
                    return new Connection(peer).post("share",body).optBoolean("accepted");
                },ok->a.show(ok?"Deck sent":"Deck declined",ok?"A separate copy was saved on the computer.":"No copy was saved.")),()->{}));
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
                            ()->a.apply("receiveCopies",backup.toString(),0,()->answer(peer,offer,true,true)),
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
        discoveryDialog=null;
        for (InvitationWatch watch:watching.values()) watch.cancel();
        watching.clear();
        if (discovery==null) return;
        NsdManager.DiscoveryListener previous=discovery;
        discovery=null;
        try { nsd.stopServiceDiscovery(previous); } catch(RuntimeException ignored) { }
    }
    @SuppressWarnings("deprecation")
    private void nearby() {
        if (nsd==null) { manual("");return; }
        stopDiscovery();
        List<NsdServiceInfo> devices=new ArrayList<>();
        ArrayAdapter<String> labels=new ArrayAdapter<>(a,android.R.layout.simple_list_item_1);
        ListView list=new ListView(a); list.setAdapter(labels);
        TextView status=a.text("Looking for nearby computers…",15,0xffc0c0c0,false);
        status.setPadding(a.dp(22),a.dp(16),a.dp(22),a.dp(16));
        LinearLayout root=a.box(true);
        root.addView(status); root.addView(list,-1,a.dp(196));
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Nearby computers").setView(root)
                .setNegativeButton("Close",null).setPositiveButton("Enter address",(d,i)->manual("")).create();
        list.setOnItemClickListener((parent,view,i,id)->{
            NsdServiceInfo info=devices.get(i);
            dialog.dismiss();
            try {
                SyncTransport client=new SyncTransport(info.getHost().getHostAddress(),info.getPort(),attr(info,"fp"));
                connect(client,"",attr(info,"id"));
            } catch(Exception e) { error(e); }
        });
        dialog.show();
        discover(dialog,devices,labels,status);
    }
    @SuppressWarnings("deprecation")
    private void discover(AlertDialog dialog,List<NsdServiceInfo> devices, ArrayAdapter<String> labels,TextView status) {
        stopDiscovery();
        discoveryDialog=dialog;
        dialog.setOnDismissListener(d->{ if (discoveryDialog==dialog) stopDiscovery(); });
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
                                    if (labels!=null) labels.add(attr(info,"name")+" · "+info.getHost().getHostAddress());
                                    if (status!=null) status.setText("Select a computer to pair or reconnect.");
                                    watchInvitations(dialog,info);
                                }
                                next();
                            });
                        }
                    });
                } catch(RuntimeException ex) { busy=false;if (status!=null) status.setText("Try entering the computer address."); }
            }
            public void onDiscoveryStarted(String type) { }
            public void onDiscoveryStopped(String type) { }
            public void onStartDiscoveryFailed(String type,int code) {
                a.runOnUiThread(()->{if(discovery==this && status!=null)status.setText("Discovery unavailable. Enter the computer address.");});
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
                        if (labels!=null) labels.remove(labels.getItem(i));
                    }
                    if(status!=null && devices.isEmpty())status.setText("Looking for nearby computers…");
                });
            }
        };
        try { nsd.discoverServices(SERVICE,NsdManager.PROTOCOL_DNS_SD,discovery); }
        catch (RuntimeException ex) { stopDiscovery(); if (status!=null) status.setText("Discovery unavailable. Enter the computer address."); }
    }
    // Only show invitations for a live, foreground Sync screen. Discovery metadata
    // is a hint. Check the pinned endpoint and device ID before asking the user.
    @SuppressWarnings("deprecation")
    private void watchInvitations(AlertDialog dialog,NsdServiceInfo info) {
        String hostId=attr(info,"id"), pin=attr(info,"fp"), phoneId=device;
        if (hostId.equals(phoneId) || watching.size()>=12 || !pin.matches("[0-9a-f]{64}")) return;
        for (JSONObject saved:keys.list()) {
            if (hostId.equals(saved.optString("id")) && phoneId.equals(saved.optString("device"))) return;
        }
        try {
            SyncTransport client=new SyncTransport(info.getHost().getHostAddress(),info.getPort(),pin);
            InvitationWatch watch=new InvitationWatch(dialog,client,hostId);
            watching.put(hostId,watch);
            watch.task=invitations.scheduleWithFixedDelay(watch,0,2,TimeUnit.SECONDS);
        } catch (IOException invalid) {
            // Ignore malformed announcements. Address entry is still available.
        }
    }
    private final class InvitationWatch implements Runnable {
        final AlertDialog dialog;
        final SyncTransport client;
        final String hostId, phoneId=device, last, path;
        ScheduledFuture<?> task;
        String name;
        InvitationWatch(AlertDialog dialog,SyncTransport client,String hostId) {
            this.dialog=dialog;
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
                    if (!foreground || closed || a.isFinishing() || discoveryDialog!=dialog || !dialog.isShowing()
                            || watching.get(hostId)!=this || !phoneId.equals(device) || id.equals(answered.get(hostId))) return;
                    answered.put(hostId,id);
                    dialog.dismiss();
                    stopDiscovery();
                    confirm("Pair with "+hostName+"?", "Compare the verification number on both devices before accepting on the computer.",
                            "Pair",()->pair(client,"",hostId,hostName,id),SyncTools.this::home);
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
