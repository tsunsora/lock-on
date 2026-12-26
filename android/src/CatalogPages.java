package app.lockon.rustlab;

import java.io.IOException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import org.json.*;

/** Only used on the serial JNI worker. Keep at most two ordinary pages. */
final class CatalogPages {
    interface Core { String request(String op,String arg,int n); }
    private final Core core;
    private final LinkedHashMap<String,JSONObject> pages=new LinkedHashMap<>(4,.75f,true);
    private String fullKey;
    private HashMap<String,JSONObject> tiles;

    CatalogPages(Core core){this.core=core;}

    private JSONObject request(String op,String arg,int n)throws IOException,JSONException{
        JSONObject reply=new JSONObject(core.request(op,arg,n));
        if(reply.has("error"))throw new IOException(reply.getString("error"));
        return reply;
    }

    JSONObject call(String op,String arg,int n,int catalogSize)throws IOException,JSONException{
        String key=op.equals("view")||op.equals("startView")?n+":"+arg:null;
        if(op.equals("view")){
            JSONObject hit=pages.get(key);
            if(hit!=null){
                // Future edits depend on the query, filters and deck-only mode.
                request("bindView",arg,n);
                return hit;
            }
            if(n==0&&fullKey!=null){
                JSONObject full=pages.get(fullKey);
                JSONArray ids=request("catalogIds",arg,n).getJSONArray("matches");
                JSONArray cards=new JSONArray();
                for(int i=0;i<ids.length();i++){
                    JSONObject tile=tiles.get(ids.getString(i));
                    if(tile==null)break;
                    cards.put(tile);
                }
                if(cards.length()==ids.length()){
                    // Keep the existing page intact while the UI still displays it.
                    JSONObject page=new JSONObject();
                    for(Iterator<String> it=full.keys();it.hasNext();){
                        String field=it.next();
                        if(!field.equals("cards"))page.put(field,full.get(field));
                    }
                    return page.put("cards",cards);
                }
                clear(); // An unknown ID requires a fresh, complete reply.
            }
        }else if(!op.equals("library")&&!op.equals("cardInfo")&&!op.equals("deckPane")){
            // Invalidate before any change, including a compact quantity reply
            // that can modify a shared row on the UI thread.
            clear();
        }
        JSONObject reply=request(op,arg,n);
        if(key==null)return reply;
        JSONArray cards=reply.getJSONArray("cards");
        if(cards.length()>1500)return reply;
        if(pages.size()==2){
            String oldest=pages.keySet().iterator().next();
            pages.remove(oldest);
            if(oldest.equals(fullKey)){fullKey=null;tiles=null;}
        }
        pages.put(key,reply);
        if(n==0&&cards.length()==catalogSize){
            HashMap<String,JSONObject> index=new HashMap<>();
            for(int i=0;i<cards.length();i++){
                JSONObject card=cards.getJSONObject(i);
                index.put(card.getString("id"),card);
            }
            if(index.size()==catalogSize){fullKey=key;tiles=index;}
        }
        return reply;
    }
    private void clear(){pages.clear();fullKey=null;tiles=null;}
}
