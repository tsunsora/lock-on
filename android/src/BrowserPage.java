package app.lockon.rustlab;

import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;
import org.json.*;

/** The catalog and Add cards share a recycled grid, but never a search or deck mutation target. */
final class BrowserPage {
    private static final String[] COLORS={"BLUE","GREEN","RED","WHITE","PURPLE"};
    private static final int[] TINTS={0xff488af1,0xff42b579,0xffef6459,0xffe6e8f2,0xffaa88f1};
    private static final String[] KINDS={"UNIT","PILOT","COMMAND","BASE","RESOURCE"};
    private static final String[] TYPES={"Unit","Pilot","Command","Base","Resource"};
    private final MainActivity a;
    final LinearLayout root,content;
    private final FrameLayout hero;
    private final LinearLayout toolbar,deckBar,quick,searchRow,gridPage,sideTarget;
    private final HorizontalScrollView quickRail,deckRail;
    private final TextView legal,clear,deckSort,catalogSort;
    private final TextView[] targets=new TextView[2];
    private final MainActivity.PressButton view,deckView,quickView;
    private final ImageView cover;
    private final View fill;
    private final LinearLayout emptyBox;
    private final TextView emptyAction;
    private final Map<String,TextView> choices=new LinkedHashMap<>();
    private JSONArray visible=new JSONArray();
    private Boolean gridIcon;
    private int fillTint;
    private String status="";
    private boolean editor,typing;
    private String section="CARDS";
    private JSONArray colors=new JSONArray();
    private int lastCapacity=-1, width, colorLimit=2;
    private final TextView problem;
    private WideEditor split;
    boolean companionSide(){return split!=null&&split.side;}
    boolean offColor(JSONArray cardColors){
        if(cardColors==null)return false;
        int size=colors.length();
        for(int i=0;i<cardColors.length();i++)if(!contains(colors,cardColors.optString(i)))size++;
        return size>colorLimit;
    }
    boolean side;
    String category="";
    int size(){return visible.length();}
    JSONObject item(int i){return visible.optJSONObject(i);}
    boolean browsing(){return !editor||section.equals("DECK")||section.equals("ADD");}
    private int dp(int n){return a.dp(n);}
    private LinearLayout.LayoutParams wide(){return new LinearLayout.LayoutParams(a.F,a.W);}
    private LinearLayout.LayoutParams stretch(){return new LinearLayout.LayoutParams(a.F,0,1);}
    private HorizontalScrollView rail(LinearLayout row){
        HorizontalScrollView scroller=new HorizontalScrollView(a);
        scroller.setHorizontalScrollBarEnabled(false);scroller.addView(row,a.W,a.W);
        scroller.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        return scroller;
    }
    BrowserPage(MainActivity owner){
        a=owner;
        root=a.box(true);root.setGravity(Gravity.TOP);
        hero=new FrameLayout(a);
        cover=new ImageView(a);cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.addView(cover,new FrameLayout.LayoutParams(dp(168),a.F,Gravity.END));
        View fade=new View(a);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{a.BG,(a.BG&0xffffff)|0xb8000000,(a.BG&0xffffff)|0xae000000}));
        hero.addView(fade,new FrameLayout.LayoutParams(dp(168),a.F,Gravity.END));
        LinearLayout header=a.box(true);header.setGravity(Gravity.TOP);
        LinearLayout line=a.box(false);
        line.setPadding(dp(2),0,dp(4),0);
        line.addView(a.iconButton("back","Back to decks",v->a.showPage("DECKS")));
        a.title=a.heading("",20);a.title.setSingleLine();a.title.setEllipsize(TextUtils.TruncateAt.END);
        Drawable pencil=a.icon("edit",a.SUB);pencil.setBounds(0,0,dp(16),dp(16));
        a.title.setCompoundDrawables(null,null,pencil,null);
        a.title.setCompoundDrawablePadding(dp(8));a.title.setOnClickListener(v->DeckTools.metadata(a));
        LinearLayout.LayoutParams titleSpace=new LinearLayout.LayoutParams(0,dp(48),1);
        titleSpace.rightMargin=dp(14);line.addView(a.title,titleSpace);
        line.addView(a.iconButton("export","Export deck",v->a.openSection("EXPORT")));
        line.addView(a.iconButton("more","Deck options",v->DeckTools.menu(a)));
        header.addView(line,a.F,dp(50));
        LinearLayout status=a.box(false);status.setPadding(dp(16),0,dp(14),dp(8));
        a.count=a.text("",14,a.INK,true);status.addView(a.count);
        FrameLayout track=new FrameLayout(a);
        track.setBackground(a.pill(a.BLUE,4));track.setClipToOutline(true);
        fill=new View(a);fill.setPivotX(0);track.addView(fill,a.F,a.F);
        LinearLayout.LayoutParams span=new LinearLayout.LayoutParams(0,dp(5),1);
        span.setMargins(dp(12),0,dp(12),0);status.addView(track,span);
        legal=a.text("",12,a.MINT,true);legal.setGravity(Gravity.CENTER);
        legal.setPadding(dp(8),0,dp(8),0);
        legal.setCompoundDrawablePadding(dp(4));legal.setBackground(a.pill(a.BLUE,10));
        status.addView(legal,a.W,dp(26));status.setOnClickListener(v->a.check());a.interactive(status,10);
        status.setContentDescription("Check deck rules");
        header.addView(status,a.F,a.W);hero.addView(header,a.F,a.W);root.addView(hero,a.F,dp(84));
        problem=a.text("",13,a.DANGER,false);problem.setMaxLines(2);
        problem.setEllipsize(TextUtils.TruncateAt.END);
        problem.setCompoundDrawables(a.inlineIcon("alert",a.DANGER),null,a.inlineIcon("chev",a.SUB),null);
        problem.setCompoundDrawablePadding(dp(8));
        problem.setPadding(dp(16),dp(4),dp(12),dp(8));
        problem.setOnClickListener(v->a.openSection("ANALYSIS"));
        problem.setVisibility(View.GONE);root.addView(problem,a.F,a.W);
        a.openDecks=new DeckTabs(a,root);
        content=a.box(true);content.setGravity(Gravity.TOP);root.addView(content,stretch());
        gridPage=a.box(true);gridPage.setGravity(Gravity.TOP);
        toolbar=a.box(false);toolbar.setPadding(dp(16),dp(5),dp(6),dp(4));
        toolbar.addView(a.heading("Cards",24));
        a.label=a.text("",13,a.SUB,false);a.label.setPadding(dp(9),0,0,0);
        toolbar.addView(a.label,a.flex());
        catalogSort=a.button("",v->a.tools.chooseSort());
        catalogSort.setBackground(null);catalogSort.setMinHeight(dp(44));catalogSort.setSingleLine();
        catalogSort.setCompoundDrawables(a.inlineIcon("sort",a.MINT),null,null,null);
        catalogSort.setCompoundDrawablePadding(dp(5));toolbar.addView(catalogSort);
        view=a.iconButton("list","List view",v->toggleGrid());
        toolbar.addView(view);gridPage.addView(toolbar,wide());

        searchRow=a.box(false);searchRow.setPadding(dp(12),dp(2),dp(12),0);
        LinearLayout field=a.box(false);field.setBackground(a.pill(a.PANEL,12));
        a.search=new EditText(a);a.search.setSingleLine();a.search.setTextSize(15*a.fontScale);
        a.search.setTextColor(a.INK);a.search.setHintTextColor(a.SUB);
        a.search.setBackground(null);a.search.setHint("Search cards");
        a.search.setContentDescription("Search cards");
        a.search.setCompoundDrawables(a.inlineIcon("search",a.SUB),null,null,null);
        a.search.setCompoundDrawablePadding(dp(9));
        a.search.setPadding(dp(12),0,dp(4),0);
        a.search.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        a.search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        a.search.setOnEditorActionListener((f,action,e)->{
            ((InputMethodManager)a.getSystemService(a.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(f.getWindowToken(),0);
            f.clearFocus();return true;
        });
        field.addView(a.search,new LinearLayout.LayoutParams(0,dp(46),1));
        clear=a.iconButton("x","Clear search",v->a.search.setText(""));clear.setVisibility(View.GONE);
        field.addView(clear);searchRow.addView(field,a.flex());
        a.search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence t,int s,int n,int b){}
            public void onTextChanged(CharSequence t,int s,int b,int n){}
            public void afterTextChanged(Editable t){
                clear.setVisibility(t.length()>0?View.VISIBLE:View.GONE);
                a.search.removeCallbacks(a.filter);
                if(a.ready)a.search.postDelayed(a.filter,t.length()==0?0:130);
            }
        });
        a.filterButton=new FilterButton(a);
        LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(dp(46),dp(46));fp.leftMargin=dp(8);
        searchRow.addView(a.filterButton.view,fp);
        deckSort=a.iconButton("sort","Sort cards",v->a.tools.chooseSort());
        searchRow.addView(deckSort);
        gridPage.addView(searchRow,wide());
        quick=a.box(false);quick.setPadding(dp(10),dp(4),dp(10),dp(2));
        quickRail=rail(quick);gridPage.addView(quickRail,wide());
        sideTarget=a.box(false);sideTarget.setBackground(a.pill(a.PANEL,12));sideTarget.setPadding(dp(3),dp(3),dp(3),dp(3));
        for(int i=0;i<2;i++){
            boolean which=i==1;
            targets[i]=chip(which?"Side":"Deck",which?"side":"decks",v->{
                if(side==which)return;
                side=which;filtersChanged();a.adapter.notifyDataSetChanged();
            });
            sideTarget.addView(targets[i],a.W,dp(34));
        }
        quick.addView(sideTarget);
        addQuick("deck_colors","Deck colors","check");
        for(int i=0;i<COLORS.length;i++){
            String key=COLORS[i];
            TextView swatch=a.button(key.substring(0,1),v->toggle("colors",key));
            swatch.setContentDescription(key.substring(0,1)+key.substring(1).toLowerCase(Locale.ROOT));
            swatch.setTypeface(Typeface.DEFAULT_BOLD);swatch.setTextSize(13);swatch.setTextColor(0xff101924);
            swatch.setPadding(0,0,0,0);swatch.setGravity(Gravity.CENTER);
            choices.put(key,swatch);quick.addView(swatch,dp(42),dp(44));
        }
        for(int i=0;i<KINDS.length;i++)addQuick(KINDS[i],TYPES[i],KINDS[i].toLowerCase(Locale.ROOT));
        quickView=a.iconButton("list","Switch card layout",v->toggleGrid());quick.addView(quickView);

        deckBar=a.box(false);deckRail=rail(deckBar);
        LinearLayout deckRow=a.box(false);deckRow.setPadding(dp(12),dp(2),dp(6),dp(4));
        deckRow.addView(deckRail,a.flex());
        deckView=a.iconButton("list","List view",v->toggleGrid());deckRow.addView(deckView);
        gridPage.addView(deckRow,wide());
        a.list=new GridView(a);
        a.list.setPadding(dp(12),dp(6),dp(12),dp(12));a.list.setClipToPadding(true);
        a.list.setHorizontalSpacing(dp(8));a.list.setVerticalSpacing(dp(10));
        a.list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        a.list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        a.list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        a.list.setVerticalScrollBarEnabled(true);a.list.setScrollBarSize(dp(3));
        a.list.setSaveEnabled(false);a.list.setAdapter(a.adapter);
        gridPage.addView(a.list,stretch());
        emptyBox=a.box(true);emptyBox.setGravity(Gravity.CENTER);
        emptyBox.setPadding(dp(18),dp(8),dp(18),dp(8));
        a.empty=a.heading("",18);a.empty.setGravity(Gravity.CENTER);
        emptyBox.addView(a.empty,a.F,a.W);
        emptyAction=a.primary("Add cards",v->{
            if(a.inDeck&&a.editable)a.openSection("ADD");
            else if(a.inDeck)a.deckDetails();
            else {a.search.setText("");a.tools.apply(a.tools.defaults(editor));}
        });
        emptyAction.setPadding(dp(20),0,dp(20),0);
        LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(a.W,a.W);ep.topMargin=dp(16);
        emptyBox.addView(emptyAction,ep);gridPage.addView(emptyBox,stretch());
        a.dropZone=new FrameLayout(a);a.dropZone.setVisibility(View.GONE);root.addView(a.dropZone,a.F,a.W);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(width!=r-l){width=r-l;root.post(this::columns);}
        });
    }
    private TextView chip(String text,String icon,View.OnClickListener action){
        TextView t=a.button(text,action);t.setTextSize(13*a.fontScale);t.setSingleLine();
        t.setMinWidth(0);t.setMinHeight(dp(38));t.setPadding(dp(11),0,dp(11),0);
        if(icon!=null){
            Drawable d=a.icon(icon,a.SUB);d.setBounds(0,0,dp(16),dp(16));
            t.setCompoundDrawables(d,null,null,null);t.setCompoundDrawablePadding(dp(5));
        }
        return t;
    }
    private void paintChip(TextView t,boolean selected){
        if(t.getTag()!=null&&t.isSelected()==selected)return;
        t.setTag(selected);
        t.setSelected(selected);
        int color=selected?a.MINT:a.SUB;
        t.setBackground(a.pill(selected?a.BLUE:a.PANEL,10));t.setTextColor(color);
        Drawable icon=t.getCompoundDrawables()[0];
        if(icon!=null)icon.setTint(color);
    }
    private void addQuick(String key,String title,String icon){
        TextView t=chip(title,icon,v->toggle("types",key));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.W,dp(38));lp.leftMargin=dp(5);
        quick.addView(t,lp);choices.put(key,t);
    }
    private boolean contains(JSONArray list,String value){
        for(int i=0;list!=null&&i<list.length();i++)if(value.equals(list.optString(i)))return true;
        return false;
    }
    private void toggle(String group,String key){
        if(!a.ready)return;
        JSONObject filters;
        try{filters=new JSONObject(a.tools.filterText());}catch(JSONException e){return;}
        if(key.equals("deck_colors")){
            boolean next=!filters.optBoolean(key);
            CatalogTools.put(filters,key,next);
            if(next)filters.remove("colors");
        }else{
            JSONArray items=filters.optJSONArray(group);
            if(items==null)items=new JSONArray();
            if(group.equals("colors")&&filters.optBoolean("deck_colors")){
                CatalogTools.put(filters,"deck_colors",false);
                for(int i=0;i<colors.length();i++)items.put(colors.optString(i));
            }
            if(contains(items,key)){
                for(int i=items.length()-1;i>=0;i--)if(key.equals(items.optString(i)))items.remove(i);
            }else items.put(key);
            CatalogTools.put(filters,group,items);
        }
        a.tools.apply(filters);
    }
    void filtersChanged(){
        JSONObject f=a.tools.currentFilters();
        boolean auto=editor&&f.optBoolean("deck_colors");
        String sort=a.tools.sortLabel();
        if(!TextUtils.equals(catalogSort.getText(),sort)){
            catalogSort.setText(sort);
            deckSort.setContentDescription("Sort by "+sort);
        }
        for(int i=0;i<2;i++)paintChip(targets[i],side==(i==1));
        TextView match=choices.get("deck_colors");
        if(match.getTag()==null||match.isSelected()!=auto){
            Drawable mark=a.icon(auto?"check":"palette",auto?a.MINT:a.SUB);
            mark.setBounds(0,0,dp(16),dp(16));match.setCompoundDrawables(mark,null,null,null);
            paintChip(match,auto);
        }
        for(int i=0;i<COLORS.length;i++){
            String key=COLORS[i];
            boolean selected=contains(auto?colors:f.optJSONArray("colors"),key);
            TextView t=choices.get(key);
            if(t.getBackground() instanceof LayerDrawable&&t.isSelected()==selected)continue;
            t.setSelected(selected);
            GradientDrawable circle=a.pill(TINTS[i],16);circle.setShape(GradientDrawable.OVAL);
            GradientDrawable ring=a.pill(Color.TRANSPARENT,18);ring.setShape(GradientDrawable.OVAL);
            if(selected)ring.setStroke(dp(2),a.MINT);
            LayerDrawable icon=new LayerDrawable(new Drawable[]{ring,circle});
            icon.setLayerSize(0,dp(36),dp(36));icon.setLayerGravity(0,Gravity.CENTER);
            icon.setLayerSize(1,dp(28),dp(28));icon.setLayerGravity(1,Gravity.CENTER);
            t.setBackground(icon);
        }
        for(String key:KINDS)paintChip(choices.get(key),contains(f.optJSONArray("types"),key));
    }
    private void columns(){
        int available=(width>0?width:a.getResources().getDisplayMetrics().widthPixels)-dp(16);
        if(split!=null&&editor)available=split.leftWidth(available+dp(16))-dp(16);
        int count=Math.max(1,available/dp(a.grid?(editor?112:108):340));
        if(a.list.getNumColumns()!=count)a.list.setNumColumns(count);
        if(gridIcon!=null&&gridIcon==a.grid)return;
        gridIcon=a.grid;
        for(MainActivity.PressButton b:new MainActivity.PressButton[]{view,deckView,quickView}){
            b.symbol(a.icon(a.grid?"list":"grid",a.INK));b.setContentDescription(a.grid?"List view":"Grid view");
        }
    }
    void toggleGrid(){
        int first=a.list.getFirstVisiblePosition();
        a.grid=!a.grid;
        if(!a.inDeck)a.getPreferences(0).edit().putBoolean("grid",a.grid).apply();
        columns();a.adapter.notifyDataSetChanged();a.list.setSelection(Math.max(first,0));
        a.arrive(a.list,a.grid?-10:10);
    }
    void bind(DeckTabs.Position p){
        side=p.side;category=p.category;a.grid=p.grid;columns();
    }
    void keyboard(boolean open){
        boolean compact=open&&a.search.hasFocus()&&editor&&browsing()&&split==null;
        if(typing==compact)return;
        typing=compact;
        hero.setVisibility(editor&&!typing?View.VISIBLE:View.GONE);
        a.openDecks.visible(editor&&!typing);
    }
    void page(boolean isEditor,String target,boolean restoring){
        boolean entering=!editor||a.inDeck;
        editor=isEditor;section=target;typing=false;
        hero.setVisibility(editor?View.VISIBLE:View.GONE);
        a.openDecks.visible(editor);
        boolean wide=editor&&a.phone.wide();
        boolean deck=target.equals("DECK")&&!wide;
        if(gridPage.getParent()!=null&&gridPage.getParent()!=content&&!wide)
            ((ViewGroup)gridPage.getParent()).removeView(gridPage);
        if(wide&&split==null)split=new WideEditor(a,gridPage,this::columns);
        if(wide&&gridPage.getParent()==null)split.attach(gridPage);
        problemLine();
        toolbar.setVisibility(editor?View.GONE:View.VISIBLE);
        searchRow.setVisibility(deck?View.GONE:View.VISIBLE);
        quickRail.setVisibility(deck?View.GONE:View.VISIBLE);
        ((View)deckRail.getParent()).setVisibility(deck?View.VISIBLE:View.GONE);
        sideTarget.setVisibility(editor?View.VISIBLE:View.GONE);
        choices.get("deck_colors").setVisibility(editor?View.VISIBLE:View.GONE);
        deckSort.setVisibility(editor?View.VISIBLE:View.GONE);
        quickView.setVisibility(editor?View.VISIBLE:View.GONE);
        if(wide){
            if(content.getChildAt(0)!=split.root){
                content.removeAllViews();content.addView(split.root,a.F,a.F);
                entering=true;
            }
            split.show(target);
            columns();filtersChanged();
            if(entering||!split.deckId.equals(a.openDecks.key)){
                split.deckId=a.openDecks.key;
                a.openDecks.restore(false);
            }
            return;
        }
        refreshSection();
        if(browsing()){
            if(content.getChildAt(0)!=gridPage){
                content.removeAllViews();content.addView(gridPage,a.F,a.F);
            }
            quickRail.scrollTo(0,0);
            // Restore binds columns and chips, then renders the requested dataset.
            // Don't rebuild deck categories from a previous 1,300-card search.
            if(!restoring){columns();filtersChanged();update(true);}
        }
    }
    void refreshSection(){
        if(editor&&split!=null){split.changed(section);return;}
        if(browsing())return;
        content.removeAllViews();
        View current=section.equals("TEXT")||section.equals("EXPORT")
            ?ExchangeTools.page(a,section):EditorPages.page(a,section);
        if(section.equals("MATCHES")||section.equals("VERSIONS")||section.equals("ANALYSIS")){
            TextView title=a.heading(section.substring(0,1)+section.substring(1).toLowerCase(Locale.ROOT),21);
            title.setPadding(dp(16),dp(6),dp(16),dp(4));content.addView(title,a.F,a.W);
        }
        content.addView(current,stretch());
    }
    int swipeTop(){
        if(!browsing()&&!section.equals("ANALYSIS")&&!section.equals("MATCHES")&&!section.equals("VERSIONS"))return Integer.MAX_VALUE;
        int[] at=new int[2];
        (browsing()? (a.list.getVisibility()==View.VISIBLE?a.list:emptyBox):content).getLocationOnScreen(at);
        return at[1];
    }
    private void problemLine(){
        boolean show=editor&&section.equals("DECK")&&a.total>0&&a.issues.length()>0;
        if(show)problem.setText(a.issues.optString(0));
        problem.setVisibility(show?View.VISIBLE:View.GONE);
    }
    void render(JSONObject reply,boolean full,boolean top){
        colorLimit=reply.optInt("colorLimit",2);
        problemLine();
        int limit=Math.max(1,reply.optInt("size",50));
        int tint=a.total>limit?a.DANGER:a.total==limit?a.GOLD:a.MINT;
        if(fillTint!=tint){
            fillTint=tint;a.count.setTextColor(tint);fill.setBackground(a.pill(tint,4));
        }
        int capacity=Math.min(1000,a.total*1000/limit);
        if(top||lastCapacity!=capacity){
            fill.animate().cancel();
            if(!top&&a.motion())fill.animate().scaleX(capacity/1000f).setDuration(145).setInterpolator(a.ease);
            else fill.setScaleX(capacity/1000f);
            lastCapacity=capacity;
        }
        String label=!a.editable?"Read only":a.issues.length()==0?"Legal":"Check";
        if(!status.equals(label)){
            status=label;legal.setText(label);
            legal.setCompoundDrawables(a.inlineIcon(a.issues.length()==0?"check":"info",a.MINT),null,null,null);
        }
        String art=reply.isNull("cover")?"":reply.optString("cover");
        a.load(cover,art,false);
        JSONArray next=reply.optJSONArray("colors");
        if(next!=null&&!next.toString().equals(colors.toString())){
            colors=next;filtersChanged();
            if(!full)a.adapter.notifyDataSetChanged();
        }
        if(editor&&split!=null&&!top)
            split.refreshDeck();
        if(full)update(top);
    }
    private void update(boolean top){
        boolean deck=editor&&section.equals("DECK")&&split==null;
        visible=a.cards;
        if(deck){
            visible=new JSONArray();
            int[] totals=new int[KINDS.length];
            int sideTotal=0;
            for(int i=0;i<a.cards.length();i++){
                JSONObject card=a.cards.optJSONObject(i);
                sideTotal+=card.optInt("side");
                String kind=card.optString("kind");
                for(int k=0;k<KINDS.length;k++)if(KINDS[k].equals(kind)){totals[k]+=card.optInt("qty");break;}
            }
            deckBar.removeAllViews();
            int at=Arrays.asList(KINDS).indexOf(category);
            if(at>=0&&totals[at]==0)category="";
            addCategory("All","",false);
            for(int i=0;i<KINDS.length;i++)if(totals[i]>0)addCategory(TYPES[i]+"s "+totals[i],KINDS[i],false);
            addCategory("Side "+sideTotal,"",true);
            for(int i=0;i<a.cards.length();i++){
                JSONObject card=a.cards.optJSONObject(i);
                if(side?card.optInt("side")>0:card.optInt("qty")>0&&(category.isEmpty()||category.equals(card.optString("kind"))))
                    visible.put(card);
            }
        }
        a.label.setText(java.text.NumberFormat.getIntegerInstance().format(visible.length()));
        a.empty.setText(deck?(!a.editable?"Read-only deck":side?"Your side deck is empty":"Your deck is empty"):"No matching cards");
        emptyAction.setText(deck?(a.editable?"Add cards":"Deck details"):"Reset search and filters");
        // The catalog may have had zero results when it was detached. GridView
        // unregisters its adapter observer then, so set both states before mounting.
        boolean none=visible.length()==0;
        a.list.setVisibility(none?View.GONE:View.VISIBLE);
        emptyBox.setVisibility(none?View.VISIBLE:View.GONE);
        a.adapter.notifyDataSetChanged();
        if(top)a.list.setSelection(0);
    }
    private void addCategory(String label,String key,boolean isSide){
        TextView t=chip(label,null,v->{
            category=key;side=isSide;update(true);a.arrive(a.list,8);
        });
        paintChip(t,side==isSide&&category.equals(key));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.W,dp(38));lp.rightMargin=dp(5);
        deckBar.addView(t,lp);
    }
}
