package app.lockon.rustlab;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** JVM regression checks. Run android/tests/check-updates.ps1 from PowerShell. */
public final class UpdateReleaseTest {
    private static final String SHA="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
    private static final String FILE="LockOn-26.12.21-android.apk";
    private static final String URL="https://github.com/tsunsora/lock-on/releases/download/v26.12.21/"+FILE;

    private static void require(boolean ok){if(!ok)throw new AssertionError();}
    private interface Op {void run()throws Exception;}
    private static void reject(Op op)throws Exception {
        try{op.run();throw new AssertionError("Accepted invalid update");}
        catch(IOException expected){}
    }

    private static JSONObject release()throws JSONException {
        JSONObject asset=new JSONObject().put("name",FILE).put("state","uploaded").put("size",3)
            .put("digest","sha256:"+SHA).put("browser_download_url",URL);
        return new JSONObject().put("draft",false).put("prerelease",false).put("tag_name","v26.12.21")
            .put("assets",new JSONArray().put(asset));
    }

    private static void invalidAsset(String key,Object value)throws Exception {
        JSONObject release=release();
        release.getJSONArray("assets").getJSONObject(0).put(key,value);
        reject(()->UpdateRelease.parse(release,"26.12.20"));
    }

    private static InputStream bytes(String text){
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args)throws Exception {
        require(UpdateRelease.newer("27.1.0","26.12.999"));
        require(UpdateRelease.newer("26.12.100","26.12.99"));
        require(!UpdateRelease.newer("26.12.9","26.12.10"));
        require(!UpdateRelease.newer("26.12.009","26.12.9"));
        for(String bad:new String[]{"26.12.21-rc1","../manifest","26.12.211111","26.12.0x","26.12","v26.12.21"})
            reject(()->UpdateRelease.newer(bad,"26.12.20"));

        require(UpdateRelease.parse(release(),"26.12.21")==null);
        require(UpdateRelease.parse(release(),"26.12.22")==null);
        for(String key:new String[]{"draft","prerelease"})
            reject(()->UpdateRelease.parse(release().put(key,true),"26.12.20"));
        reject(()->UpdateRelease.parse(release().put("tag_name","26.12.21"),"26.12.20"));
        reject(()->UpdateRelease.parse(release().put("assets",new JSONArray()),"26.12.20"));
        JSONObject duplicate=release();
        JSONArray files=duplicate.getJSONArray("assets");
        files.put(files.getJSONObject(0));
        reject(()->UpdateRelease.parse(duplicate,"26.12.20"));

        for(Object size:new Object[]{0,-1,0.5,99999999999L,"3"})invalidAsset("size",size);
        invalidAsset("name","lock-on-update.json");
        invalidAsset("state","new");
        invalidAsset("browser_download_url",URL.replace("github.com","github.com.example.org"));
        invalidAsset("browser_download_url",URL.replace("https:","http:"));
        invalidAsset("browser_download_url",URL.replace("tsunsora","other"));
        invalidAsset("digest","sha256:abc");
        invalidAsset("digest","md5:"+SHA);
        invalidAsset("digest",JSONObject.NULL);

        UpdateRelease info=UpdateRelease.parse(release(),"26.12.20");
        require(info.size==3&&info.version.equals("26.12.21")&&info.sha256.equals(SHA));
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        info.copyVerified(bytes("abc"),out,p->require(p==100));
        require(out.toString("UTF-8").equals("abc"));
        for(String bad:new String[]{"a","def","abcd"})
            reject(()->info.copyVerified(bytes(bad),new ByteArrayOutputStream(),p->{}));
        System.out.println("Android release selection, version, size and SHA-256 checks passed.");
    }
}
