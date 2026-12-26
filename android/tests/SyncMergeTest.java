package app.lockon.rustlab;

import java.io.IOException;
import java.util.*;
import org.json.*;

/** Synthetic journals and a fake transport. No Android device or pairing required. */
public final class SyncMergeTest extends SyncMerge {
    private final List<String> calls=new ArrayList<>();
    private final JSONArray phone=new JSONArray(), desktop=new JSONArray();
    private boolean lostAck,emptyPage,fullReplay;
    private int pushed,pulled,decoded;

    private static void require(boolean ok) { if (!ok) throw new AssertionError(); }
    private static JSONObject row(int n) { return obj("revisionId","r"+n); }
    private static JSONArray ref(int i) { return new JSONArray().put(i).put("hash"+i); }

    JSONObject localQuery(String op,String arg) {
        calls.add(op);
        if (op.equals("replayPage")) {
            JSONObject page=new JSONObject(arg);
            JSONArray revisions=page.getJSONArray("revisions"),rows=new JSONArray();
            for (int i=0;i<revisions.length();i++) {
                JSONObject r=revisions.getJSONObject(i);
                rows.put(new JSONArray().put("hash"+r.getString("revisionId").substring(1)).put(r.toString()));
            }
            return page.put("revisions",rows);
        }
        if (op.equals("mergeIndex")) {
            JSONArray hashes=new JSONArray();
            for (int i=0;i<phone.length();i++) hashes.put("hash"+i);
            return obj("deviceId","phone","hashes",hashes);
        }
        require(op.equals("mergeRows"));
        JSONObject req=new JSONObject(arg);
        require(req.getInt("count")==phone.length() && "phone".equals(req.getString("deviceId")));
        JSONArray send=req.getJSONArray("send"),rows=new JSONArray();
        require(send.length()<=200);
        for(int i=0;i<send.length();i++) rows.put(phone.getJSONObject(send.getJSONArray(i).getInt(0)));
        decoded+=rows.length();
        String payload=obj("batchId","test","revisions",rows).toString();
        return obj("batchId","test","count",rows.length(),"payload",payload);
    }
    String requestRaw(String path,String body) throws Exception {
        if (body==null) return get(path).toString();
        return reply(path,new JSONObject(body)).toString();
    }
    JSONObject reply(String path,JSONObject request) throws Exception {
        calls.add(path);
        if (path.equals("sync/diff")) {
            require(request.length()==1 && request.getJSONArray("hashes").length()==phone.length());
            if (fullReplay) return obj("fullReplay",true);
            JSONArray send=new JSONArray(),receive=new JSONArray();
            for(int i=desktop.length();i<phone.length();i++) send.put(ref(i));
            for(int i=phone.length();i<desktop.length();i++) receive.put(ref(i));
            return obj("send",send,"receive",receive);
        }
        if (path.equals("sync/push")) {
            JSONArray rows=request.getJSONArray("revisions");
            int before=desktop.length();
            for(int i=0;i<rows.length();i++) {
                JSONObject r=rows.getJSONObject(i);
                if (r.getString("revisionId").equals("r"+desktop.length())) desktop.put(r);
            }
            pushed+=rows.length();
            if (lostAck) { lostAck=false; throw new IOException("Lost ACK"); }
            int added=desktop.length()-before;
            return obj("batchId",request.getString("batchId"),"received",added,"alreadyKnown",rows.length()-added);
        }
        require(path.equals("sync/rows"));
        JSONArray refs=request.getJSONArray("rows");
        require(refs.length()>0 && refs.length()<=200);
        if (emptyPage) return obj("revisions",new JSONArray());
        // Simulate byte-capped responses that only fit a single revision.
        int index=refs.getJSONArray(0).getInt(0);
        require(index==phone.length()+pulled++);
        return obj("revisions",new JSONArray().put(desktop.getJSONObject(index)));
    }
    JSONObject get(String path) {
        calls.add(path);
        require(path.startsWith("sync/pull?after=") && path.endsWith("&limit=200"));
        int cursor=Integer.parseInt(path.substring(path.indexOf('=')+1,path.indexOf('&')));
        JSONArray rows=new JSONArray();
        while(cursor<desktop.length() && rows.length()<200) rows.put(desktop.getJSONObject(cursor++));
        return obj("hasMore",cursor<desktop.length(),"nextCursor",cursor,"revisions",rows);
    }
    private String run(boolean incremental) throws Exception {
        JSONObject hello=incremental ? obj("mergeDiff",true) : new JSONObject();
        return merge(hello,obj("deviceId","phone","count",phone.length())).getString("payload");
    }

