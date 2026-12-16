package app.lockon.rustlab;

import android.content.ClipData;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

/** The view state is per deck and per tab. Reordering the library cannot point a tab at another deck. */
final class DeckTabs {
    private final MainActivity a;
    private final Map<String,Position> views=new HashMap<>();
    private Set<String> retained;
    final Map<String,String> printings=new HashMap<>();
    private static final String CATALOG=":browser";
    static final class Saved {
        final Map<String,Position> views;
        final Set<String> open;
        final Map<String,String> printings;
        final String key;
        Saved(DeckTabs tabs){
            printings=new HashMap<>(tabs.printings);
            views=new HashMap<>(tabs.views);open=new LinkedHashSet<>(tabs.open.keySet());key=tabs.key;
        }
    }
    Saved save(){remember();return new Saved(this);}
    private String retainedKey="";
    void retain(Saved saved){
        if(saved==null)return;
        printings.putAll(saved.printings);
        retainedKey=saved.key;
        retained=saved.open;views.putAll(saved.views);
    }
    private final Map<String,TextView> open=new LinkedHashMap<>();
    private final HorizontalScrollView strip;
    private final LinearLayout chips;
    private final View marker;
    private boolean reveal;
    private int arrival;
    String key="";
    private JSONArray ids=new JSONArray();
    private JSONArray names=new JSONArray();
    static final class Position {
        final String id;
        String query="";
        android.os.Parcelable scroll;
        JSONObject filters;
        boolean grid=true, side;
        String category="";
        Position(String id,JSONObject filters){this.id=id;this.filters=filters;}
        String view(){
            JSONObject v=CatalogTools.put(new JSONObject(),"id",id);
            return CatalogTools.put(CatalogTools.put(v,"query",query),"filters",filters).toString();
        }
    }
    DeckTabs(MainActivity owner,LinearLayout root){
        a=owner;
        chips=a.box(false);
        marker=new View(a);
        marker.setBackground(a.pill(a.BLUE,12));
        // Lay out the plate under the selected label. ChangeBounds then moves
        // both edges to their new positions without stretching the text.
        FrameLayout rail=new FrameLayout(a){
            @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
                super.onLayout(changed,l,t,r,b);
                TextView selected=open.get(key);
                if(selected!=null)marker.layout(selected.getLeft(),0,selected.getRight(),getHeight());
            }
        };
        rail.addView(marker,0,0);
        rail.addView(chips,a.W,a.W);
        strip=new HorizontalScrollView(a){
            @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
                super.onLayout(changed,l,t,r,b);
                if(!reveal&&!changed)return;
                reveal=false;
                int x=Math.max(marker.getRight()-getWidth(),Math.min(getScrollX(),marker.getLeft()));
                if(x==getScrollX())return;
                if(a.motion()&&!changed)smoothScrollTo(x,0);
                else scrollTo(x,0);
            }
        };
        strip.addView(rail,a.W,a.W);
        LinearLayout.LayoutParams row=new LinearLayout.LayoutParams(a.F,a.W);
        row.setMargins(a.dp(12),0,a.dp(12),a.dp(4));
        strip.setVisibility(View.GONE);root.addView(strip,row);
    }
    Position capture(){
        Position p=new Position(key,a.tools.currentFilters());p.query=a.search.getText().toString();
        // GridView's selection is not its scroll position in touch mode.
        p.scroll=a.list.onSaveInstanceState();
        p.grid=a.grid;p.side=a.phone.browser.side;p.category=a.phone.browser.category;
        return p;
    }
    void remember(){
        if(a.phone.catalog())views.put(CATALOG,capture());
        else if(a.phone.editor()&&!key.isEmpty()&&(a.phone.wide()||a.phone.browser.browsing()))
            views.put(key+(a.inDeck?":deck":":cards"),capture());
    }
    private Position position(String id,boolean deck,boolean catalog){
        String slot=catalog?CATALOG:id+(deck?":deck":":cards");
        Position p=views.get(slot);
        if(p!=null){
            if(!catalog||p.id.equals(id))return p;
            // A catalog position must never override the selection of a newer deck.
            Position current=new Position(id,p.filters);
            current.query=p.query;current.scroll=p.scroll;current.grid=p.grid;
            return current;
        }
        p=new Position(id,a.tools.defaults(!deck&&!catalog));
        p.grid=deck?a.enabled("settings.deckAsCards",true):a.getPreferences(0).getBoolean("grid",true);
        return p;
    }
    Position initial(String selected,boolean deck,boolean catalog){
        return position(retainedKey.isEmpty()?selected:retainedKey,deck,catalog);
    }
    void defaultsChanged(){
        for(Map.Entry<String,Position> entry:views.entrySet()){
            JSONObject defaults=a.tools.defaults(entry.getKey().endsWith(":cards"));
            Position p=entry.getValue();
            CatalogTools.put(p.filters,"sort",defaults.optInt("sort"));
            CatalogTools.put(p.filters,"deck_colors",defaults.optBoolean("deck_colors"));
            p.scroll=null;
        }
    }
    // The section is shared on a phone. Keep each page's search and scroll
    // independent, but never land on a different section after tapping Add cards.
    void selectSide(boolean side){
        boolean deck=!a.inDeck;
        Position other=position(key,deck,false);
        if(other.side==side)return;
        other.side=side;
        if(deck){other.category="";other.scroll=null;}
        views.put(key+(deck?":deck":":cards"),other);
    }
    Position destination(int index){return position(ids.optString(index),true,false);}
    // Bind controls before the single destination page is rendered. Restore the
    // scroll position only after GridView has received the matching dataset.
    Runnable bind(Position p,boolean deck){
        int fallback=a.inDeck==deck?0:deck?18:-18;
        a.inDeck=deck;a.phone.browser.bind(p);
        if(!android.text.TextUtils.equals(a.search.getText(),p.query))a.search.setText(p.query);
        a.search.setSelection(p.query.length());a.search.removeCallbacks(a.filter);
        a.tools.setFilters(p.filters);
        return ()->{
            int dx=arrival!=0?arrival:fallback;
            arrival=0;
            if(p.scroll!=null)a.list.onRestoreInstanceState(p.scroll);
            if(dx!=0)a.arrive(a.list.getVisibility()==View.VISIBLE?a.list:a.empty,dx);
        };
    }
    void restore(boolean deck){
        Position p=position(key,deck,a.phone.catalog());
        a.apply("view",p.view(),deck?1:0,bind(p,deck));
    }
    private boolean sameTabs(JSONArray next,JSONArray labels){
        if(ids.length()!=next.length()||!key.equals(next.optString(a.active)))return false;
        for(int i=0;i<ids.length();i++){
            if(!ids.optString(i).equals(next.optString(i))||!names.optString(i).equals(labels.optString(i)))return false;
        }
        return true;
    }
    private void transition(boolean visible){
        LinearLayout root=(LinearLayout)strip.getParent();
        if(!a.motion()){
            TransitionManager.endTransitions(strip);
            TransitionManager.endTransitions(root);
            return;
        }
        if(!strip.isLaidOut()&&!visible)return;
        if(visible!=(strip.getVisibility()==View.VISIBLE)){
            // Only the content between the header and bottom navigation moves.
            // Exclude the grid's rows so a strip reveal never captures the cards.
            ChangeBounds move=new ChangeBounds();
            for(int i=root.indexOfChild(strip)+1;i<root.getChildCount();i++)
                move.addTarget(root.getChildAt(i));
            TransitionSet change=new TransitionSet();
            change.addTransition(move.setDuration(140));
            change.addTransition(new Fade().addTarget(strip).setDuration(visible?140:90));
            change.setInterpolator(a.ease);
            change.excludeChildren(a.list,true);
            TransitionManager.beginDelayedTransition(root,change);
        }else if(visible){
            TransitionSet change=new TransitionSet();
            change.addTransition(new ChangeBounds().addTarget(marker).addTarget(TextView.class).setDuration(140));
            change.addTransition(new Fade(Fade.IN).setDuration(140));
            change.addTransition(new Fade(Fade.OUT).setDuration(90));
            change.setInterpolator(a.ease);
            TransitionManager.beginDelayedTransition(strip,change);
        }
    }
    private TextView chip(String id){
        TextView chip=a.button("",v->{
            if(!a.ready||id.equals(key))return;
            // Sync or a library reorder can change an existing chip's index.
            for(int i=0;i<ids.length();i++)if(id.equals(ids.optString(i))){
                a.send("switch","",i);return;
            }
        });
        chip.setSingleLine();chip.setMaxWidth(a.dp(185));chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.setTextSize(13*a.fontScale);chip.setMinHeight(a.dp(42));chip.setPadding(a.dp(14),0,a.dp(14),0);chip.setBackground(null);
        chip.setOnLongClickListener(v->{
            if(id.equals(key)||!a.ready)return false;
            Set<String> remaining=new LinkedHashSet<>(open.keySet());
            remaining.remove(id);
            show(remaining);
            return true;
        });
        return chip;
    }
    private void show(Set<String> next){
        boolean visible=a.phone.editor()&&next.size()>1;
        transition(visible);
        for(String id:new ArrayList<>(open.keySet()))if(!next.contains(id))chips.removeView(open.remove(id));
        views.keySet().removeIf(k->!k.equals(CATALOG)&&!next.contains(k.substring(0,k.lastIndexOf(':'))));
        for(String id:next){
            TextView label=open.get(id);
            if(label==null){
                label=chip(id);
                open.put(id,label);
                chips.addView(label);
            }
            for(int i=0;i<ids.length();i++)if(id.equals(ids.optString(i))){
                label.setText(names.optString(i));break;
            }
            label.setSelected(id.equals(key));
            label.setTextColor(id.equals(key)?a.MINT:a.SUB);
        }
        reveal=visible;
        strip.setVisibility(visible?View.VISIBLE:View.GONE);
        chips.requestLayout();
    }
    void update(JSONObject page){
        JSONArray next=page.optJSONArray("ids"),labels=page.optJSONArray("names");
        if(sameTabs(next,labels))return;
        String previous=key;
        ids=next;names=labels;
        key=ids.optString(a.active);
        Set<String> valid=new HashSet<>();
        for(int i=0;i<ids.length();i++)valid.add(ids.optString(i));
        Set<String> tabs=new LinkedHashSet<>(retained==null?open.keySet():retained);
        retained=null;
        tabs.retainAll(valid);
        if(!previous.isEmpty()&&!previous.equals(key)){
            List<String> before=new ArrayList<>(open.keySet());
            int direction=open.containsKey(key)&&before.indexOf(key)<before.indexOf(previous)?-1:1;
            a.arrive(a.title,direction*10);
            arrival=direction*18;
        }
        show(tabs);
    }
    void openActive(){
        if(key.isEmpty()||open.containsKey(key))return;
        Set<String> tabs=new LinkedHashSet<>(open.keySet());
        tabs.add(key);
        if(tabs.size()>6)tabs.remove(tabs.iterator().next());
        show(tabs);
    }
    void visible(boolean editor){
        strip.setVisibility(editor&&open.size()>1?View.VISIBLE:View.GONE);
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
                        else if(index==2)a.send(a.phone.browser.side?"side":"adjust",number,-1);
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
