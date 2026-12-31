package app.lockon.rustlab;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

import static app.lockon.rustlab.MainActivity.*;

/** At tablet widths the search stays mounted while the right pane changes. */
final class WideEditor {
    private final MainActivity a;
    final LinearLayout root;
    private final LinearLayout right, deck, tabs;
    private final FrameLayout page;
    private final MainActivity.CardGrid list;
    private final TextView empty;
    private final MainActivity.PressButton style;
    private final Runnable resize;
    private final List<JSONObject> shown=new ArrayList<>();
    private final String[] sections={"DECK","ANALYSIS","TEST","MATCHES","VERSIONS","EXPORT","TEXT"};
    private final String[] titles={"Deck","Analysis","Test","Matches","Versions","Export","Edit as text"};
    private final String[] icons={"decks","chart","play","trophy","versions","export","text"};
    private final TextView[] targets=new TextView[2];
    private float fraction;
    private String section="";
    String deckId="";
    private String displayedDeck="";
    private boolean grid;
    private Boolean gridIcon;
    boolean side;
    private int request;
    private JSONArray cards=new JSONArray(), sideCards=new JSONArray();
    private final BaseAdapter adapter=new BaseAdapter(){
        public int getCount(){return shown.size();}
        public int getViewTypeCount(){return 2;}
        public int getItemViewType(int i){return grid?0:1;}
        public JSONObject getItem(int i){return shown.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View old,ViewGroup parent){
            MainActivity.Row item=old==null?a.new Row(grid,true):(MainActivity.Row)old;
            item.bind(getItem(i),list.getColumnWidth());return item;
        }
    };
    WideEditor(MainActivity owner,View catalog,Runnable resize){
        a=owner;this.resize=resize;
        grid=a.enabled("settings.deckAsCards",true);
        fraction=a.getPreferences(0).getFloat("splitWidth",.58f);
        root=a.box(false);root.setPadding(0,a.dp(6),0,0);
        right=EditorPages.column(a);
        right.setBackground(a.pill((INK&0xffffff)|0x07000000,16));
        root.addView(right,new LinearLayout.LayoutParams(0,F,1));
        FrameLayout divider=new FrameLayout(a);
        View grip=new View(a);grip.setBackground(a.pill((SUB&0xffffff)|0x99000000,4));
        divider.addView(grip,new FrameLayout.LayoutParams(a.dp(4),a.dp(64),Gravity.CENTER));
        root.addView(divider,0,new LinearLayout.LayoutParams(a.dp(48),F));
        divider.setContentDescription("Adjust panel width. Tap to reset.");
        divider.setOnClickListener(v->{fraction=.58f;resize(true);});
        divider.setOnTouchListener(new View.OnTouchListener(){
            float start;boolean moved;
            public boolean onTouch(View v,MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:start=e.getRawX();moved=false;return true;
                    case MotionEvent.ACTION_MOVE:
                        if(!moved&&Math.abs(e.getRawX()-start)<a.dp(4))return true;
                        moved=true;int[] origin=new int[2];root.getLocationOnScreen(origin);
                        fraction=(e.getRawX()-origin[0]-v.getWidth()*.5f)/Math.max(1,root.getWidth());
                        fraction=leftWidth(root.getWidth())/(float)root.getWidth();resize(false);return true;
                    case MotionEvent.ACTION_UP:if(!moved)v.performClick();else resize(true);return true;
                    default:return true;
                }
            }
        });
        attach(catalog);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol)root.post(()->resize(false));});
        tabs=a.box(false);tabs.setPadding(a.dp(8),0,a.dp(8),0);
        for(int i=0;i<sections.length;i++){
            String id=sections[i];TextView button=a.iconButton(icons[i],titles[i],v->a.openSection(id));
            SelectionMark.tab(a,button);
            button.setTooltipText(titles[i]);tabs.addView(button,new LinearLayout.LayoutParams(0,a.dp(48),1));
        }
        right.addView(tabs,F,W);
        page=new FrameLayout(a);right.addView(page,new LinearLayout.LayoutParams(F,0,1));
        list=a.new CardGrid();
        deck=EditorPages.column(a);LinearLayout row=a.box(false);
        row.setPadding(a.dp(8),a.dp(8),a.dp(8),a.dp(4));
        for(int i=0;i<2;i++){
            boolean choice=i==1;
            targets[i]=a.button("",v->{
                boolean changed=side!=choice;
                side=choice;showCards();list.setSelection(0);
                if(changed)showResults();
            });
            SelectionMark.tab(a,targets[i]);
            targets[i].setFontFeatureSettings("tnum");
            EditorPages.split(row,targets[i],8);
        }
        style=a.iconButton("list","Deck list view",v->{
            setGrid(!grid);
            if(!shown.isEmpty())showResults();
        });
        LinearLayout.LayoutParams viewSpace=new LinearLayout.LayoutParams(a.dp(48),a.dp(48));
        viewSpace.setMarginStart(a.dp(8));
        row.addView(style,viewSpace);deck.addView(row,F,W);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setHorizontalSpacing(a.dp(8));list.setVerticalSpacing(a.dp(8));
        list.setPadding(a.dp(8),a.dp(6),a.dp(8),a.dp(10));list.setAdapter(adapter);
        list.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol)list.post(this::columns);});
        deck.addView(list,new LinearLayout.LayoutParams(F,0,1));
        empty=a.text("",16,SUB,false);empty.setGravity(Gravity.CENTER);
        deck.addView(empty,new LinearLayout.LayoutParams(F,0,1));empty.setVisibility(View.GONE);
        deck.setOnDragListener((v,event)->{
            if(!(event.getLocalState() instanceof JSONObject))return false;
            if(event.getAction()==DragEvent.ACTION_DROP&&a.ready)
                a.send(side?"side":"adjust",((JSONObject)event.getLocalState()).optString("id"),1);
            return true;
        });
    }
    void attach(View catalog){
        if(catalog.getParent()!=null)((ViewGroup)catalog.getParent()).removeView(catalog);
        root.addView(catalog,0,new LinearLayout.LayoutParams(leftWidth(a.getResources().getDisplayMetrics().widthPixels),F));
    }
    void setGrid(boolean value){
        if(grid!=value)list.changeLayout(adapter,()->{grid=value;columns();});
    }
    int leftWidth(int total){
        return Math.max(a.dp(360),Math.min(total-a.dp(360+48),Math.round(total*fraction)));
    }
    private void resize(boolean save){
        if(root.getChildCount()!=3||root.getWidth()==0)return;
        View left=root.getChildAt(0);
        int w=leftWidth(root.getWidth());
        if(left.getLayoutParams().width!=w){left.getLayoutParams().width=w;left.requestLayout();}
        resize.run();
        if(save)a.getPreferences(0).edit().putFloat("splitWidth",fraction).apply();
    }
    private void columns(){
        int count=grid?BrowserPage.editorColumns(a,list.getWidth(),list.getPaddingLeft()):1;
        list.setNumColumns(count);
        if(gridIcon==null||gridIcon!=grid){
            gridIcon=grid;style.symbol(a.icon(grid?"list":"grid",INK));
            style.setContentDescription(grid?"Deck list view":"Deck grid view");
            style.setTooltipText(style.getContentDescription());
        }
    }
    void show(String target){
        String previous=section;
        section=target.equals("ADD")?"DECK":target;
        for(int i=0;i<sections.length;i++){
            boolean on=section.equals(sections[i]);
            MainActivity.PressButton button=(MainActivity.PressButton)tabs.getChildAt(i);
            if(button.getTag()!=null&&button.isSelected()==on)continue;
            button.setTag(on);button.setSelected(on);
            button.symbol(a.icon(icons[i],on?MINT:SUB));
        }
        page.removeAllViews();
        if(section.equals("DECK")){
            page.addView(deck,F,F);refreshDeck();
            if(target.equals("ADD"))a.search.requestFocus();
        }else page.addView(section.equals("EXPORT")||section.equals("TEXT")?
            ExchangeTools.page(a,section):EditorPages.page(a,section),F,F);
        if(!previous.isEmpty()&&!previous.equals(section))a.arrive(page);
    }
    void changed(String target){
        if(section.equals("DECK")||section.equals("TEXT"))return;
        show(target);
    }
    void refreshDeck(){
        if(!section.equals("DECK"))return;
        // The header already names the new deck. Keep the old rows out of
        // sight and out of reach until their replacement arrives.
        if(!a.editorState.key.equals(displayedDeck))deck.setVisibility(View.INVISIBLE);
        int serial=++request;
        a.query("deckPane","",0,reply->{
            if(serial!=request||!reply.optString("id").equals(a.editorState.key))return;
            boolean swapped=!reply.optString("id").equals(displayedDeck);
            boolean wasEmpty=shown.isEmpty();
            cards=reply.optJSONArray("cards");
            sideCards=BrowserPage.sideCards(reply);
            showCards();
            if(swapped)list.setSelection(0);
            deck.setVisibility(View.VISIBLE);
            if(deck.isShown()&&!displayedDeck.isEmpty()&&(swapped||wasEmpty!=shown.isEmpty()))showResults();
            displayedDeck=reply.optString("id");
        });
    }
    private void showResults(){
        if(shown.isEmpty())a.arrive(empty);else list.revealCards();
    }
    private void showCards(){
        int count=0,other=0;
        shown.clear();
        for(int i=0;i<cards.length();i++){
            JSONObject c=cards.optJSONObject(i);
            count+=c.optInt("qty");other+=c.optInt("side");
            if(!side&&c.optInt("qty")>0)shown.add(c);
        }
        if(side)for(int i=0;i<sideCards.length();i++)shown.add(sideCards.optJSONObject(i));
        for(int i=0;i<2;i++){
            boolean selected=side==(i==1);
            targets[i].setText(i==1?"Side  "+other:"Main  "+count);
            targets[i].setSelected(selected);
            targets[i].setContentDescription(i==1?"Show side deck, "+other+" cards":"Show main deck, "+count+" cards");
            targets[i].setTextColor(selected?MINT:SUB);
        }
        empty.setText(side?"Your side deck is empty":"Add cards from the catalog");
        empty.setVisibility(shown.isEmpty()?View.VISIBLE:View.GONE);
        list.setVisibility(shown.isEmpty()?View.GONE:View.VISIBLE);
        columns();adapter.notifyDataSetChanged();
    }
}
