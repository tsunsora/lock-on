package app.lockon.rustlab;

import java.util.HashMap;
import java.util.Map;

/** Unsaved text follows the deck across tabs and Activity recreation, outside the library and backups. */
final class DeckDrafts {
    private final Map<String,Entry> lists=new HashMap<>();

    final class Entry {
        final String deck,source;
        String text;
        int start,end,scroll;
        private Entry(String deck,String source){this.deck=deck;this.source=source;}
        void edit(String changed){
            text=changed;
            lists.put(deck,this);
        }
        void position(int from,int to,int y){
            if(text==null)return;
            start=Math.max(0,Math.min(text.length(),from));
            end=Math.max(0,Math.min(text.length(),to));
            scroll=Math.max(0,y);
        }
        void clear(){
            lists.remove(deck,this);
            text=null;
        }
        void applied(String reviewed){
            // A delayed save must never clear a newer edit or a different deck.
            if(reviewed.equals(text))clear();
        }
    }
    Entry open(String deck,String source,String saved){
        Entry existing=lists.get(deck);
        if(existing!=null){
            if(!saved.equals(existing.text))return existing;
            existing.clear();
        }
        return new Entry(deck,source);
    }
}
