package app.lockon.rustlab;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Reconcile immutable histories over an already paired connection. The
 * desktop and phone retain no cursor or successful-delivery sidecar. */
abstract class SyncMerge {
    abstract JSONObject get(String path) throws Exception;
    abstract String postRaw(String path,String body) throws Exception;
    JSONObject post(String path,JSONObject body) throws Exception {
        return new JSONObject(postRaw(path,body.toString()));
    }
    abstract JSONObject localQuery(String op,String arg) throws Exception;

    static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        try { for (int i=0;i<kv.length;i+=2) o.put((String)kv[i],kv[i+1]); }
        catch (JSONException e) { throw new IllegalArgumentException(e); }
        return o;
    }

    private int push(String batch,int count,String body) throws Exception {
        JSONObject ack=new JSONObject(postRaw("sync/push",body));
        if (!batch.equals(ack.getString("batchId")) || ack.getInt("received")+ack.getInt("alreadyKnown")!=count)
            throw new IOException("Desktop did not confirm the revision batch.");
        return ack.getInt("received");
    }
    // Older peers use full replay.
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
            String batch=UUID.randomUUID().toString();
            sent+=push(batch,page.length(),obj("batchId",batch,"revisions",page).toString());
        }
        return sent;
    }
    private static JSONArray page(JSONArray selected,int offset) throws JSONException {
        JSONArray wanted=new JSONArray();
        for (int i=offset;i<selected.length() && wanted.length()<200;i++) wanted.put(selected.getJSONArray(i));
        return wanted;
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
            cursor=next;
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
            String raw=postRaw("sync/rows",obj("rows",wanted).toString());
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
        int sent=0;
        if (identity.optBoolean("mergeDiff") && local.getInt("count")<=300000) {
            JSONObject index=localQuery("mergeIndex","");
            if (!id.equals(index.getString("deviceId"))) throw new IOException("The phone profile changed. Reopen Sync.");
            JSONArray hashes=index.getJSONArray("hashes");
            JSONObject plan=post("sync/diff",obj("hashes",hashes));
            if (!plan.optBoolean("fullReplay")) {
                JSONArray selected=plan.getJSONArray("receive");
                JSONArray send=plan.getJSONArray("send");
                for (int offset=0;offset<send.length();) {
                    JSONArray wanted=page(send,offset);
                    JSONObject request=obj("deviceId",id,"count",hashes.length(),"send",wanted);
                    JSONObject batch=localQuery("mergeRows",request.toString());
                    int count=batch.getInt("count");
                    if (count<=0 || count>wanted.length())
                        throw new IOException("Phone returned an invalid batch.");
                    sent+=push(batch.getString("batchId"),count,batch.getString("payload"));
                    offset+=count;
                }
                return result(pullMissing(selected),sent,selected.length());
            }
        }
        Map<String,JSONObject> known=new HashMap<>();
        JSONObject state=localQuery("syncState","");
        if (!id.equals(state.getString("deviceId"))) throw new IOException("The phone profile changed. Reopen Sync.");
        JSONArray outbound=state.getJSONArray("revisions");
        sent=push(outbound);
        for(int i=0;i<outbound.length();i++) {
            JSONObject row=outbound.getJSONObject(i);
            known.put(row.getString("revisionId"),row);
        }
        JSONArray incoming=pull(known);
        int received=0;
        for(int i=0;i<incoming.length();i++) if(!known.containsKey(incoming.getJSONObject(i).getString("revisionId"))) received++;
        String payload=incoming.length()==0 ? "" : obj("revisions",incoming).toString();
        return result(payload,sent,received);
    }
    private static JSONObject result(String payload,int sent,int received) {
        return obj("payload",payload,"summary",sent+" new revisions sent, "+received+" received. Check the library for conflicts.");
    }
}
