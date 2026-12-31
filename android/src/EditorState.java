package app.lockon.rustlab;

import android.content.ClipData;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

/** One active editor, with independent Deck, Add cards and standalone catalog positions. */
final class EditorState {
    private final MainActivity a;
    private static final String CATALOG="catalog", DECK="deck", ADD="add";
    private final Map<String,Position> views=new HashMap<>();
    final Map<String,String> printings=new HashMap<>();
    String key="";

    EditorState(MainActivity owner){a=owner;}

    static final class Saved {
        final Map<String,Position> views;
        final Map<String,String> printings;
        final DeckDrafts drafts;
        final String key;
        Saved(EditorState state){
            drafts=state.a.drafts;
            printings=new HashMap<>(state.printings);
            views=new HashMap<>(state.views);
            key=state.key;
        }
    }
    Saved save(){remember();return new Saved(this);}
    void retain(Saved saved){
        if(saved==null)return;
        printings.putAll(saved.printings);
        key=saved.key;
        views.putAll(saved.views);
    }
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
            views.put(a.inDeck?DECK:ADD,capture());
    }
    private Position position(String id,boolean deck,boolean catalog){
        String slot=catalog?CATALOG:deck?DECK:ADD;
        Position p=views.get(slot);
        if(p!=null&&p.id.equals(id))return p;
        if(p!=null&&catalog){
            // A catalog position must never override the selection of a newer deck.
            Position current=new Position(id,p.filters);
            current.query=p.query;current.scroll=p.scroll;current.grid=p.grid;
            return current;
        }
        p=new Position(id,a.tools.defaults(!deck&&!catalog));
        p.grid=deck?a.enabled("settings.deckAsCards",!a.shortLandscape()):a.getPreferences(0).getBoolean("grid",!a.shortLandscape());
        return p;
    }
    Position initial(String selected,boolean deck,boolean catalog){
        return position(key.isEmpty()?selected:key,deck,catalog);
    }
    void defaultsChanged(String setting){
        // Changing the deck layout must not reset either catalog's filters,
        // custom sort or saved scroll position.
        if(setting.equals("settings.deckAsCards")){
            boolean grid=a.enabled(setting,!a.shortLandscape());
            Position deck=views.get(DECK);
            if(deck!=null&&deck.grid!=grid){deck.grid=grid;deck.scroll=null;}
            a.phone.browser.deckLayout(grid);
            return;
        }
        for(Map.Entry<String,Position> entry:views.entrySet()){
            boolean add=entry.getKey().equals(ADD);
            if(entry.getKey().equals(DECK)||!add&&setting.equals("settings.autoDeckColors"))continue;
            Position p=entry.getValue();
            if(setting.equals("settings.cardSort")){
                CatalogTools.put(p.filters,"sort",a.tools.defaults(add).optInt("sort"));
            }else{
                boolean auto=a.enabled(setting,true);
                CatalogTools.put(p.filters,"deck_colors",auto);
                if(auto)p.filters.remove("colors");
            }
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
        views.put(deck?DECK:ADD,other);
    }
    Position destination(String id){return position(id,true,false);}
    // Bind controls before the single destination page is rendered. Restore the
    // scroll position only after GridView has received the matching dataset.
    Runnable bind(Position p,boolean deck){
        a.inDeck=deck;a.phone.browser.bind(p);
        if(!android.text.TextUtils.equals(a.search.getText(),p.query))a.search.setText(p.query);
        a.search.setSelection(p.query.length());a.search.removeCallbacks(a.filter);
        a.tools.setFilters(p.filters);
        return ()->{
            if(p.scroll!=null)a.list.onRestoreInstanceState(p.scroll);
        };
    }
    void restore(boolean deck){
        Position p=position(key,deck,a.phone.catalog());
        Runnable scroll=bind(p,deck);
        a.phone.browser.await();
        a.apply("view",p.view(),deck?1:0,scroll);
    }
    void update(JSONObject page){
        String next=page.optString("deckId");
        if(key.equals(next))return;
        // Drop the old editor only after Rust accepts the new selection.
        views.remove(DECK);
        views.remove(ADD);
        printings.clear();
        key=next;
    }
    // Only local drag state is accepted. Other apps cannot inject card IDs.
    void drag(View source,JSONObject card){
        if(!a.ready||!a.editable)return;
        String number=card.optString("id");
        LinearLayout targets=a.box(false);
        String[] actions=a.inDeck?new String[]{"To deck","To side","Remove one"}:new String[]{"Add to deck","Add to side"};
        for(int i=0;i<actions.length;i++){
            final int index=i;
            TextView target=a.button(actions[i],null);EditorPages.split(targets,target,8);
            target.setOnDragListener((v,e)->{
                if(e.getLocalState()!=card)return false;
                switch(e.getAction()){
                    case DragEvent.ACTION_DRAG_ENTERED:v.setBackground(a.pill(a.SELECTED,12));break;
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
