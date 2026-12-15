package app.lockon.rustlab;

import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.IntConsumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Only the current stable Rust APK from the project's own release can be offered. */
final class UpdateRelease {
    // Only these messages are safe to show. Network exceptions can contain signed redirect URLs.
    static class Problem extends IOException {
        Problem(String text){super(text);}
    }
    static final class InvalidPackage extends Problem {
        InvalidPackage(String text){super(text);}
    }
    private static final String API="https://api.github.com/repos/tsunsora/lock-on/releases/latest";
    private static final String DOWNLOAD="https://github.com/tsunsora/lock-on/releases/download/v";
    final String version,sha256;
    final long size;

    private static int[] parts(String version) throws IOException {
        if(!version.matches("[0-9]{1,5}\\.[0-9]{1,5}\\.[0-9]{1,5}"))throw invalid();
        String[] v=version.split("\\.");
        return new int[]{Integer.parseInt(v[0]),Integer.parseInt(v[1]),Integer.parseInt(v[2])};
    }

    static boolean newer(String candidate,String installed) throws IOException {
        int[] a=parts(candidate),b=parts(installed);
        for(int i=0;i<3;i++)if(a[i]!=b[i])return a[i]>b[i];
        return false;
    }

    private static Problem invalid(){
        return new Problem("GitHub has no verified Android package for this release. Check again later.");
    }

    private static InvalidPackage damaged(){
        return new InvalidPackage("The file failed verification. Download it again.");
    }

    UpdateRelease(String version,long size,String hash) throws IOException {
        parts(version);
        if(size<=0||size>512L*1024*1024||!hash.matches("[0-9a-f]{64}"))throw invalid();
        this.version=version;this.size=size;sha256=hash;
    }

    private static String name(String v){return "LockOn-"+v+"-android.apk";}
    private String url(){return DOWNLOAD+version+"/"+name(version);}

    static UpdateRelease parse(JSONObject release,String installed)throws IOException {
        String tag=release.optString("tag_name");
        if(!Boolean.FALSE.equals(release.opt("draft"))||!Boolean.FALSE.equals(release.opt("prerelease"))
            ||!tag.startsWith("v"))throw invalid();
        String v=tag.substring(1);
        if(!newer(v,installed))return null;
        JSONArray files=release.optJSONArray("assets");
        if(files==null)throw invalid();
        UpdateRelease result=null;
        for(int i=0;i<files.length();i++){
            JSONObject asset=files.optJSONObject(i);
            if(asset==null||!name(v).equals(asset.opt("name")))continue;
            String digest=asset.optString("digest");
            Object size=asset.opt("size");
            if(result!=null||!"uploaded".equals(asset.opt("state"))||!digest.startsWith("sha256:")
                ||!(size instanceof Integer||size instanceof Long))throw invalid();
            result=new UpdateRelease(v,((Number)size).longValue(),digest.substring(7));
            if(!result.url().equals(asset.opt("browser_download_url")))throw invalid();
        }
        if(result==null)throw invalid();
        return result;
    }

    private static HttpsURLConnection open(String url,boolean apk)throws IOException {
        URL address=new URL(url);
        for(int hop=0;hop<4;hop++){
            String host=address.getHost();
            boolean allowed=apk?host.equals("github.com")||host.equals("release-assets.githubusercontent.com")
                ||host.equals("objects.githubusercontent.com"):host.equals("api.github.com");
            if(!allowed||!"https".equals(address.getProtocol())||address.getUserInfo()!=null
                ||address.getPort()!=-1&&address.getPort()!=443)throw invalid();
            HttpsURLConnection c=(HttpsURLConnection)address.openConnection();
            c.setRequestProperty("User-Agent","LockOn-Android");
            c.setRequestProperty("Accept",apk?"application/octet-stream":"application/vnd.github+json");
            c.setRequestProperty("Accept-Encoding","identity");
            c.setConnectTimeout(15000);c.setReadTimeout(30000);
            c.setUseCaches(false);c.setInstanceFollowRedirects(false);
            try{
                int code=c.getResponseCode();
                if(code==200)return c;
                String location=c.getHeaderField("Location");
                if(code==403||code==429)throw new Problem("GitHub is limiting requests. Try again later.");
                if(code<300||code>=400||location==null)throw new Problem("GitHub is unavailable. Try again later.");
                address=new URL(address,location);
            }catch(IOException e){c.disconnect();throw e;}
            c.disconnect();
        }
        throw invalid();
    }

    static UpdateRelease check(String installed)throws IOException {
        HttpsURLConnection c=open(API,false);
        try(InputStream in=c.getInputStream()){
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            byte[] buf=new byte[16384];
            for(int n;(n=in.read(buf))!=-1;){
                if(data.size()+n>1024*1024)throw invalid();
                data.write(buf,0,n);
            }
            return parse(new JSONObject(new String(data.toByteArray(),StandardCharsets.UTF_8)),installed);
        }catch(JSONException e){throw invalid();}
        finally{c.disconnect();}
    }

    void download(File target,IntConsumer progress)throws IOException {
        HttpsURLConnection c=open(url(),true);
        try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(target)){
            long bytes=c.getContentLengthLong();
            if(bytes>=0&&bytes!=size)throw damaged();
            copyVerified(in,out,progress);
            out.getFD().sync();
        }finally{c.disconnect();}
    }

    // Verify both the original download and the exact bytes staged for Android.
    void copyVerified(InputStream in,OutputStream out,IntConsumer progress)throws IOException {
        MessageDigest hash;
        try{hash=MessageDigest.getInstance("SHA-256");}
        catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
        byte[] buf=new byte[65536];
        long total=0;
        int last=-1;
        for(int n;(n=in.read(buf))!=-1;){
            total+=n;
            if(total>size)throw damaged();
            out.write(buf,0,n);hash.update(buf,0,n);
            int percent=(int)(100*total/size);
            if(percent!=last){progress.accept(percent);last=percent;}
        }
        if(total!=size)throw damaged();
        byte[] digest=hash.digest();
        for(int i=0;i<digest.length;i++)
            if((digest[i]&0xff)!=Integer.parseInt(sha256.substring(2*i,2*i+2),16))
                throw damaged();
    }
}
