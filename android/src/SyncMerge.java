package app.lockon.rustlab;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Reconcile immutable histories over an already paired connection. The
 * desktop and phone retain no cursor or successful-delivery sidecar. */
abstract class SyncMerge {
    abstract JSONObject get(String path) throws Exception;
    abstract String requestRaw(String path,String body) throws Exception;
    JSONObject post(String path,JSONObject body) throws Exception {
        return new JSONObject(requestRaw(path,body.toString()));
    }
    abstract JSONObject localQuery(String op,String arg) throws Exception;

    static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i=0;i<kv.length;i+=2) o.put((String)kv[i],kv[i+1]); }
        catch (JSONException e) { throw new IllegalArgumentException(e); }
        return o;
    }

    private int push(String batch,int count,String body) throws Exception {
        JSONObject ack=new JSONObject(requestRaw("sync/push",body));
        if (!batch.equals(ack.getString("batchId")) || ack.getInt("received")+ack.getInt("alreadyKnown")!=count)
            throw new IOException("Desktop did not confirm the revision batch.");
        return ack.getInt("received");
    }
    // A null selection means a full replay to an older desktop. Both paths
    // use the same byte-limited Rust writer and v1 push request.
    private int send(String id,JSONArray hashes,JSONArray selected) throws Exception {
        int sent=0;
        int total=selected==null ? hashes.length() : selected.length();
        for (int offset=0;offset<total;) {
            JSONArray wanted=new JSONArray();
            for (int i=offset;i<total && wanted.length()<200;i++)
                wanted.put(selected==null ? new JSONArray().put(i).put(hashes.getString(i)) : selected.getJSONArray(i));
            JSONObject request=obj("deviceId",id,"count",hashes.length(),"send",wanted);
            JSONObject batch=localQuery("mergeRows",request.toString());
            int count=batch.getInt("count");
            if (count<=0 || count>wanted.length())
                throw new IOException("Phone returned an invalid batch.");
            sent+=push(batch.getString("batchId"),count,batch.getString("payload"));
            offset+=count;
        }
        return sent;
    }
    private static JSONArray page(JSONArray selected,int offset) throws JSONException {
        JSONArray wanted=new JSONArray();
        for (int i=offset;i<selected.length() && wanted.length()<200;i++) wanted.put(selected.getJSONArray(i));
        return wanted;
    }
    static final class Pulled {
        final int count;
        final String rows;
        Pulled(int count,String rows) {this.count=count;this.rows=rows;}
    }

    static String catalogKey(JSONObject file) throws JSONException {
        // Catalog versions can be timestamps, well beyond a signed 32-bit int.
        return file.getString("catalogId")+"@"+file.get("version");
    }

    // The metadata is ordinary JSONObject data. Embed only the complete
    // arrays serialized by the Rust core without an Android number round-trip.
    static String outgoingMirror(JSONObject local,JSONObject settings,String phone,JSONObject catalog,
                                 long generation,String requestId) throws JSONException {
        JSONObject state=obj("deviceId",local.getString("deviceId"),"dataFormatVersion",3,
                "keptFolders",local.getJSONArray("keptFolders"),"settings",settings,"deviceName",phone,
                "catalog",catalogKey(catalog));
        String fields=state.toString();
        return "{\"state\":"+fields.substring(0,fields.length()-1)+",\"decks\":"+local.getString("decks")
                +"},\"revisions\":"+local.getString("revisions")+",\"expectedGeneration\":"+generation
                +",\"catalog\":"+obj("file",catalog,"origin","FILE")
                +(requestId==null?"":",\"requestId\":"+JSONObject.quote(requestId))+"}";
    }
    static String incomingMirror(String state,Pulled incoming,int expectedRevisions) {
        return "{\"state\":"+state+",\"revisions\":"+incoming.rows+",\"expectedRevisions\":"+expectedRevisions+"}";
    }

    Pulled pull(Set<String> known) throws Exception {
        StringBuilder rows=new StringBuilder("[");
        int count=0;
        int bytes=0;
        long cursor=0;
        for (;;) {
            String raw=requestRaw("sync/pull?after="+cursor+"&limit=200",null);
            JSONObject page=localQuery("replayPage",raw);
            long next=page.getLong("nextCursor");
            JSONArray batch=page.getJSONArray("revisions");
            boolean more=page.getBoolean("hasMore");
            if (batch.length()>200 || next<cursor || (more && batch.length()==0) || (next==cursor && batch.length()>0))
                throw new IOException("Desktop returned an invalid cursor.");
            cursor=next;
            for(int i=0;i<batch.length();i++) {
                JSONArray revision=batch.getJSONArray(i);
                if (known.contains(revision.getString(0))) continue;
                String text=revision.getString(1);
                bytes+=text.getBytes(StandardCharsets.UTF_8).length;
                if (bytes>32*1024*1024) throw new IOException("Incoming history exceeds the phone library limit.");
                if (count++>0) rows.append(',');
                rows.append(text);
            }
            if (!more) return new Pulled(count,rows.append(']').toString());
        }
    }

    // Preserve transport JSON through to Rust. JSONObject can change numbers
    // in arbitrary snapshot extensions, invalidating the advertised hash.
    private String pullMissing(JSONArray selected) throws Exception {
        if (selected.length()==0) return "";
        StringBuilder pages=new StringBuilder("{\"pages\":[");
        int bytes=0;
        for(int offset=0;offset<selected.length();) {
            JSONArray wanted=page(selected,offset);
            String raw=requestRaw("sync/rows",obj("rows",wanted).toString());
            bytes+=raw.getBytes(StandardCharsets.UTF_8).length;
            if (bytes>32*1024*1024) throw new IOException("Incoming history exceeds the phone library limit.");
            int count=new JSONObject(raw).getJSONArray("revisions").length();
            if (count==0 || count>wanted.length()) throw new IOException("Desktop returned an invalid batch.");
            if(offset>0) pages.append(',');
            pages.append(raw);
            offset+=count;
        }
        return pages.append("]}").toString();
    }

    JSONObject merge(JSONObject identity,JSONObject local) throws Exception {
        String id=local.getString("deviceId");
        JSONObject index=localQuery("mergeIndex","");
        if (!id.equals(index.getString("deviceId"))) throw new IOException("The phone profile changed. Reopen Sync.");
        JSONArray hashes=index.getJSONArray("hashes");
        if (identity.optBoolean("mergeDiff") && hashes.length()<=300000) {
            JSONObject plan=post("sync/diff",obj("hashes",hashes));
            if (!plan.optBoolean("fullReplay")) {
                JSONArray selected=plan.getJSONArray("receive");
                int sent=send(id,hashes,plan.getJSONArray("send"));
                return result(pullMissing(selected),sent,selected.length());
            }
        }
        int sent=send(id,hashes,null);
        Set<String> known=new HashSet<>();
        for(int i=0;i<hashes.length();i++) known.add(hashes.getString(i));
        Pulled incoming=pull(known);
        String payload=incoming.count==0 ? "" : "{\"revisions\":"+incoming.rows+"}";
        return result(payload,sent,incoming.count);
    }
    private static JSONObject result(String payload,int sent,int received) {
        return obj("payload",payload,"summary",sent+" new revisions sent, "+received+" received. Check the library for conflicts.");
    }
}
