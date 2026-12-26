package app.lockon.rustlab;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
import static app.lockon.rustlab.SyncTransport.Outcome.*;

/** Desktop v1 response fixtures. No discovery, network or stored keys. */
public final class SyncTransportTest {
    private static void require(boolean value) { if (!value) throw new AssertionError(); }
    private static InputStream body(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }
    private static void stale(JSONObject original,JSONObject current,boolean shares) throws Exception {
        try { SyncTransport.verifyOffer(original,current,shares); throw new AssertionError(); }
        catch (IOException expected) { }
    }
    public static void main(String[] args) throws Exception {
        String pin=SyncTransport.digest(new byte[]{1});
        String changed=SyncTransport.digest(new byte[]{2});
        List<JSONObject> saved=Collections.singletonList(new JSONObject()
                .put("id","desktop").put("device","phone").put("pin",pin));
        require(SyncTransport.canWatch("phone","desktop",pin,saved));
        require(!SyncTransport.canWatch("phone","desktop",changed,saved));
        require(SyncTransport.canWatch("phone","other",changed,saved));
        require(!SyncTransport.canWatch("phone","other","",saved));
        require(!SyncTransport.canWatch("phone","phone",pin,saved));

        for (String path:new String[]{"shares/answer","mirror/requests/answer","invites/decline",
                "invites?device=phone","shares?device=phone","mirror/requests?device=phone"})
            require(SyncTransport.reply(path,null)==null);
        for (String path:new String[]{"pair","hello","share","mirror","sync/push","sync/diff"}) {
            try { SyncTransport.reply(path,null); throw new AssertionError(); }
            catch (IOException expected) { }
        }
        JSONObject share=SyncTransport.reply("shares?device=phone","{\"shareId\":\"a\",\"senderId\":\"desktop\",\"decks\":[{},{}]}");
        SyncTransport.verifyOffer(share,new JSONObject(share.toString()),true);
        stale(share,null,true);
        stale(share,new JSONObject(share.toString()).put("shareId","b"),true);
        stale(share,new JSONObject(share.toString()).put("senderId","other"),true);
        JSONObject answer=SyncTransport.answer("phone",share,true,SAVED);
        require(answer.getString("shareId").equals("a") && answer.getString("deviceId").equals("phone"));
        require(answer.getJSONObject("response").getInt("saved")==2 && answer.getJSONObject("response").getBoolean("accepted"));
        JSONObject declined=SyncTransport.answer("phone",share,true,DECLINED).getJSONObject("response");
        require(declined.getInt("saved")==0 && !declined.getBoolean("accepted") && !declined.has("incomplete"));
        JSONObject failed=SyncTransport.answer("phone",share,true,INCOMPLETE).getJSONObject("response");
        require(failed.getInt("saved")==0 && !failed.getBoolean("accepted") && failed.getBoolean("incomplete"));
        JSONObject request=new JSONObject().put("requestId","r").put("hostDeviceId","desktop").put("mode","GIVE");
        SyncTransport.verifyOffer(request,new JSONObject(request.toString()),false);
        stale(request,null,false);
        stale(request,new JSONObject(request.toString()).put("requestId","s"),false);
        stale(request,new JSONObject(request.toString()).put("mode","TAKE"),false);
        for (SyncTransport.Outcome result:SyncTransport.Outcome.values()) {
            JSONObject reply=SyncTransport.answer("phone",request,false,result);
            require(reply.getString("deviceId").equals("phone") && reply.getString("requestId").equals("r"));
            require(reply.getBoolean("done")==(result==SAVED));
        }
        require(SyncTransport.declined(422,body("{\"message\":\"Replacement declined\"}")).contains("Replacement declined"));
        require(SyncTransport.declined(422,body("bad response")).contains("HTTP 422"));
        require(SyncTransport.declined(422,body("{\"message\":\"bad\\ntext\"}")).contains("HTTP 422"));
        require(SyncTransport.declined(422,null).contains("HTTP 422"));
        System.out.println("Sync invitation, polling, acknowledgement and error checks passed.");
    }
}
