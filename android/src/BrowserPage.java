package app.lockon.rustlab;

import android.animation.*;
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
    static boolean hasSwatch(String color){return CardColor.NAMES.contains(color);}
    private static final String[] KINDS={"UNIT","PILOT","COMMAND","BASE","RESOURCE"};
    private static final String[] TYPES={"Unit","Pilot","Command","Base","Resource"};
    private final MainActivity a;
    final LinearLayout root,content;
    private final LinearLayout hero,identity,deckColors,toolbar,actions,quick,searchRow,gridPage,sideTarget;
    private final ScrollView emptyBox;
    final LinearLayout rules;
    private final TextView targetLabel,legal,clear,catalogSort,heading,types,categoryMenu,emptyAction,typingCount,emptyHint;
    private final TextView[] targets=new TextView[2],swatches=new TextView[CardColor.NAMES.size()];
    private final MainActivity.PressButton view,match,deckSort;
    private final ImageView cover;
    private final Drawable typeDisclosure;
    private final View fill;
    private final LinearLayout tools;
    private final ScrollView toolPane;
    private boolean narrow,inlineTools;
    private final int[] totals=new int[KINDS.length];
    private JSONArray visible=new JSONArray(), sideCards=new JSONArray();

    static JSONArray sideCards(JSONObject page){
        JSONArray order=page.optJSONArray("sideOrder"), cards=page.optJSONArray("cards");
        JSONArray result=new JSONArray();
        if(order!=null)for(int i=0;i<order.length();i++)result.put(cards.optJSONObject(order.optInt(i)));
        return result;
    }
    private Boolean gridIcon;
    private int countTint,fillTint;
    private ValueAnimator tintChange;
    private String status="",coverKey="";
    private boolean editor,typing;
    private String section="CARDS";
    private JSONArray colors=new JSONArray();
    private int lastCapacity=-1, width, colorLimit=2;
    private WideEditor split;
    boolean companionSide(){return split!=null&&split.side;}
    void deckLayout(boolean grid){if(split!=null)split.setGrid(grid);}
    boolean offColor(JSONArray cardColors){
        if(cardColors==null)return false;
        int size=colors.length();
        for(int i=0;i<cardColors.length();i++)if(!contains(colors,cardColors.optString(i)))size++;
        return size>colorLimit;
    }
    boolean side;
    String category="";
    int size(){return visible.length();}
    // A page can open before its results arrive. Leave the space quiet instead
    // of calling it empty or showing the deck's cards under another heading.
    private boolean waiting,failed,loadedDeck;
    boolean waiting(){return waiting;}
    boolean resultsUnavailable(){return waiting||failed;}
    void await(){
        if(!failed&&visible.length()>0&&loadedDeck==a.inDeck)return;
        failed=false;waiting=true;resultCount();
        for(View v:new View[]{a.list,emptyBox})
            if(v.getVisibility()==View.VISIBLE)v.setVisibility(View.INVISIBLE);
    }
    void loadFailed(String reason){
        // The last successful rows may belong to a different page or search.
        waiting=false;failed=true;resultCount();
        a.list.setVisibility(View.GONE);
        categoryMenu.setVisibility(View.GONE);
        emptyHint.setText(reason);
        emptyHint.setVisibility(TextUtils.isEmpty(reason)?View.GONE:View.VISIBLE);
        emptyBox.scrollTo(0,0);
        a.empty.setText("Could not load cards");
        emptyAction.setText("Try again");
        emptyAction.setVisibility(View.VISIBLE);
        emptyBox.setVisibility(View.VISIBLE);
    }
    JSONObject item(int i){return visible.optJSONObject(i);}
    boolean browsing(){return !editor||section.equals("DECK")||section.equals("ADD");}
    private int dp(int n){return a.dp(n);}
    private LinearLayout.LayoutParams wide(){return new LinearLayout.LayoutParams(a.F,a.W);}
    private LinearLayout.LayoutParams stretch(){return new LinearLayout.LayoutParams(a.F,0,1);}
    BrowserPage(MainActivity owner,boolean landscape,boolean wideEditor){
        a=owner;
        int screen=a.getResources().getConfiguration().screenWidthDp;
        narrow=landscape||screen<350;
        tools=a.box(true);
        toolPane=landscape?new MobileScroll.Panel(a):null;
        root=a.box(true);root.setGravity(Gravity.TOP);
        int padding=a.shortLandscape()?0:dp(8);
        hero=a.box(false);hero.setPadding(dp(2),padding,dp(4),padding);
        hero.addView(a.iconButton("back","Back to decks",v->a.showPage("DECKS")),dp(48),dp(48));
        cover=new ImageView(a);cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(a.pill(a.PANEL,11));cover.setClipToOutline(true);
        identity=a.box(false);identity.setMinimumHeight(dp(48));
        identity.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol)showCover();
        });
        LinearLayout.LayoutParams portrait=new LinearLayout.LayoutParams(dp(44),dp(44));
        portrait.rightMargin=dp(10);identity.addView(cover,portrait);
        a.title=a.heading("",19);a.title.setMaxLines(2);a.title.setEllipsize(TextUtils.TruncateAt.END);
        Drawable pencil=a.icon("edit",a.SUB);pencil.setBounds(0,0,dp(16),dp(16));
        a.title.setCompoundDrawablesRelative(null,null,pencil,null);a.title.setCompoundDrawablePadding(dp(8));
        LinearLayout nameplate=a.box(!a.shortLandscape());
        nameplate.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        if(a.shortLandscape()){
            a.title.setMaxLines(1);
            nameplate.addView(a.title,a.flex());
        }else nameplate.addView(a.title,a.W,a.W);
        deckColors=a.box(false);deckColors.setPadding(0,a.shortLandscape()?0:dp(4),0,0);
        nameplate.addView(deckColors,a.W,a.W);
        identity.addView(nameplate,a.flex());
        identity.setOnClickListener(v->DeckTools.metadata(a));a.interactive(identity,12);
        LinearLayout.LayoutParams titleSpace=a.flex();
        titleSpace.setMarginStart(dp(8));titleSpace.setMarginEnd(dp(8));
        hero.addView(identity,titleSpace);

        // One touch target for rules. Keep the meter aligned with its count at every width.
        rules=a.box(true);rules.setMinimumHeight(dp(48));
        rules.setPadding(dp(4),0,dp(12),0);
        LinearLayout values=a.box(false);
        a.count=a.text("",13,a.MINT,true);a.count.setSingleLine();a.count.setFontFeatureSettings("tnum");
        a.count.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        values.addView(a.count);
        legal=a.text("",12,a.SUB,true);legal.setMaxLines(2);legal.setPadding(dp(4),0,0,0);
        legal.setGravity(Gravity.END);legal.setFontFeatureSettings("tnum");
        values.addView(legal);rules.addView(values,a.W,a.W);
        FrameLayout track=new FrameLayout(a);
        track.setBackground(a.pill(a.RAISED,4));track.setClipToOutline(true);
        fill=new View(a);fill.setPivotX(0);track.addView(fill,a.F,a.F);
        LinearLayout.LayoutParams span=new LinearLayout.LayoutParams(a.F,dp(4));
        span.topMargin=dp(6);rules.addView(track,span);
        rules.setOnClickListener(v->a.check());a.interactive(rules,12);
        hero.addView(rules,a.W,a.W);
        if(wideEditor){
            LinearLayout.LayoutParams more=new LinearLayout.LayoutParams(dp(48),dp(48));
            more.setMarginStart(dp(8));
            hero.addView(a.iconButton("more","Manage deck",v->DeckTools.menu(a)),more);
        }
        root.addView(hero,wide());
        a.editorState=new EditorState(a);
        content=a.box(true);content.setGravity(Gravity.TOP);root.addView(content,stretch());
        gridPage=a.box(true);gridPage.setGravity(Gravity.TOP);
        toolbar=a.box(false);
        heading=a.heading("Cards",26);heading.setMaxLines(1);heading.setMinHeight(dp(48));
        if(android.os.Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        heading.setAutoSizeTextTypeUniformWithConfiguration(16,Math.round(26*a.fontScale),1,android.util.TypedValue.COMPLEX_UNIT_SP);
        toolbar.addView(heading);
        sideTarget=a.box(false);sideTarget.setBackground(a.pill(a.PANEL,14));
        // Match the Settings selector's inset without shrinking the hit boxes.
        sideTarget.setPadding(dp(3),0,dp(3),0);
        for(int i=0;i<2;i++){
            boolean which=i==1;
            targets[i]=chip(which?"Side":"Main",v->{
                if(side==which||!a.ready)return;
                side=which;category="";
                if(split==null)a.editorState.selectSide(side);
                filtersChanged();
                if(deckPage()){update(true);showResults();}
                else{resultCount();a.adapter.notifyDataSetChanged();}
            });
            SelectionMark.segment(a,targets[i]);
            targets[i].setFontFeatureSettings("tnum");
            targets[i].setContentDescription((wideEditor?"Add to ":"")+(which?"Side deck":"Main deck"));
            targets[i].setPadding(dp(3),0,dp(3),0);
            EditorPages.split(sideTarget,targets[i],8);
        }
        targetLabel=wideEditor?a.text("Add to",13,a.SUB,true):null;
        if(wideEditor){
            targetLabel.setSingleLine();targetLabel.setPadding(0,0,dp(8),0);
            targetLabel.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            targetLabel.setMaxWidth(dp(58));
            toolbar.addView(targetLabel);
        }
        toolbar.addView(sideTarget,a.W,a.W);
        a.label=a.text("",13,a.SUB,false);a.label.setFontFeatureSettings("tnum");
        a.label.setMaxLines(1);a.label.setMinHeight(dp(48));
        a.label.setGravity(Gravity.CENTER_VERTICAL);
        a.label.setAutoSizeTextTypeUniformWithConfiguration(10,Math.round(14*a.fontScale),1,android.util.TypedValue.COMPLEX_UNIT_SP);
        toolbar.addView(a.label,a.flex());

        // Keep the two catalog actions together. In the deck, type replaces sort.
        actions=a.box(false);actions.setBackground(a.pill(a.PANEL,14));
        categoryMenu=chip("All types",v->chooseCategory());
        a.selectionSurface(categoryMenu,a.PANEL,14,true);
        categoryMenu.setCompoundDrawables(null,null,a.inlineIcon("chevd",a.SUB),null);
        categoryMenu.setCompoundDrawablePadding(dp(4));
        categoryMenu.setPadding(dp(6),0,dp(2),0);actions.addView(categoryMenu);
        catalogSort=chip("",v->a.tools.chooseSort(v));catalogSort.setBackground(null);
        catalogSort.setTextColor(a.INK);
        catalogSort.setCompoundDrawables(a.inlineIcon("sort",a.INK),null,null,null);
        catalogSort.setCompoundDrawablePadding(dp(6));catalogSort.setPadding(dp(8),0,dp(2),0);
        actions.addView(catalogSort);
        deckSort=a.iconButton("sort","Sort cards",v->a.tools.chooseSort(v));actions.addView(deckSort,dp(48),dp(48));
        View divider=new View(a);divider.setBackgroundColor((a.SUB&0xffffff)|0x40000000);
        LinearLayout.LayoutParams separator=new LinearLayout.LayoutParams(dp(1),dp(20));
        separator.setMargins(dp(4),0,dp(4),0);
        actions.addView(divider,separator);
        view=a.iconButton("list","List view",v->toggleGrid());
        actions.addView(view,dp(48),dp(48));
        toolbar.addView(actions);gridPage.addView(toolbar,wide());

        // Keep the search field immediately above the keyboard, even in a short window.
        searchRow=a.box(false);searchRow.setPadding(dp(12),dp(4),dp(12),dp(8));
        LinearLayout field=a.box(false);
        a.search=new EditText(a);a.search.setSingleLine();a.search.setTextSize(15*a.fontScale);
        a.search.setTextColor(a.INK);a.search.setHintTextColor(a.SUB);
        a.search.setBackground(null);
        a.searchHint(a.search,"Search cards","Search");
        a.searchSurface(field,a.search);
        a.search.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        a.search.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        a.search.setOnEditorActionListener((f,action,e)->{
            ((InputMethodManager)a.getSystemService(a.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(f.getWindowToken(),0);
            f.clearFocus();return true;
        });
        field.addView(a.search,new LinearLayout.LayoutParams(0,dp(48),1));
        clear=a.iconButton("x","Clear search",v->a.search.setText(""));clear.setVisibility(View.GONE);
        // While the keyboard hides the toolbar, retain a live count in the field.
        typingCount=a.text("",13,a.SUB,false);typingCount.setVisibility(View.GONE);
        typingCount.setFontFeatureSettings("tnum");
        typingCount.setPadding(dp(4),0,dp(8),0);typingCount.setMaxLines(1);
        typingCount.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        typingCount.setMaxWidth(dp(96));
        field.addView(typingCount);
        field.addView(clear,dp(48),dp(48));searchRow.addView(field,a.flex());
        Drawable searchIcon=a.search.getCompoundDrawablesRelative()[0];
        a.search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence t,int s,int n,int b){}
            public void onTextChanged(CharSequence t,int s,int b,int n){}
            public void afterTextChanged(Editable t){
                boolean hasQuery=t.length()>0;
                if(hasQuery!=(clear.getVisibility()==View.VISIBLE)){
                    // Reclaim the search glyph's space for the query when Clear appears.
                    a.search.setCompoundDrawablesRelative(hasQuery?null:searchIcon,null,null,null);
                    clear.setVisibility(hasQuery?View.VISIBLE:View.GONE);
                    fitTypeButton();
                }
                a.search.removeCallbacks(a.filter);
                if(a.ready)a.search.postDelayed(a.filter,t.length()==0?0:130);
            }
        });
        // Give the swatches the full row so all six targets fit at 320dp.
        quick=a.box(false);quick.setGravity(Gravity.CENTER);
        LinearLayout palette=new LinearLayout(a){
            @Override protected void onMeasure(int w,int h){
                // Only spend width on gutters after reserving five full tap targets.
                int n=getChildCount(),spare=MeasureSpec.getSize(w)-n*a.dp(48);
                int gap=Math.min(a.dp(8),Math.max(0,spare/Math.max(1,n-1)));
                for(int i=1;i<n;i++)
                    ((LinearLayout.LayoutParams)getChildAt(i).getLayoutParams()).leftMargin=gap;
                super.onMeasure(w,h);
            }
        };
        quick.addView(palette,a.flex());
        for(int i=0;i<CardColor.NAMES.size();i++){
            String key=CardColor.NAMES.get(i);
            TextView swatch=a.button("",v->toggle(key));
            swatch.setContentDescription(key.substring(0,1)+key.substring(1).toLowerCase(Locale.ROOT));
            swatch.setTooltipText(swatch.getContentDescription());
            swatch.setPadding(0,0,0,0);swatch.setMinWidth(0);
            CardColor.bindFilter(a,swatch,key);
            swatches[i]=swatch;
            palette.addView(swatch,new LinearLayout.LayoutParams(0,dp(48),1));
        }
        match=a.iconButton("palette","Match deck colors",v->toggle("deck_colors"));
        LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(dp(48),dp(48));mp.leftMargin=dp(8);
        a.selectionSurface(match,a.PANEL,14,true);
        quick.addView(match,mp);
        types=chip("Types",v->{
            if(!a.ready)return;
            JSONObject options=a.tools.copyFilters();
            a.tools.values(options,1,()->a.tools.apply(options));
        });
        a.selectionSurface(types,a.PANEL,14,true);
        typeDisclosure=a.icon("chevd",a.SUB);
        typeDisclosure.setBounds(0,0,dp(18),dp(18));
        types.setCompoundDrawables(null,null,typeDisclosure,null);
        types.setCompoundDrawablePadding(dp(2));
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(a.W,dp(48));tp.leftMargin=dp(8);
        searchRow.addView(types,tp);
        a.filterButton=new FilterButton(a);
        LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(dp(48),dp(48));fp.leftMargin=dp(8);
        searchRow.addView(a.filterButton.view,fp);
        searchRow.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol)fitTypeButton();
        });
        a.list=a.new CardGrid();
        a.list.setHorizontalSpacing(dp(8));a.list.setVerticalSpacing(dp(12));
        a.list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        a.list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        a.list.setSaveEnabled(false);a.list.setAdapter(a.adapter);
        gridPage.addView(a.list,stretch());
        emptyBox=new MobileScroll.Panel(a);emptyBox.setFillViewport(true);
        LinearLayout message=a.box(true);message.setGravity(Gravity.CENTER);
        message.setPadding(dp(18),dp(8),dp(18),dp(8));
        emptyBox.addView(message,a.F,a.W);
        a.empty=a.heading("",18);a.empty.setGravity(Gravity.CENTER);
        a.empty.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        message.addView(a.empty,a.F,a.W);
        emptyHint=a.text("",14,a.SUB,false);emptyHint.setGravity(Gravity.CENTER);
        emptyHint.setLineSpacing(dp(3),1);emptyHint.setMaxWidth(dp(282));
        emptyHint.setPadding(0,dp(8),0,0);message.addView(emptyHint,a.W,a.W);
        emptyAction=a.primary("",v->{
            if(failed){await();a.refreshResults();}
            else if(a.inDeck)a.deckDetails();
            else {
                a.search.setText("");
                // Reset only the criteria that can hide cards. Keep the chosen sort.
                JSONObject next=a.tools.defaults(editor);
                if(a.tools.currentFilters().has("sort"))CatalogTools.put(next,"sort",a.tools.currentFilters().optInt("sort"));
                a.tools.apply(next);
            }
        });
        emptyAction.setPadding(dp(20),0,dp(20),0);
        LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(a.W,a.W);ep.topMargin=dp(16);
        message.addView(emptyAction,ep);gridPage.addView(emptyBox,stretch());
        tools.setGravity(Gravity.TOP);tools.addView(quick,wide());tools.addView(searchRow,wide());
        if(landscape){
            toolPane.addView(tools,wide());gridPage.addView(toolPane,0,new LinearLayout.LayoutParams(dp(320),a.F));
        }else gridPage.addView(tools,wide());
        a.dropZone=new FrameLayout(a);a.dropZone.setVisibility(View.GONE);root.addView(a.dropZone,a.F,a.W);
        resizeControls();
        // Android can resize a freeform window without recreating the activity.
        gridPage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol)updateTargetLabel();
            boolean compact=toolPane!=null||r-l<dp(350);
            // Measure the actual catalog pane, including after a tablet divider drag.
            boolean inline=toolPane==null&&r-l>=dp(680);
            if(compact!=narrow||inline!=inlineTools){
                narrow=compact;inlineTools=inline;
                gridPage.post(this::resizeControls);
            }
        });
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(width!=r-l){width=r-l;root.post(this::columns);}
        });
    }
    private void updateTargetLabel(){
        if(targetLabel==null)return;
        targetLabel.setText(gridPage.getWidth()>=dp(432)?"Add to":"To");
        targetLabel.setVisibility(editor&&gridPage.getWidth()>=dp(350)?View.VISIBLE:View.GONE);
    }
    private void fitTypeButton(){
        // Leave room for a complete card number when the keyboard closes and
        // the type picker returns. Keep Clear and Filters at their full size.
        boolean largeText=a.getResources().getConfiguration().fontScale>1.15f;
        int normal=dp((narrow?92:100)+(largeText?8:0));
        int room=searchRow.getWidth()-searchRow.getPaddingLeft()-searchRow.getPaddingRight()-dp(48+48+8+8);
        int query=(int)Math.ceil(a.search.getPaint().measureText("GD00-000"))+dp(12+4+2);
        boolean compact=clear.getVisibility()==View.VISIBLE&&room-normal<query;
        a.search.setPadding(dp(compact?8:12),0,dp(compact?0:4),0);
        int width=compact?dp(76):normal;
        if(types.getLayoutParams().width!=width){
            types.getLayoutParams().width=width;
            typeDisclosure.setTint(types.getCurrentTextColor());
            types.setCompoundDrawables(null,null,compact?null:typeDisclosure,null);
            types.requestLayout();
        }
        int edge=dp(compact?2:narrow?4:8);
        types.setPadding(edge,0,edge,0);
    }
    private void resizeControls(){
        sideTarget.getLayoutParams().width=dp(toolPane!=null?120:narrow?132:148);
        categoryMenu.getLayoutParams().width=dp(narrow?96:112);
        heading.setMaxWidth(dp(narrow?80:100));
        catalogSort.getLayoutParams().width=dp(narrow?96:112);
        // At 680dp the full color strip and a phone-width search row fit together.
        tools.setOrientation(inlineTools?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        // The list clips its last row at the bottom inset. Keep a real
        // gutter before the swatches and align the columns on wider screens.
        quick.setPadding(dp(12),dp(8),dp(inlineTools?4:12),dp(4));
        searchInsets();
        fitTypeButton();
        quick.getLayoutParams().width=inlineTools?dp(320):a.F;
        searchRow.setLayoutParams(inlineTools?a.flex():wide());
        a.title.setTextSize((narrow?17:19)*a.fontScale);
        // Reserve both slots. A second digit or a change from Draft to Legal
        // must not move the name, the edit icon or the start of the track.
        a.count.getLayoutParams().width=dp(narrow?44:48);
        legal.getLayoutParams().width=dp(narrow?56:64);
        legal.setAutoSizeTextTypeUniformWithConfiguration(10,Math.round(12*a.fontScale),1,android.util.TypedValue.COMPLEX_UNIT_SP);
        a.count.setAutoSizeTextTypeUniformWithConfiguration(10,Math.round(13*a.fontScale),1,android.util.TypedValue.COMPLEX_UNIT_SP);
        if(a.ready){filtersChanged();resultCount();showCover();}
        toolbar.requestLayout();searchRow.requestLayout();
    }
    private boolean deckPage(){return editor&&section.equals("DECK")&&split==null;}
    private TextView chip(String text,View.OnClickListener action){
        TextView t=a.button(text,action);t.setMaxLines(1);
        t.setAutoSizeTextTypeUniformWithConfiguration(10,Math.round(14*a.fontScale),1,android.util.TypedValue.COMPLEX_UNIT_SP);
        t.setMinWidth(0);t.setMinHeight(dp(48));t.setPadding(dp(8),0,dp(8),0);
        t.setBackground(a.pill(a.PANEL,14));return t;
    }
    private void paintChip(TextView t,boolean selected){
        if(t.getTag()!=null&&t.isSelected()==selected)return;
        t.setTag(selected);t.setSelected(selected);
        int color=selected?a.MINT:a.SUB;
        t.setTextColor(color);
        Drawable icon=t.getCompoundDrawables()[2];
        if(icon!=null)icon.setTint(color);
    }
    private boolean contains(JSONArray list,String value){
        for(int i=0;list!=null&&i<list.length();i++)if(value.equals(list.optString(i)))return true;
        return false;
    }
    private void toggle(String key){
        if(!a.ready)return;
        JSONObject filters=a.tools.copyFilters();
        if(key.equals("deck_colors")){
            boolean next=!filters.optBoolean(key);
            CatalogTools.put(filters,key,next);
            if(next)filters.remove("colors");
        }else{
            JSONArray items=filters.optJSONArray("colors");
            if(items==null)items=new JSONArray();
            if(filters.optBoolean("deck_colors"))CatalogTools.put(filters,"deck_colors",false);
            if(contains(items,key)){
                for(int i=items.length()-1;i>=0;i--)if(key.equals(items.optString(i)))items.remove(i);
            }else items.put(key);
            CatalogTools.put(filters,"colors",items);
        }
        a.tools.apply(filters);
    }
    void filtersChanged(){
        JSONObject f=a.tools.currentFilters();
        boolean auto=editor&&f.optBoolean("deck_colors");
        String sort=a.tools.sortLabel();
        if(!TextUtils.equals(catalogSort.getText(),sort)){
            catalogSort.setText(sort);
            String description="Sort by "+sort;
            catalogSort.setContentDescription(description);
            deckSort.setContentDescription(description);
            deckSort.setTooltipText(description);
        }
        for(int i=0;i<2;i++)paintChip(targets[i],side==(i==1));
        if(match.getTag()==null||match.isSelected()!=auto){
            match.symbol(a.icon("palette",auto?a.MINT:a.SUB));
            paintChip(match,auto);
        }
        int room=Math.max(0,colorLimit-colors.length());
        String description=auto?"Matching compatible cards. "+(room==0?"No more colors allowed":room==1?"One more color allowed":room+" more colors allowed")+". Tap to stop matching":"Match deck colors";
        if(!TextUtils.equals(match.getContentDescription(),description)){
            match.setContentDescription(description);match.setTooltipText(description);
        }
        for(int i=0;i<CardColor.NAMES.size();i++){
            boolean selected=!auto&&contains(f.optJSONArray("colors"),CardColor.NAMES.get(i));
            swatches[i].setSelected(selected);
        }
        JSONArray selected=f.optJSONArray("types");
        int n=selected==null?0:selected.length();
        String kind=n==1?selected.optString(0):"";
        String label=n==0?"Types":n==1&&Arrays.asList(KINDS).contains(kind)?pretty(kind):"Types "+n;
        types.setContentDescription(n==1?"Types, "+CatalogTools.optionName(1,kind):label);
        types.setTooltipText(types.getContentDescription());
        if(!TextUtils.equals(types.getText(),label))types.setText(label);
        paintChip(types,n>0);
    }
    private String pretty(String kind){
        int k=Arrays.asList(KINDS).indexOf(kind);
        return k<0?"Types":TYPES[k];
    }
    static int editorColumns(MainActivity a,int paneWidth,int inset){
        // Reserve both 48 dp step buttons and the count before fitting a column.
        int gap=a.dp(8),minimum=2*a.dp(48)+a.dp(12);
        if(a.getResources().getConfiguration().fontScale*a.fontScale>=1.3f)minimum=a.dp(126);
        return Math.max(1,(paneWidth-2*inset+gap)/(minimum+gap));
    }
    private void columns(){
        int pane=width>0?width:a.getResources().getDisplayMetrics().widthPixels;
        if(split!=null&&editor)pane=split.leftWidth(pane);
        if(toolPane!=null&&!deckPage())pane-=toolPane.getLayoutParams().width;
        int inset=dp(a.grid&&editor?8:12);
        int count=a.grid&&editor?editorColumns(a,pane,inset)
            :Math.max(1,(pane-dp(16))/dp(a.grid?99:340));
        // The phone deck scrolls right up to the bottom dock.
        int bottom=deckPage()&&toolPane==null?0:dp(12);
        a.list.setPadding(inset,dp(6),inset,bottom);
        // GridView compares against the requested count. getNumColumns() still
        // reports the old layout if the user switches twice within a frame.
        a.list.setNumColumns(count);
        if(gridIcon!=null&&gridIcon==a.grid)return;
        gridIcon=a.grid;
        view.symbol(a.icon(a.grid?"list":"grid",a.INK));view.setContentDescription(a.grid?"List view":"Grid view");
        view.setTooltipText(view.getContentDescription());
    }
    static String issueLabel(int count){return count==1?"1 issue":count+" issues";}
    void toggleGrid(){
        a.list.changeLayout(a.adapter,()->{
            a.grid=!a.grid;
            columns();
        });
        if(!a.inDeck)a.getPreferences(0).edit().putBoolean("grid",a.grid).apply();
        a.list.revealCards();
    }
    void bind(EditorState.Position p){
        side=p.side;category=p.category;a.grid=p.grid;columns();
    }
    private void searchInsets(){
        searchRow.setPadding(dp(inlineTools?4:12),dp(inlineTools||typing?8:4),dp(12),
            dp(typing?12:inlineTools?4:10));
    }
    void keyboard(boolean open){
        boolean compact=open&&a.search.hasFocus()&&browsing()&&(!editor||split==null);
        boolean writing=open&&(section.equals("TEXT")||section.equals("MATCHES"));
        hero.setVisibility(editor&&!compact&&!writing?View.VISIBLE:View.GONE);
        if(typing==compact)return;
        typing=compact;searchInsets();
        toolbar.setVisibility(typing?View.GONE:View.VISIBLE);
        quick.setVisibility(typing||deckPage()?View.GONE:View.VISIBLE);
        types.setVisibility(typing?View.GONE:View.VISIBLE);
        typingCount.setVisibility(typing?View.VISIBLE:View.GONE);
        if(toolPane!=null&&!deckPage())toolPane.post(()->toolPane.scrollTo(0,typing?tools.getHeight():0));
    }
    void page(boolean isEditor,String target,boolean restoring){
        boolean entering=!editor||a.inDeck;
        editor=isEditor;section=target;typing=false;searchInsets();
        hero.setVisibility(editor?View.VISIBLE:View.GONE);
        boolean wide=editor&&a.phone.wide();
        boolean deck=target.equals("DECK")&&!wide;
        if(gridPage.getParent()!=null&&gridPage.getParent()!=content&&!wide)
            ((ViewGroup)gridPage.getParent()).removeView(gridPage);
        if(wide&&split==null)split=new WideEditor(a,gridPage,this::columns);
        if(wide&&gridPage.getParent()==null)split.attach(gridPage);
        if(toolPane!=null){
            // Short phone windows put all search controls beside the list. The deck
            // only needs a single tool row, so it can take the entire width.
            LinearLayout parent=deck?gridPage:tools;
            if(toolbar.getParent()!=parent){
                ((ViewGroup)toolbar.getParent()).removeView(toolbar);
                parent.addView(toolbar,0,wide());
            }
            gridPage.setOrientation(deck?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
            toolPane.setVisibility(deck?View.GONE:View.VISIBLE);
            for(View v:new View[]{a.list,emptyBox})
                v.setLayoutParams(deck?stretch():new LinearLayout.LayoutParams(0,a.F,1));
        }
        toolbar.setVisibility(View.VISIBLE);
        int inset=editor||toolPane!=null?12:16;
        toolbar.setPadding(dp(inset),dp(editor?4:toolPane!=null?4:12),dp(inset),dp(8));
        heading.setVisibility(editor?View.GONE:View.VISIBLE);
        int gutter=dp(editor||narrow?8:12);
        a.label.setPadding(gutter,0,gutter,0);
        a.label.setGravity(Gravity.CENTER_VERTICAL|(editor?Gravity.END:Gravity.START));
        sideTarget.setVisibility(editor?View.VISIBLE:View.GONE);
        updateTargetLabel();
        searchRow.setVisibility(deck?View.GONE:View.VISIBLE);
        quick.setVisibility(deck?View.GONE:View.VISIBLE);
        types.setVisibility(View.VISIBLE);typingCount.setVisibility(View.GONE);
        match.setVisibility(editor?View.VISIBLE:View.GONE);
        catalogSort.setVisibility(editor?View.GONE:View.VISIBLE);
        deckSort.setVisibility(editor&&!deck?View.VISIBLE:View.GONE);
        if(wide){
            if(content.getChildAt(0)!=split.root){
                content.removeAllViews();content.addView(split.root,a.F,a.F);
                entering=true;
            }
            if(!split.deckId.equals(a.editorState.key))split.side=false;
            split.show(target);
            columns();filtersChanged();
            if(entering||!split.deckId.equals(a.editorState.key)){
                split.deckId=a.editorState.key;
                a.editorState.restore(false);
            }
            return;
        }
        refreshSection();
        if(browsing()){
            if(content.getChildAt(0)!=gridPage){
                content.removeAllViews();content.addView(gridPage,a.F,a.F);
            }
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
        if(!a.shortLandscape()&&(section.equals("MATCHES")||section.equals("VERSIONS")||section.equals("ANALYSIS"))){
            TextView title=a.heading(section.substring(0,1)+section.substring(1).toLowerCase(Locale.ROOT),21);
            title.setPadding(dp(16),dp(6),dp(16),dp(4));content.addView(title,a.F,a.W);
        }
        content.addView(current,stretch());
    }
    boolean swipeArea(float y){
        if(!browsing()&&!section.equals("ANALYSIS")&&!section.equals("MATCHES")&&!section.equals("VERSIONS"))return false;
        View area=browsing()?(a.list.getVisibility()==View.VISIBLE?a.list:emptyBox):content;
        int[] at=new int[2];area.getLocationOnScreen(at);
        return y>=at[1]&&y<at[1]+area.getHeight();
    }
    private void meterTint(int text,int color){
        a.count.setTextColor(text);
        if(fill.getBackground()==null)fill.setBackground(a.pill(color,4));
        else ((GradientDrawable)fill.getBackground()).setColor(color);
    }
    void render(JSONObject reply,boolean full,boolean top){
        int previousLimit=colorLimit;
        colorLimit=reply.optInt("colorLimit",2);
        if(previousLimit!=colorLimit)filtersChanged();
        int limit=Math.max(1,reply.optInt("size",50));
        int tint=a.total>limit?a.DANGER:a.total==limit?a.GOLD:a.MINT;
        int bar=a.total==limit?a.GOLD_FILL:tint;
        if(countTint!=tint||fillTint!=bar||top){
            if(tintChange!=null)tintChange.cancel();
            if(!top&&fillTint!=0&&rules.isShown()&&a.motion()){
                int text=a.count.getCurrentTextColor();
                int from=((GradientDrawable)fill.getBackground()).getColor().getDefaultColor();
                ArgbEvaluator mix=new ArgbEvaluator();
                tintChange=ValueAnimator.ofFloat(0,1);
                tintChange.setDuration(145);tintChange.setInterpolator(a.ease);
                tintChange.addUpdateListener(v->meterTint((int)mix.evaluate(v.getAnimatedFraction(),text,tint),
                    (int)mix.evaluate(v.getAnimatedFraction(),from,bar)));
                tintChange.start();
            }else meterTint(tint,bar);
            countTint=tint;fillTint=bar;
        }
        int capacity=Math.min(1000,a.total*1000/limit);
        if(top||lastCapacity!=capacity){
            fill.animate().cancel();
            if(!top&&a.motion())fill.animate().scaleX(capacity/1000f).setDuration(145).setInterpolator(a.ease);
            else fill.setScaleX(capacity/1000f);
            lastCapacity=capacity;
        }
        boolean draft=reply.optBoolean("underfilledOnly");
        int issues=a.issues.length();
        String deckName=a.title.getText().toString();
        if(!deckName.equals(identity.getTag())){
            identity.setTag(deckName);
            identity.setContentDescription("Edit deck details, "+deckName);
        }
        String label=!a.editable?"Locked":issues==0?"Legal":draft?"Draft":issueLabel(issues);
        if(top||!TextUtils.equals(a.count.getText(),(CharSequence)rules.getTag())||!status.equals(label)){
            rules.setTag(a.count.getText());
            rules.setContentDescription("Check deck rules, "+a.total+" of "+limit+", "+label);
        }
        if(!status.equals(label)){
            if(!top&&legal.isShown()&&!status.isEmpty())a.arrive(legal);
            status=label;legal.setText(label);
            legal.setTextColor(!a.editable||draft?a.SUB:issues>0?a.DANGER:a.MINT);
        }
        int sideTotal=0;
        JSONArray entries=a.snapshot.optJSONArray("entries");
        for(int i=0;entries!=null&&i<entries.length();i++){
            JSONObject entry=entries.optJSONObject(i);
            if("CONSIDERING".equals(entry.optString("section")))sideTotal+=entry.optInt("quantity");
        }
        String sideLabel="Side "+sideTotal;
        if(!TextUtils.equals(targets[1].getText(),sideLabel))targets[1].setText(sideLabel);
        coverKey=reply.isNull("cover")?"":reply.optString("cover");
        showCover();
        JSONArray next=reply.optJSONArray("colors");
        if(next!=null&&!next.toString().equals(colors.toString())){
            colors=next;CardColor.bind(a,deckColors,colors);filtersChanged();
            if(!full)a.adapter.notifyDataSetChanged();
        }
        if(editor&&split!=null&&!top)
            split.refreshDeck();
        // An edit can return the previous view's rows if a page switch failed
        // or was superseded. Only a new view or deck can resolve that state.
        if(full&&(top||!resultsUnavailable())){
            waiting=false;failed=false;loadedDeck=a.inDeck;
            sideCards=sideCards(reply);
            boolean wasEmpty=visible.length()==0;
            update(top);
            if(!top&&deckPage()&&wasEmpty!=(visible.length()==0))showResults();
        }
    }
    void showResults(){
        if(visible.length()==0)a.arrive(emptyBox);
        else a.list.revealCards();
    }
    // Invoked only after the current search/filter request wins. A restored
    // scroll position or a recycled grid cell is not a new search.
    void resultsChanged(int before){
        int after=visible.length();
        if(!gridPage.isShown()||!a.tools.filterSheetClosed())return;
        if(before!=after&&!deckPage())a.roll(typing?typingCount:a.label,after-before);
        if((before==0)!=(after==0))showResults();
    }
    private void update(boolean top){
        if(resultsUnavailable())return;
        boolean deck=deckPage();
        visible=a.cards;
        if(deck){
            visible=new JSONArray();Arrays.fill(totals,0);
            JSONArray rows=side?sideCards:a.cards;
            for(int i=0;i<rows.length();i++){
                JSONObject card=rows.optJSONObject(i);
                String kind=card.optString("kind");
                for(int k=0;k<KINDS.length;k++)if(KINDS[k].equals(kind)){
                    totals[k]+=card.optInt(side?"side":"qty");break;
                }
            }
            int at=Arrays.asList(KINDS).indexOf(category);
            if(at<0||totals[at]==0)category="";
            categoryMenu.setText(category.isEmpty()?"All types":pretty(category));
            paintChip(categoryMenu,!category.isEmpty());
            for(int i=0;i<rows.length();i++){
                JSONObject card=rows.optJSONObject(i);
                if(card.optInt(side?"side":"qty")>0&&(category.isEmpty()||category.equals(card.optString("kind"))))
                    visible.put(card);
            }
        }
        resultCount();
        a.empty.setText(deck?(!a.editable?"Read-only deck":side?"Your side deck is empty":"Your deck is empty"):"No matching cards");
        // Explain the existing dock action. Duplicating Add cards here would
        // give the same destination two different entry points.
        boolean guide=deck&&a.editable&&a.getResources().getConfiguration().screenHeightDp>=460;
        emptyHint.setVisibility(guide?View.VISIBLE:View.GONE);
        if(guide)emptyHint.setText(side?"Choose Add cards to set cards aside.":
            "Choose Add cards to start building.");
        emptyAction.setText(deck?"Deck details":"Reset search and filters");
        emptyAction.setVisibility(deck&&a.editable?View.GONE:View.VISIBLE);
        // The catalog may have had zero results when it was detached. GridView
        // unregisters its adapter observer then, so set both states before mounting.
        boolean none=visible.length()==0;
        categoryMenu.setVisibility(deck&&!none?View.VISIBLE:View.GONE);
        actions.setVisibility(deck&&none?View.GONE:View.VISIBLE);
        a.list.setVisibility(none?View.GONE:View.VISIBLE);
        emptyBox.setVisibility(none?View.VISIBLE:View.GONE);
        a.adapter.notifyDataSetChanged();
        if(top)a.list.setSelection(0);
    }
    private void showCover(){
        // Reserve six em for the title after the portrait, spacing and edit icon.
        // The identity slot already excludes the meter and any wide-editor actions.
        boolean room=identity.getWidth()>=dp(44+10+16+8)+6*a.title.getTextSize();
        boolean show=room&&!coverKey.isEmpty()&&a.enabled("showArtwork",true);
        cover.setVisibility(show?View.VISIBLE:View.GONE);
        if(show)a.load(cover,coverKey,false);
    }
    private void resultCount(){
        if(resultsUnavailable()){
            a.label.setText("");typingCount.setText("");
            a.label.setContentDescription(null);typingCount.setContentDescription(null);
            return;
        }
        String count=java.text.NumberFormat.getIntegerInstance().format(visible.length());
        String destination=side?"Side":"Main";
        typingCount.setText(editor?destination+"  "+count:count);
        if(editor&&count.length()<=(narrow?1:3))count+=visible.length()==1?" card":" cards";
        a.label.setText(deckPage()?"":count);
        String matches=visible.length()+(visible.length()==1?" matching card":" matching cards");
        a.label.setContentDescription(deckPage()?null:matches);
        typingCount.setContentDescription(editor?(side?"Adding to side deck, ":"Adding to main deck, ")+matches:matches);
    }
    private void chooseCategory(){
        ArrayList<String> names=new ArrayList<>(),keys=new ArrayList<>();
        names.add("All types");keys.add("");
        for(int i=0;i<KINDS.length;i++)if(totals[i]>0){
            names.add(TYPES[i]+(totals[i]==1?"":"s")+"    "+totals[i]);keys.add(KINDS[i]);
        }
        a.tools.chooseOption(categoryMenu,side?"Side deck":"Main deck",names.toArray(new String[0]),keys.indexOf(category),i->{
            category=keys.get(i);update(true);showResults();
        });
    }
}
