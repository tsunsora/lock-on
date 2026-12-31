package app.lockon.rustlab;

import android.content.ClipData;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;
import org.json.*;
import static app.lockon.rustlab.DeckTools.*;
import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** The library is kept alive across navigation so search, folder and scroll position survive. */
final class DeckLibrary {
    private static final int F=MATCH_PARENT, W=WRAP_CONTENT;
    private static final String[] SORTS={"Last edited","Name","Win rate","Deck size","Folder","Games"};
    private static final String[] STATES={"All","Legal","Drafts","Conflicts"};
    private final MainActivity a;
    private final LinearLayout root, filters, tabs;
    private final TextView heading, create, clear;
    private final MainActivity.PressButton sort, switcher;
    private final EditText search;
    private final FrameLayout content;
    private final MobileScroll.Grid list;
    private final ScrollView emptySearch;
    private final TextView emptyMessage;
    private final List<JSONObject> displayed=new ArrayList<>();
    private final Map<String,Integer> folders=new LinkedHashMap<>();
    private final List<JSONObject> rows=new ArrayList<>();
    private final List<String> queries=new ArrayList<>();
    private final Adapter adapter=new Adapter();
    private final HorizontalScrollView dropArea;
    private final LinearLayout targets;
    private View welcome;
    private boolean gallery, canUndo;
    private int order, status, serial;
    private final int[] counts=new int[STATES.length];
    private boolean showTabs, conflicts;
    // null = all folders, empty = no folder.
    private String folder;
    private ListPopupWindow openPopup;

