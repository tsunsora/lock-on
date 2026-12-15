package app.lockon.rustlab;

import android.content.ClipData;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

/** The view state is per deck and per tab. Reordering the library cannot point a tab at another deck. */
final class DeckTabs {
    private final MainActivity a;
    private final Map<String,Position> views=new HashMap<>();
    private final Set<String> open=new LinkedHashSet<>();
    private final HorizontalScrollView strip;
    private final LinearLayout chips;
    String key="";
    private JSONArray ids=new JSONArray();
    private JSONArray names=new JSONArray();
    private static final class Position {
        String query;
        android.os.Parcelable scroll;
        JSONObject filters;
    }
    DeckTabs(MainActivity owner,LinearLayout root){
        a=owner;
        strip=new HorizontalScrollView(a);chips=a.box(false);strip.addView(chips);
        strip.setVisibility(View.GONE);root.addView(strip,a.F,a.W);
    }
    void remember(){
        if(key.isEmpty())return;
        Position p=new Position();p.query=a.search.getText().toString();
        // GridView's selection is not its scroll position in touch mode.
        p.scroll=a.list.onSaveInstanceState();
        p.filters=a.tools.currentFilters();
        views.put(key+(a.inDeck?":deck":":cards"),p);
    }
    void restore(boolean deck){
        Position p=views.get(key+(deck?":deck":":cards"));
        String query=p==null?"":p.query;
        boolean switched=a.inDeck!=deck;
        a.inDeck=deck;a.tabs();
        a.getPreferences(0).edit().putBoolean("editor",deck).apply();
        if(!android.text.TextUtils.equals(a.search.getText(),query))a.search.setText(query);
        a.search.setSelection(query.length());a.search.removeCallbacks(a.filter);
        JSONObject f=p==null?a.tools.defaults():p.filters;
        a.tools.setFilters(f);
        JSONObject view=CatalogTools.put(CatalogTools.put(new JSONObject(),"query",query),"filters",f);
        a.apply("view",view.toString(),deck?1:0,()->{
            if(p!=null)a.list.onRestoreInstanceState(p.scroll);
            if(switched)a.arrive(a.list.getVisibility()==View.VISIBLE?a.list:a.empty,deck?18:-18);
        });
    }
    private boolean sameTabs(JSONArray next,JSONArray labels){
        if(ids.length()!=next.length()||!key.equals(next.optString(a.active)))return false;
        for(int i=0;i<ids.length();i++){
            if(!ids.optString(i).equals(next.optString(i))||!names.optString(i).equals(labels.optString(i)))return false;
        }
        return true;
    }
    void update(JSONObject page){
        JSONArray next=page.optJSONArray("ids"),labels=page.optJSONArray("names");
        if(sameTabs(next,labels))return;
        String previous=key;
        ids=next;names=labels;
        key=ids.optString(a.active);
        Set<String> valid=new HashSet<>();
        for(int i=0;i<ids.length();i++)valid.add(ids.optString(i));
        open.retainAll(valid);open.add(key);
        while(open.size()>6){
            for(String id:new ArrayList<>(open))if(!id.equals(key)){open.remove(id);break;}
        }
        views.keySet().removeIf(k->!open.contains(k.substring(0,k.lastIndexOf(':'))));
        chips.removeAllViews();
        for(String id:open)for(int i=0;i<ids.length();i++)if(id.equals(ids.optString(i))){
            final int index=i;
            TextView chip=a.button(names.optString(i),v->{if(a.ready&&!id.equals(key))a.send("switch","",index);});
            chip.setSingleLine();chip.setMaxWidth(a.dp(185));chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
            chip.setTextSize(13);chip.setMinHeight(a.dp(44));chip.setTextColor(id.equals(key)?a.MINT:a.SUB);
            chip.setBackground(id.equals(key)?a.pill(a.BLUE,12):null);
            chip.setOnLongClickListener(v->{
                if(id.equals(key))return false;
                open.remove(id);chips.removeView(v);if(open.size()<2)strip.setVisibility(View.GONE);
                return true;
            });
            chips.addView(chip);
        }
        strip.setVisibility(open.size()>1?View.VISIBLE:View.GONE);
        if(!previous.isEmpty()&&!previous.equals(key)){
            a.arrive(a.title,10);
            if(a.inDeck)a.arrive(a.list,18);
        }
    }
    void cycle(int direction){
        if(ids.length()>1&&a.ready)a.send("switch","",(a.active+direction+ids.length())%ids.length());
    }
    // Only local drag state is accepted. Other apps cannot inject card IDs.
    void drag(View source,JSONObject card){
        if(!a.ready||!a.editable)return;
        String number=card.optString("id");
        LinearLayout targets=a.box(false);
        String[] actions=a.inDeck?new String[]{"To deck","To side","Remove one"}:new String[]{"Add to deck","Add to side"};
        for(int i=0;i<actions.length;i++){
            final int index=i;
            TextView target=a.button(actions[i],null);targets.addView(target,a.flex());
            target.setOnDragListener((v,e)->{
                if(e.getLocalState()!=card)return false;
                switch(e.getAction()){
                    case DragEvent.ACTION_DRAG_ENTERED:v.setBackground(a.pill(a.BLUE,12));break;
                    case DragEvent.ACTION_DRAG_EXITED:v.setBackground(a.pill(a.PANEL,12));break;
                    case DragEvent.ACTION_DROP:
                        if(!a.ready)return false;
                        if(!a.inDeck)a.send(index==0?"adjust":"side",number,1);
                        else if(index==2)a.send(card.optInt("qty")>0?"adjust":"side",number,-1);
                        else a.send("move",number,index==0?-1:1);
                        break;
                    case DragEvent.ACTION_DRAG_ENDED:a.dropZone.removeAllViews();a.dropZone.setVisibility(View.GONE);break;
                }
                return true;
            });
        }
        a.dropZone.removeAllViews();a.dropZone.addView(targets,a.F,a.W);a.dropZone.setVisibility(View.VISIBLE);
        a.dropZone.post(()->{
            if(!source.startDragAndDrop(ClipData.newPlainText("Card",number),new View.DragShadowBuilder(source),card,0)){
                a.dropZone.removeAllViews();a.dropZone.setVisibility(View.GONE);
            }
        });
    }
}