    public static void main(String[] args) throws Exception {
        SyncMergeTest peer=new SyncMergeTest();
        for(int i=0;i<3000;i++) { peer.phone.put(row(i)); peer.desktop.put(row(i)); }
        require(peer.run(true).isEmpty());
        require(peer.calls.equals(Arrays.asList("mergeIndex","sync/diff")));
        peer.phone.put(row(3000));
        peer.lostAck=true;
        try { peer.run(true); throw new AssertionError(); } catch(IOException expected) { }
        require(peer.run(true).isEmpty());
        require(peer.pushed==1 && peer.decoded==1 && peer.pulled==0 && !peer.calls.contains("syncState"));
        peer.desktop.put(row(3001)).put(row(3002));
        peer.emptyPage=true;
        try { peer.run(true); throw new AssertionError(); } catch(IOException expected) { }
        peer.emptyPage=false;
        JSONArray received=new JSONObject(peer.run(true)).getJSONArray("pages");
        require(received.length()==2 && "r3002".equals(received.getJSONObject(1).getJSONArray("revisions").getJSONObject(0).getString("revisionId")));
        SyncMergeTest initial=new SyncMergeTest();
        for (int i=0;i<401;i++) initial.phone.put(row(i));
        require(initial.run(true).isEmpty() && initial.pushed==401 && initial.decoded==401);
        require(Collections.frequency(initial.calls,"mergeRows")==3);
        SyncMergeTest replayPages=new SyncMergeTest();
        for (int i=0;i<401;i++) replayPages.phone.put(row(i));
        require(replayPages.run(false).isEmpty() && replayPages.pushed==401);
        require(Collections.frequency(replayPages.calls,"replayPage")==3);
        require(Collections.frequency(replayPages.calls,"mergeRows")==3);
        for (boolean advertised:new boolean[]{false,true}) {
            SyncMergeTest legacy=new SyncMergeTest();
            legacy.phone.put(row(0));
            legacy.desktop.put(row(0)).put(row(1));
            legacy.fullReplay=true;
            JSONArray fresh=new JSONObject(legacy.run(advertised)).getJSONArray("revisions");
            require(legacy.pushed==1 && legacy.calls.contains("mergeRows") && legacy.calls.contains("replayPage"));
            require(legacy.calls.contains("sync/diff")==advertised && fresh.length()==1);
        }
        SyncMerge opaque=new SyncMerge() {
            JSONObject get(String path) { throw new AssertionError(); }
            JSONObject localQuery(String op,String arg) {
                if (op.equals("mergeIndex")) return obj("deviceId","phone","hashes",new JSONArray().put("h"));
                if (op.equals("replayPage")) {
                    require(arg.contains("\"ext\":1.0"));
                    JSONArray rows=new JSONArray().put(new JSONArray().put("g").put("{\"ext\":1.0}"));
                    return obj("nextCursor",1,"hasMore",false,"revisions",rows);
                }
                return obj("batchId","test","count",1,"payload","{\"batchId\":\"test\",\"revisions\":[{\"ext\":1.0}]}");
            }
            String requestRaw(String path,String body) {
                if (path.equals("sync/diff")) return "{\"send\":[[0,\"h\"]],\"receive\":[[1,\"g\"]]}";
                if (path.equals("sync/push")) {
                    require(body.contains("\"ext\":1.0"));
                    return "{\"batchId\":\"test\",\"received\":1,\"alreadyKnown\":0}";
                }
                return "{\"revisions\":[{\"ext\":1.0}]}";
            }
        };
        String payload=opaque.merge(obj("mergeDiff",true),obj("deviceId","phone","count",1)).getString("payload");
        require(payload.contains("\"ext\":1.0"));
        String replay=opaque.merge(new JSONObject(),obj("deviceId","phone","count",1)).getString("payload");
        require(replay.equals("{\"revisions\":[{\"ext\":1.0}]}"));
        String rows="[{\"ext\":1.0,\"large\":18446744073709551615}]";
        JSONObject local=obj("deviceId","phone","decks",rows,"revisions",rows,"keptFolders",new JSONArray());
        String outgoing=outgoingMirror(local,new JSONObject(),"Phone",obj("catalogId","test","version",3),42,"quoted\"id");
        require(outgoing.contains("\"decks\":"+rows) && outgoing.contains("\"revisions\":"+rows));
        JSONObject parsed=new JSONObject(outgoing);
        require(parsed.getLong("expectedGeneration")==42 && parsed.getString("requestId").equals("quoted\"id"));
        require(parsed.getJSONObject("state").getString("catalog").equals("test@3"));
        JSONObject dated=obj("catalogId","custom","version",202612260001L);
        require(catalogKey(dated).equals("custom@202612260001"));
        String datedMirror=outgoingMirror(local,new JSONObject(),"Phone",dated,42,null);
        require(new JSONObject(datedMirror).getJSONObject("state").getString("catalog").equals("custom@202612260001"));
        String incoming=incomingMirror("{\"decks\":"+rows+"}",new Pulled(1,rows),12);
        require(incoming.contains("\"decks\":"+rows) && incoming.contains("\"revisions\":"+rows));
        require(new JSONObject(incoming).getInt("expectedRevisions")==12);
        System.out.println("Incremental and legacy merge checks passed.");
    }
}