    DeckLibrary(MainActivity owner,boolean rail){
        a=owner;
        gallery=a.getPreferences(0).getBoolean("libraryGallery",!a.shortLandscape()&&a.enabled("showArtwork",true));
        order=a.getPreferences(0).getInt("librarySort",0);
        if(order<0||order>=SORTS.length)order=0;
        root=a.box(true);
        root.setGravity(Gravity.TOP);
        boolean shortWindow=a.getResources().getConfiguration().screenHeightDp<480;
        root.setPadding(0,dp(shortWindow?4:12),0,0);
        LinearLayout header=a.box(false);
        header.setPadding(dp(16),0,dp(16),dp(shortWindow?8:12));
        heading=a.heading("My decks",26);
        heading.setSingleLine();heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setCompoundDrawablePadding(dp(6));
        heading.setMinHeight(dp(48));
        if(android.os.Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        heading.setOnClickListener(v->folderMenu());
        a.interactive(heading,10);
        // Keep the disclosure arrow beside the folder name, even on a tablet.
        FrameLayout titleSlot=new FrameLayout(a);
        titleSlot.addView(heading,W,W);
        header.addView(titleSlot,a.flex());
        create=a.primary("New deck",v->newDeck());
        create.setSingleLine();create.setMinHeight(dp(48));create.setPadding(dp(14),0,dp(14),0);
        create.setBackground(a.pill(a.FILL,14));
        if(!compact()){
            create.setCompoundDrawablesRelative(a.inlineIcon("plus",create.getCurrentTextColor()),null,null,null);
            create.setCompoundDrawablePadding(dp(6));
        }
        header.addView(create,margin(W,W,8,0));
        root.addView(header,F,W);

        filters=a.box(false);filters.setPadding(dp(16),0,dp(16),0);
        LinearLayout bar=a.box(false);
        search=new EditText(a);search.setSingleLine();search.setBackground(null);
        search.setTextColor(a.INK);search.setHintTextColor(a.SUB);search.setTextSize(15*a.fontScale);
        search.setPadding(dp(12),0,dp(8),0);
        search.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        a.searchSurface(bar,search);
        a.searchHint(search,"Search decks or cards","Search");
        search.setOnEditorActionListener((v,id,key)->{hideKeyboard();return true;});
        bar.addView(search,new LinearLayout.LayoutParams(0,F,1));
        clear=a.iconButton("x","Clear search",v->search.setText(""));
        clear.setVisibility(GONE);
        bar.addView(clear,margin(dp(48),F,8,0));
        filters.addView(bar,new LinearLayout.LayoutParams(0,dp(48),1));
        LinearLayout tools=a.box(false);tools.setBackground(a.pill(a.PANEL,14));
        sort=a.iconButton("sort","Sort by "+SORTS[order],v->sortMenu());
        updateSort();
        tools.addView(sort,dp(48),F);
        switcher=a.iconButton("list","List view",v->layout(!gallery));
        tools.addView(switcher,margin(dp(48),F,8,0));
        filters.addView(tools,margin(W,dp(48),8,0));
        root.addView(filters,F,W);

        tabs=a.box(false);tabs.setPadding(dp(16),dp(8),dp(16),0);
        for(int i=0;i<STATES.length;i++){
            int index=i;
            TextView tab=a.text("",13,a.SUB,true);
            tab.setFontFeatureSettings("tnum");
            tab.setGravity(Gravity.CENTER);tab.setMaxLines(1);
            tab.setAutoSizeTextTypeUniformWithConfiguration(10,Math.max(12,(int)(14*a.fontScale)),1,android.util.TypedValue.COMPLEX_UNIT_SP);
            tab.setOnClickListener(v->{if(status!=index){status=index;filter(true);}});
            tab.setFocusable(true);SelectionMark.tab(a,tab);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(48),1);
            if(i>0)lp.setMarginStart(dp(8));
            tabs.addView(tab,lp);
        }
        root.addView(tabs,F,W);
        dropArea=new HorizontalScrollView(a);
        dropArea.setOverScrollMode(View.OVER_SCROLL_NEVER);
        dropArea.setHorizontalScrollBarEnabled(false);targets=a.box(false);
        targets.setPadding(dp(16),0,dp(16),0);
        dropArea.addView(targets,W,F);dropArea.setVisibility(GONE);
        root.addView(dropArea,F,dp(52));

        content=new FrameLayout(a);
        list=new MobileScroll.Grid(a);
        // Let rows scroll up to the bottom dock. A side rail leaves an exposed page edge.
        list.setPadding(dp(16),dp(shortWindow?8:12),dp(16),rail?dp(16):0);
        list.setHorizontalSpacing(dp(12));
        list.setVerticalScrollbarPosition(View.SCROLLBAR_POSITION_RIGHT);
        list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setAdapter(adapter);content.addView(list,F,F);
        list.addOnLayoutChangeListener((v,x,y,r,b,ox,oy,or,ob)->{
            if(r-x!=or-ox)list.post(()->columns(list.getWidth()));
        });
        layout(gallery);
        // Keep the recovery action reachable with the keyboard open or large text.
        emptySearch=new MobileScroll.Panel(a);emptySearch.setFillViewport(true);
        LinearLayout recovery=a.box(true);recovery.setGravity(Gravity.CENTER);
        recovery.setPadding(dp(24),dp(12),dp(24),dp(12));
        emptySearch.addView(recovery,F,W);
        emptyMessage=a.text("",15,a.SUB,false);emptyMessage.setGravity(Gravity.CENTER);
        emptyMessage.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        recovery.addView(emptyMessage,F,W);
        recovery.addView(a.button("Show all decks",v->{
            hideKeyboard();folder=null;status=0;
            if(search.length()>0)search.setText("");else filter(true);
        }),margin(W,W,0,12));
        content.addView(emptySearch,F,F);
        root.addView(content,new LinearLayout.LayoutParams(F,0,1));
        content.setVisibility(GONE);filters.setVisibility(GONE);tabs.setVisibility(GONE);
        create.setVisibility(GONE);heading.setEnabled(false);
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable text){
                int visibility=text.length()>0?VISIBLE:GONE;
                if(compact()&&clear.getVisibility()!=visibility){
                    // Give the typed query the magnifier's space when Clear appears.
                    search.setCompoundDrawablesRelative(visibility==VISIBLE?null:a.inlineIcon("search",a.SUB),null,null,null);
                }
                clear.setVisibility(visibility);filter(true);
            }
        });
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){}
            public void onViewDetachedFromWindow(View v){if(openPopup!=null)openPopup.dismiss();}
        });
    }

    View view(){return root;}
    boolean empty(){return rows.isEmpty();}
    int dp(int i){return a.dp(i);}
    private boolean compact(){return a.phone.pageWidth()<dp(352)||a.getResources().getConfiguration().fontScale*a.fontScale>1.2f;}
    private LinearLayout.LayoutParams margin(int width,int height,int left,int top){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(width,height);
        lp.leftMargin=dp(left);lp.topMargin=dp(top);return lp;
    }
    private void hideKeyboard(){
        search.clearFocus();
        InputMethodManager ime=(InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE);
        if(ime!=null)ime.hideSoftInputFromWindow(search.getWindowToken(),0);
    }
    void focusSearch(){
        if(filters.getVisibility()!=VISIBLE)return;
        search.requestFocus();
        InputMethodManager ime=(InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE);
        if(ime!=null)ime.showSoftInput(search,InputMethodManager.SHOW_IMPLICIT);
    }

    void refresh(){
        int request=++serial;
        a.query("library","",0,data->{
            if(serial!=request)return;
            Set<String> previous=new HashSet<>();
            for(JSONObject row:rows)previous.add(row.optString("id"));
            rows.clear();queries.clear();folders.clear();
            conflicts=false;
            boolean legal=false,drafts=false;
            JSONArray names=data.optJSONArray("folders"),items=data.optJSONArray("rows");
            for(int i=0;names!=null&&i<names.length();i++)folders.put(names.optString(i),0);
            for(int i=0;items!=null&&i<items.length();i++){
                JSONObject row=items.optJSONObject(i);
                String f=value(row,"folder");
                folders.put(f,folders.getOrDefault(f,0)+1);
                rows.add(row);
                conflicts|=row.optBoolean("conflict");
                legal|=row.optBoolean("legal")&&!row.optBoolean("conflict");
                drafts|=!row.optBoolean("legal")||row.optBoolean("conflict");
                queries.add(fold(row.optString("name")+" "+f+" "+row.optString("cards")+" "+
                    row.optString("notes")+" "+join(row.optJSONArray("tags")," ")));
            }
            if(folder!=null&&!folders.containsKey(folder))folder=null;
            // A search should never move the library under the user's finger.
            // Show quick filters based on the entire library, not each keystroke.
            if(status==3&&!conflicts)status=0;
            showTabs=conflicts||legal&&drafts;
            canUndo=data.optBoolean("undo");
            boolean first=rows.isEmpty();
            create.setVisibility(first?GONE:VISIBLE);
            heading.setEnabled(!first||canUndo);
            heading.setCompoundDrawablesRelative(null,null,heading.isEnabled()?a.inlineIcon("chevd",a.SUB):null,null);
            filters.setVisibility(first||dropArea.getVisibility()==VISIBLE?GONE:VISIBLE);
            if(welcome!=null){content.removeView(welcome);welcome=null;}
            if(first){
                welcome=firstDeck(data.optJSONArray("picks"));
                content.addView(welcome,F,F);
                folder=null;status=0;
            }
            filter(false);
            for(int i=0;i<displayed.size();i++){
                if(!previous.contains(displayed.get(i).optString("id"))){
                    list.setSelection(i);
                    break;
                }
            }
            content.setVisibility(VISIBLE);
            if(root.isAttachedToWindow())a.phone.notices.reposition();
        });
    }

    void toTop(){MobileScroll.toTop(a,list);}
    private void columns(int width){
        int minimum=gallery?280:328;
        int count=Math.max(1,(width-dp(20))/dp(minimum+12));
        // A column change resets GridView's attached rows. Request the new layout
        // outside the current layout pass, including on the first tablet frame.
        list.setNumColumns(count);
    }
    private void layout(boolean value){
        boolean changed=gallery!=value;
        list.changeLayout(adapter,()->{
            gallery=value;
            columns(list.getWidth()>0?list.getWidth():a.getResources().getDisplayMetrics().widthPixels);
            list.setVerticalSpacing(dp(gallery?16:8));
        });
        if(changed)a.getPreferences(0).edit().putBoolean("libraryGallery",value).apply();
        switcher.symbol(a.icon(gallery?"list":"grid",a.INK));
        switcher.setContentDescription(gallery?"List view":"Gallery view");
        switcher.setTooltipText(switcher.getContentDescription());
        if(changed)a.arrive(list);
    }
    private void updateTabs(){
        boolean visible=!rows.isEmpty()&&(showTabs||status!=0)&&dropArea.getVisibility()!=VISIBLE;
        tabs.setVisibility(visible?VISIBLE:GONE);
        if(!visible)return;
        for(int i=0;i<tabs.getChildCount();i++){
            TextView tab=(TextView)tabs.getChildAt(i);
            tab.setVisibility(i==3&&!conflicts?GONE:VISIBLE);
            String text=conflicts&&compact()?STATES[i]:STATES[i]+"  "+counts[i];
            tab.setContentDescription(STATES[i]+", "+counts[i]);
            if(!text.contentEquals(tab.getText()))tab.setText(text);
            if(tab.isSelected()==(i==status))continue;
            tab.setSelected(i==status);
            tab.setTextColor(i==status?a.MINT:a.SUB);
        }
    }
    private void filter(boolean top){
        String query=fold(search.getText().toString().trim());
        Arrays.fill(counts,0);
        displayed.clear();
        for(int i=0;i<rows.size();i++){
            JSONObject item=rows.get(i);
            boolean conflict=item.optBoolean("conflict");
            if(!query.isEmpty()&&!queries.get(i).contains(query))continue;
            if(folder!=null&&!folder.equals(value(item,"folder")))continue;
            int mode=!conflict&&item.optBoolean("legal")?1:2;
            counts[0]++;counts[mode]++;if(conflict)counts[3]++;
            if(status==0||status==mode||status==3&&conflict)displayed.add(item);
        }
        String name=folder==null?"My decks":folder.isEmpty()?"No folder":folder;
        boolean count=!showTabs&&status==0&&(folder!=null||!query.isEmpty());
        heading.setText(count&&!compact()?name+"  "+counts[0]:name);
        String menu=rows.isEmpty()?"":", folders and import";
        if(canUndo)menu+=", Undo last deletion";
        heading.setContentDescription(heading.isEnabled()?name+(count?", "+counts[0]:"")+menu:null);
        updateTabs();
        switch(order){
            case 1:displayed.sort(Comparator.comparing(r->value(r,"name"),String.CASE_INSENSITIVE_ORDER));break;
            case 2:displayed.sort((x,y)->Double.compare(winRate(y),winRate(x)));break;
            case 3:displayed.sort((x,y)->Integer.compare(y.optInt("main"),x.optInt("main")));break;
            case 4:displayed.sort(Comparator.comparing(r->value(r,"folder"),String.CASE_INSENSITIVE_ORDER));break;
            case 5:displayed.sort((x,y)->Integer.compare(y.optInt("games"),x.optInt("games")));break;
            default:displayed.sort((x,y)->Long.compare(y.optLong("updated"),x.optLong("updated")));
        }
        adapter.notifyDataSetChanged();
        if(top){list.setSelection(0);if(!search.hasFocus())a.arrive(list);}
        list.setVisibility(displayed.isEmpty()?GONE:VISIBLE);
        emptySearch.setVisibility(displayed.isEmpty()&&!rows.isEmpty()?VISIBLE:GONE);
        if(emptySearch.getVisibility()==VISIBLE){
            emptyMessage.setText(!query.isEmpty()?"No matching decks":
                status==1?"No legal decks here yet":status==2?"No drafts here":status==3?"No conflicts here":
                "This folder is empty. Create a deck here or move one into it.");
        }
    }
    /** Match "zaku ii" to "Zaku Ⅱ" and "lodz" to "Łódź", like the card search in Rust. */
    static String fold(String text){
        String plain=text.toLowerCase(Locale.ROOT);
        for(int i=0;i<plain.length();i++)if(plain.charAt(i)>127){
            plain=java.text.Normalizer.normalize(plain,java.text.Normalizer.Form.NFKD).replaceAll("\\p{M}+","")
                .replace("ł","l").replace("ø","o").replace("đ","d").replace("ß","ss").replace("æ","ae").replace("œ","oe")
                .replace("ν","nu").replace("ξ","xi").replace("∀","turn a")
                .replaceAll("[’‘ʼ]","'").replaceAll("[“”]","\"").replaceAll("[‐‑–—]","-");
            break;
        }
        return plain;
    }
    private String existing(String name){
        String wanted=name.trim();
        for(String f:folders.keySet())if(f.equalsIgnoreCase(wanted))return f;
        return wanted;
    }
    private static double winRate(JSONObject row){
        int games=row.optInt("games");return games==0?-1:row.optInt("wins")/(double)games;
    }
    // All menu entries share the palette, 48 dp touch rows and the active-choice mark.
    private static final class Choice {
        final String label, icon;
        final int count;
        final Runnable run;
        Choice(String label,String icon,Runnable run){this(label,icon,-1,run);}
        Choice(String label,String icon,int count,Runnable run){
            this.label=label;this.icon=icon;this.count=count;this.run=run;
        }
    }
    private void show(View anchor,List<Choice> choices){
        hideKeyboard();
        if(openPopup!=null)openPopup.dismiss();
        ListPopupWindow popup=new ListPopupWindow(a);
        popup.setAnchorView(anchor);popup.setModal(true);
        if(!a.motion())popup.setAnimationStyle(0);
        popup.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NOT_NEEDED);
        popup.setWidth(Math.min(dp(270),root.getWidth()-dp(32)));
        popup.setVerticalOffset(dp(4));
        int[] position=new int[2];anchor.getLocationInWindow(position);
        int center=position[0]+anchor.getWidth()/2;
        root.getLocationInWindow(position);
        popup.setDropDownGravity(center>position[0]+root.getWidth()/2?Gravity.END:Gravity.START);
        popup.setBackgroundDrawable(a.pill(a.PANEL,16));
        popup.setAdapter(new BaseAdapter(){
            public int getCount(){return choices.size();}
            public Object getItem(int i){return choices.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                Choice c=choices.get(i);
                int color=c.icon.equals("trash")?a.DANGER:c.icon.equals("check")?a.MINT:a.INK;
                LinearLayout row=old instanceof LinearLayout?(LinearLayout)old:a.box(false);
                if(row.getChildCount()==0){
                    row.setMinimumHeight(dp(48));
                    row.setPaddingRelative(dp(12),dp(8),dp(12),dp(8));
                    TextView label=a.text("",15,color,false);
                    label.setMaxLines(2);label.setEllipsize(TextUtils.TruncateAt.END);
                    label.setCompoundDrawablePadding(dp(12));
                    row.addView(label,a.flex());
                    TextView count=a.text("",13,a.SUB,false);
                    count.setFontFeatureSettings("tnum");
                    row.addView(count,margin(W,W,12,0));
                }
                TextView label=(TextView)row.getChildAt(0),count=(TextView)row.getChildAt(1);
                label.setText(c.label);label.setTextColor(color);
                // Reserve the checkmark column even for unselected sort choices.
                label.setPaddingRelative(c.icon.isEmpty()?dp(32):0,0,0,0);
                label.setCompoundDrawablesRelative(c.icon.isEmpty()?null:a.inlineIcon(c.icon,color),null,null,null);
                count.setVisibility(c.count<0?GONE:VISIBLE);
                if(c.count>=0)count.setText(String.valueOf(c.count));
                row.setContentDescription(c.count<0?c.label:c.label+", "+c.count);
                return row;
            }
        });
        popup.setOnDismissListener(()->{if(openPopup==popup)openPopup=null;});
        popup.setOnItemClickListener((p,v,i,id)->{popup.dismiss();if(a.ready)choices.get(i).run.run();});
        openPopup=popup;popup.show();
        MobileScroll.style(a,popup.getListView());
        popup.getListView().setDivider(new ColorDrawable(Color.TRANSPARENT));
        popup.getListView().setDividerHeight(dp(8));
        popup.getListView().setPadding(dp(4),dp(4),dp(4),dp(4));
        // ListPopupWindow creates the ListView on first show. Re-measure the
        // existing window with its final dividers before the first frame.
        popup.show();
    }
    private void updateSort(){
        sort.symbol(a.icon("sort",order==0?a.INK:a.MINT));
        sort.setContentDescription("Sort by "+SORTS[order]);
        sort.setTooltipText(sort.getContentDescription());
    }
    private void sortMenu(){
        List<Choice> choices=new ArrayList<>();
        for(int i=0;i<SORTS.length;i++){
            int selected=i;
            choices.add(new Choice(SORTS[i],order==i?"check":"",()->{
                order=selected;
                a.getPreferences(0).edit().putInt("librarySort",order).apply();
                updateSort();filter(true);
            }));
        }
        if(tabs.getVisibility()!=VISIBLE){
            for(int i=1;i<=2;i++){
                int index=i;
                choices.add(new Choice("Show "+(i==1?"legal decks":"drafts"),"sliders",counts[i],()->{
                    status=index;filter(true);
                }));
            }
        }
        show(sort,choices);
    }
    private void select(String f){folder=f;status=0;filter(true);}
    private void folderMenu(){
        List<Choice> choices=new ArrayList<>();
        if(canUndo)choices.add(new Choice("Undo last deletion","undo",()->a.send("undoDelete","",0)));
        if(rows.isEmpty()){show(heading,choices);return;}
        choices.add(new Choice("All decks",folder==null?"check":"decks",rows.size(),()->select(null)));
        for(String f:folders.keySet()){
            String label=f.isEmpty()?"No folder":f;
            choices.add(new Choice(label,f.equals(folder)?"check":"folder",folders.get(f),()->select(f)));
        }
        choices.add(new Choice("New folder","folderplus",()->prompt(a,"New folder","Folder name","",name->
            a.apply("folder",obj("name",name).toString(),0,()->{folder=existing(name);status=0;refresh();}))));
        if(folder!=null&&!folder.isEmpty()){
            String current=folder;
            choices.add(new Choice("Rename folder","edit",()->prompt(a,"Rename folder","Folder name",current,name->
                a.apply("folder",obj("old",current,"name",name).toString(),0,()->{
                    folder=name.trim().equalsIgnoreCase(current)?name.trim():existing(name);refresh();
                }))));
            choices.add(new Choice("Remove folder","trash",()->confirm(a,"Remove folder?",
                "Decks in "+current+" will become unfiled.","Remove",()->a.send("folder",obj("old",current).toString(),0))));
        }
        choices.add(new Choice("Import deck","download",()->ExchangeTools.importDeck(a)));
        show(heading,choices);
    }
    private void newDeck(){
        hideKeyboard();
        prompt(a,"New deck","Deck name","",name->{
            if(!a.ready)return;
            String dest=folder;
            status=0;search.setText("");
            if(dest==null||dest.isEmpty())a.send("new",name,0);
            else a.apply("new",name,0,()->saveDetails(name,dest,null));
        },"Import a list",name->ExchangeTools.importDeck(a,name));
    }
    private void saveDetails(String name,String dest,Runnable success){
        JSONObject d=a.snapshot;
        a.apply("metadata",obj("name",name,"folder",dest==null?"":dest,
            "notes",value(d,"notes"),"tags",d.optJSONArray("tags")).toString(),0,success);
    }

    // Reconcile by stable id before dispatch. The list may have been reordered
    // by a restore or sync while a prompt was being read.
    private void withDeck(JSONObject item,Runnable action){
        if(!a.ready)return;
        String id=item.optString("id");
        if(id.isEmpty())return;
        if(id.equals(a.editorState.key)){action.run();return;}
        for(JSONObject row:rows){
            if(!id.equals(row.optString("id")))continue;
            a.apply("switch",id,row.optInt("index"),()->{
                if(id.equals(a.editorState.key))action.run();
                else a.notice("The deck list changed. Select the deck again.");
            });
            return;
        }
        a.notice("This deck is no longer available.");
    }
    private void open(JSONObject item){
        if(!a.ready)return;
        hideKeyboard();
        if(item.optBoolean("conflict"))withDeck(item,()->a.openSection("VERSIONS"));
        // Pass the tapped ID and index together. During a library refresh the
        // old row's index may already belong to another deck in Rust.
        else a.send("switch",item.optString("id"),item.optInt("index"));
    }
    private void actions(JSONObject item,View anchor){
        String name=item.optString("name");
        List<Choice> choices=new ArrayList<>();
        if(item.optBoolean("conflict")){
            choices.add(new Choice("Review conflicts","alert",()->withDeck(item,()->a.openSection("VERSIONS"))));
        }else{
            choices.add(new Choice("Rename","edit",()->prompt(a,"Rename deck","Deck name",name,newName->
                withDeck(item,()->saveDetails(newName,value(a.snapshot,"folder"),null)))));
            choices.add(new Choice("Move to folder","folder",()->moveMenu(item,anchor)));
        }
        choices.add(new Choice("Duplicate","copy",()->prompt(a,"Duplicate deck","Deck name",name+" (copy)",newName->
            withDeck(item,()->a.send("duplicate",newName,0)))));
        choices.add(new Choice("Export deck","export",()->withDeck(item,()->a.openSection("EXPORT"))));
        if(!item.optBoolean("conflict"))
            choices.add(new Choice("Delete","trash",()->{
                Runnable remove=()->withDeck(item,a::deleteDeck);
                if(canUndo)confirm(a,"Delete this deck?",name+"\nThis replaces the last deletion you can undo.","Delete",remove);
                else remove.run();
            }));
        show(anchor,choices);
    }
    private void moveMenu(JSONObject item,View anchor){
        List<Choice> choices=new ArrayList<>();
        LinkedHashSet<String> destinations=new LinkedHashSet<>(folders.keySet());
        destinations.add("");
        for(String f:destinations){
            String label=f.isEmpty()?"No folder":f;
            choices.add(new Choice(label,f.equals(value(item,"folder"))?"check":"folder",()->move(item,f)));
        }
        choices.add(new Choice("New folder","folderplus",()->move(item,null)));
        show(anchor,choices);
    }
    private void move(JSONObject item,String dest){
        if(dest==null){
            prompt(a,"New folder","Folder name","",name->move(item,name));
            return;
        }
        withDeck(item,()->{
            String previous=value(a.snapshot,"folder");
            if(previous.equals(dest))return;
            saveDetails(value(a.snapshot,"name"),dest,()->{
                String current=value(a.snapshot,"folder");
                a.phone.notices.show("folder",current.isEmpty()?"Removed from folder":"Moved to "+current,
                    value(a.snapshot,"name"),()->withDeck(item,()->{
                        if(current.equals(value(a.snapshot,"folder")))
                            saveDetails(value(a.snapshot,"name"),previous,()->a.saved("Move undone"));
                        else a.problem("This deck has moved again.");
                    }));
            });
        });
    }

    private void addTarget(JSONObject item,String dest){
        TextView chip=a.button(dest==null?"New folder":dest.isEmpty()?"No folder":dest,null);
        chip.setBackground(a.pill(a.PANEL,10));chip.setPadding(dp(12),0,dp(12),0);
        chip.setSingleLine();chip.setMaxWidth(dp(180));chip.setEllipsize(TextUtils.TruncateAt.END);
        chip.setOnDragListener((v,event)->{
            if(event.getLocalState()!=item)return false;
            switch(event.getAction()){
                case DragEvent.ACTION_DRAG_ENTERED:
                    v.setBackground(a.pill(a.FILL,10));chip.setTextColor(a.ON_FILL);break;
                case DragEvent.ACTION_DRAG_EXITED:
                    v.setBackground(a.pill(a.PANEL,10));chip.setTextColor(a.MINT);break;
                case DragEvent.ACTION_DROP:move(item,dest);break;
            }
            return true;
        });
        targets.addView(chip,margin(W,dp(48),targets.getChildCount()==0?0:8,0));
    }
    private boolean drag(DeckRow row){
        JSONObject item=row.item;
        if(item.optBoolean("conflict")||!a.ready)return false;
        hideKeyboard();targets.removeAllViews();addTarget(item,null);addTarget(item,"");
        for(String dest:folders.keySet())if(!dest.isEmpty())addTarget(item,dest);
        dropArea.scrollTo(0,0);
        filters.setVisibility(GONE);tabs.setVisibility(GONE);dropArea.setVisibility(VISIBLE);
        dropArea.setOnDragListener((v,e)->{
            if(e.getLocalState()!=item)return false;
            if(e.getAction()==DragEvent.ACTION_DRAG_ENDED)dropArea.post(this::endDrag);
            return true;
        });
        // Let the newly exposed drop targets receive the initial drag event.
        dropArea.postOnAnimation(()->{
            if(!row.isAttachedToWindow()||row.item!=item||
                !row.startDragAndDrop(ClipData.newPlainText("Deck",item.optString("name")),
                    new View.DragShadowBuilder(row),item,0))endDrag();
        });
        return true;
    }
    private void endDrag(){
        filters.setVisibility(rows.isEmpty()?GONE:VISIBLE);
        dropArea.setVisibility(GONE);dropArea.setOnDragListener(null);targets.removeAllViews();
        updateTabs();
    }

    private View firstDeck(JSONArray picks){
        ScrollView scroll=new MobileScroll.Panel(a);scroll.setFillViewport(true);
        LinearLayout body=a.box(true);body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(16),dp(8),dp(16),dp(24));scroll.addView(body,F,W);
        int width=a.getResources().getConfiguration().screenWidthDp>512?dp(480):F;
        // Keep actions near the thumb. The introduction yields space first on a short screen.
        LinearLayout intro=a.box(true);intro.setGravity(Gravity.CENTER);
        body.addView(intro,new LinearLayout.LayoutParams(width,W,1));
        int height=a.getResources().getConfiguration().screenHeightDp;
        if(height>=480&&picks!=null&&picks.length()>0&&a.enabled("showArtwork",true)){
            Cover cover=new Cover(true);
            cover.setBackground(a.pill(a.RAISED,20));cover.setClipToOutline(true);
            intro.addView(cover,F,dp(height<640?108:154));
            a.load(cover,picks.optString(0),true,true);
        }
        TextView heading=a.heading("Build your first deck",22);heading.setGravity(Gravity.CENTER);
        intro.addView(heading,margin(F,W,0,intro.getChildCount()>0?20:0));
        TextView hint=a.text("Your draft saves as you add cards.",15,a.SUB,false);
        hint.setGravity(Gravity.CENTER);hint.setMaxWidth(dp(312));
        hint.setLineSpacing(dp(3),1);hint.setPadding(dp(8),0,dp(8),0);
        intro.addView(hint,margin(W,W,0,8));
        TextView create=a.primary("New deck",v->newDeck());
        create.setCompoundDrawablesRelative(a.inlineIcon("plus",create.getCurrentTextColor()),null,null,null);
        TextView paste=a.button("Import deck",v->ExchangeTools.importDeck(a));
        paste.setCompoundDrawablesRelative(a.inlineIcon("download",a.MINT),null,null,null);
        for(TextView action:new TextView[]{create,paste}){
            // Center the glyph and label together on full-width actions.
            action.setCompoundDrawablePadding(dp(8));
            action.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                int end=Math.max(dp(16),(r-l-action.getCompoundDrawablePadding()
                    -action.getCompoundDrawablesRelative()[0].getBounds().width()
                    -Math.round(action.getPaint().measureText(action.getText().toString())))/2-dp(2));
                if(v.getPaddingLeft()!=end)v.setPadding(end,0,end,0);
            });
            action.setMinHeight(dp(48));action.setPadding(dp(16),0,dp(16),0);
        }
        body.addView(create,margin(width,W,0,16));
        body.addView(paste,margin(width,W,0,8));
        if(!a.phone.syncShown()){
            TextView sync=a.button("Sync from another device",v->a.showPage("SYNC"));
            sync.setBackground(null);
            body.addView(sync,margin(width,W,0,8));
        }
        return scroll;
    }

    private static final int STRIP=0, COVER=1, INITIAL=2;
    private final class Adapter extends BaseAdapter {
        public int getCount(){return displayed.size();}
        public JSONObject getItem(int i){return displayed.get(i);}
        public long getItemId(int i){return i;}
        public int getViewTypeCount(){return 3;}
        public int getItemViewType(int i){
            if(!gallery)return STRIP;
            if(!a.enabled("showArtwork",true))return INITIAL;
            // GridView positions the next row from the last cell's height. Only
            // collapse a row to initials when none of its decks has a cover.
            int columns=Math.max(1,list.getNumColumns());
            int first=i-i%columns, end=Math.min(first+columns,getCount());
            for(int j=first;j<end;j++)if(!value(getItem(j),"art").isEmpty())return COVER;
            return INITIAL;
        }
        public View getView(int i,View old,ViewGroup parent){
            int type=getItemViewType(i);
            DeckRow row=old instanceof DeckRow&&((DeckRow)old).type==type?(DeckRow)old:new DeckRow(type);
            row.bind(getItem(i));return row;
        }
    }
    private static String age(long updated){
        if(updated<=0)return "";
        long mins=Math.max(0,System.currentTimeMillis()-updated)/60000;
        return mins==0?"Now":mins<60?mins+"m":mins<1440?(mins/60)+"h":(mins/1440)+"d";
    }
    /** A deck uses one illustration. Keep borders and rules out of the panorama. */
    private final class Cover extends ImageView {
        private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG), fade=new Paint();
        private final RectF dest=new RectF();
        private final boolean wide;
        Cover(boolean wide){super(a);this.wide=wide;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        @Override protected void onMeasure(int width,int height){
            // The metadata sets list height. A decoded bitmap must not stretch it.
            setMeasuredDimension(resolveSize(0,width),resolveSize(0,height));
        }
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
            super.onSizeChanged(w,h,oldW,oldH);
            if(wide&&h>0)fade.setShader(new LinearGradient(0,h*.68f,0,h,
                a.PANEL&0x00ffffff,a.PANEL,Shader.TileMode.CLAMP));
        }
        @Override protected void onDraw(Canvas canvas){
            Drawable drawable=getDrawable();
            Bitmap b=drawable instanceof BitmapDrawable?((BitmapDrawable)drawable).getBitmap():null;
            paint.setAlpha(255);
            if(drawable instanceof ArtFade){
                b=((ArtFade)drawable).art;
                paint.setAlpha(((ArtFade)drawable).advance());
            }
            if(b!=null){
                float scale=Math.max(getWidth()/(float)b.getWidth(),getHeight()/(float)b.getHeight())*(wide?1.12f:1.22f);
                float w=scale*b.getWidth(),h=scale*b.getHeight();
                float x=(getWidth()-w)*.56f;
                float y=Math.max(getHeight()-h,Math.min(0,getHeight()*.47f-h*.30f));
                dest.set(x,y,x+w,y+h);
                canvas.drawBitmap(b,null,dest,paint);
            }
            if(wide)canvas.drawRect(0,0,getWidth(),getHeight(),fade);
        }
    }

    private final class DeckRow extends FrameLayout {
        final int type;
        final TextView title,summary,size,time,score,more,initial;
        final Cover art;
        final LinearLayout colors;
        JSONObject item;
        DeckRow(int type){
            super(a);
            this.type=type;
            boolean banner=type==COVER;
            setBackground(a.pill(a.PANEL,16));setClipToOutline(true);
            setOnClickListener(v->open(item));
            setOnLongClickListener(v->drag(this));a.interactive(this,16);
            int coverWidth=banner?F:dp(type==INITIAL?48:compact()?64:72);
            int coverHeight=banner?dp(a.shortLandscape()?48:compact()?96:112):type==INITIAL?dp(48):F;
            initial=a.heading("",type==INITIAL?22:26);initial.setGravity(Gravity.CENTER);
            initial.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            initial.setTextColor(a.MINT);
            FrameLayout.LayoutParams mark=new FrameLayout.LayoutParams(coverWidth,coverHeight,Gravity.CENTER_VERTICAL);
            if(type==INITIAL){
                initial.setBackground(a.pill(a.RAISED,12));
                mark.leftMargin=dp(12);
                art=null;
            }else{
                initial.setBackgroundColor(a.RAISED);
                mark.gravity=Gravity.TOP;
                art=new Cover(banner);
            }
            addView(initial,mark);
            if(art!=null)addView(art,coverWidth,coverHeight);
            LinearLayout info=a.box(false);
            info.setPadding(dp(banner?16:12),dp(banner?8:12),dp(4),dp(12));
            FrameLayout.LayoutParams offset=new FrameLayout.LayoutParams(F,W);
            if(banner)offset.topMargin=coverHeight;else offset.leftMargin=mark.leftMargin+coverWidth;
            addView(info,offset);
            LinearLayout body=a.box(true);
            info.addView(body,a.flex());
            LinearLayout line=a.box(false);
            title=a.heading("",type==STRIP?17:19);
            title.setEllipsize(TextUtils.TruncateAt.END);
            line.addView(title,a.flex());
            colors=a.box(false);line.addView(colors,margin(W,W,8,0));
            body.addView(line,F,W);
            LinearLayout meta=a.box(false);
            summary=a.text("",13,a.SUB,false);
            summary.setGravity(Gravity.CENTER);
            // Match the conflict icon's line box so adjacent grid cells stay the same height.
            summary.setMinHeight(dp(24));
            size=a.text("",13,a.INK,true);size.setSingleLine();size.setFontFeatureSettings("tnum");
            summary.setSingleLine();summary.setEllipsize(TextUtils.TruncateAt.END);
            score=a.text("",12,a.SUB,false);score.setSingleLine();
            score.setEllipsize(TextUtils.TruncateAt.END);
            time=a.text("",12,a.SUB,false);time.setSingleLine();
            summary.setFontFeatureSettings("tnum");score.setFontFeatureSettings("tnum");time.setFontFeatureSettings("tnum");
            // The record gets exactly the remaining width, even on a resized
            // grid or when the system scales labels independently.
            LinearLayout.LayoutParams gap=a.flex();gap.leftMargin=dp(12);
            meta.addView(size,W,W);meta.addView(summary,margin(W,W,8,0));meta.addView(score,gap);
            score.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol)fitRecord(r-l);});
            meta.addView(time,margin(W,W,8,0));body.addView(meta,margin(F,W,0,4));
            more=a.iconButton("more","Deck actions",v->actions(item,v));
            info.addView(more,dp(48),dp(48));
        }
        private String record="",rate="";
        private void fitRecord(int room){
            String value=rate==null||score.getPaint().measureText(record)<=room?record:
                score.getPaint().measureText(rate)<=room?rate:"";
            if(!value.contentEquals(score.getText()))score.setText(value);
        }
        void bind(JSONObject data){
            item=data;
            String name=item.optString("name");
            // A single column can expand freely. Keep adjacent grid cells aligned.
            title.setMaxLines(list.getNumColumns()==1&&compact()?2:1);
            title.setText(name);more.setContentDescription("Actions for "+name);
            initial.setText(name.isEmpty()?"":name.substring(0,name.offsetByCodePoints(0,1)).toUpperCase(Locale.ROOT));
            if(art!=null)a.load(art,value(item,"art"),type==COVER,true);
            boolean conflict=item.optBoolean("conflict"),legal=item.optBoolean("legal");
            int issues=item.optInt("issueCount");
            String state=conflict?"Review":issues>0?BrowserPage.issueLabel(issues):legal?"Legal":"Draft";
            if(!state.contentEquals(summary.getText())){
                summary.setText(state);summary.setTextColor(conflict||issues>0?a.DANGER:legal?a.GOLD:a.SUB);
                summary.setCompoundDrawablesRelative(conflict?a.inlineIcon("alert",a.DANGER):null,null,null,null);
                summary.setCompoundDrawablePadding(dp(4));
                summary.setPadding(0,dp(2),0,dp(2));
                summary.setContentDescription(conflict?"Review conflicting versions":state);
            }
            size.setText(item.optInt("main")+"/"+item.optInt("limit",50));
            time.setText(age(item.optLong("updated")));
            // Avoid squeezing the count or a conflict warning in a narrow list row.
            time.setVisibility(order==0&&(type==COVER||!compact())?VISIBLE:GONE);
            CardColor.bind(a,colors,item.optJSONArray("colors"));
            String raw;
            if(item.optInt("games")>0){
                raw=item.optString("score");
                rate=raw.substring(raw.lastIndexOf('·')+1).trim();
                record=raw.replace("  0L","").replace("  0D","").replace("  "," ").replace("  ·  ","   ");
            }else{
                raw=record=folder==null?value(item,"folder"):"";
                rate=null; // Folder names ellipsize normally, without match score formatting.
            }
            fitRecord(score.getWidth());
            score.setContentDescription(raw);
        }
    }
}
