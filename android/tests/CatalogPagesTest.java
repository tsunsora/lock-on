package app.lockon.rustlab;

import java.io.IOException;
import java.util.*;
import org.json.*;

/** Exercise the same page cache used by the serial Activity worker. */
public final class CatalogPagesTest {
    private static void require(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        List<String> calls=new ArrayList<>();
        CatalogPages pages=new CatalogPages((op,arg,n)->{
            calls.add(op);
            if(op.equals("catalogIds")){
                if(n!=0)throw new AssertionError("Queried the catalog from the deck");
                if(arg.equals("missing"))return "{\"matches\":[\"C\"]}";
                if(arg.equals("empty"))return "{\"matches\":[]}";
                if(arg.equals("bad"))return "{\"error\":\"Invalid view\"}";
                return "{\"matches\":[\"B\",\"A\"]}";
            }
            if(op.equals("view")||op.equals("startView")){
                if(n==1||arg.equals("partial"))return "{\"cards\":[{\"id\":\"A\"}]}";
                return "{\"active\":1,\"cover\":null,\"deck\":{\"name\":\"sample\"},\"cards\":["+
                    "{\"id\":\"A\",\"qty\":2,\"art\":\"front\",\"sideArt\":\"alternate\"},{\"id\":\"B\"}]}";
            }
            return "{}";
        });
        pages.call("view","partial",0,2);
        JSONObject full=pages.call("view","all",0,2);
        JSONObject first=full.getJSONArray("cards").getJSONObject(0);
        JSONObject sorted=pages.call("view","sort",0,2);
        require(calls.equals(Arrays.asList("view","view","catalogIds")));
        require(sorted.getJSONArray("cards").getJSONObject(1)==first);
        require(sorted.getJSONObject("deck")==full.getJSONObject("deck"));
        require(sorted.has("cover")&&sorted.isNull("cover")&&sorted.getInt("active")==1);
        require(first.getString("sideArt").equals("alternate")&&first.getInt("qty")==2);
        require(pages.call("view","empty",0,2).getJSONArray("cards").length()==0);
        require(pages.call("view","all",0,2)==full&&full.getJSONArray("cards").length()==2);
        require(calls.get(calls.size()-1).equals("bindView"));
        try{
            pages.call("view","bad",0,2);
            throw new AssertionError("Ignored a core error");
        }catch(IOException expected){require(expected.getMessage().equals("Invalid view"));}
        calls.clear();
        pages.call("view","deck",1,2);
        pages.call("view","other deck",1,2);
        pages.call("view","all",0,2);
        require(calls.equals(Arrays.asList("view","view","view")));
        calls.clear();
        pages.call("view","missing",0,2);
        require(calls.equals(Arrays.asList("catalogIds","view")));
        for(String mutation:Arrays.asList("side","step","printing","switch","catalogApply","merge","prepare")){
            calls.clear();
            pages.call("startView","all",0,2);
            pages.call("view","sort",0,2);
            pages.call(mutation,"",0,2);
            require(pages.call("view","all",0,2)!=full);
            require(calls.equals(Arrays.asList("startView","catalogIds",mutation,"view")));
        }
        System.out.println("Catalog filtering, edit invalidation and eviction passed.");
    }
}
