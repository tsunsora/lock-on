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
    private final LinearLayout root, header, filters, tabs;
    private final TextView heading, create, sort, listButton, gridButton, clear, undo;
    private final EditText search;
    private final FrameLayout content;
    private final GridView list;
    private final LinearLayout emptySearch;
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
    // null = all folders, empty = no folder.
    private String folder;
    private ListPopupWindow openPopup;

    DeckLibrary(MainActivity owner){
        a=owner;
        gallery=a.getPreferences(0).getBoolean("libraryGallery",false);
        root=a.box(true);
        root.setGravity(Gravity.TOP);
        root.setPadding(0,dp(8),0,0);
        header=a.box(false);
        header.setPadding(dp(16),0,dp(16),dp(8));
        heading=a.heading("My decks",24);
        heading.setSingleLine();heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setCompoundDrawablePadding(dp(6));
        heading.setMinHeight(dp(48));
        heading.setOnClickListener(v->folderMenu());
        a.interactive(heading,10);
        header.addView(heading,a.flex());
        create=a.primary("New deck",v->newDeck());
        if(!compact()){
            create.setCompoundDrawablesRelative(a.inlineIcon("plus",create.getCurrentTextColor()),null,null,null);
            create.setCompoundDrawablePadding(dp(6));
        }
        header.addView(create,margin(W,W,8,0));
        root.addView(header,F,W);

        filters=a.box(false);filters.setPadding(dp(16),0,dp(16),0);
        LinearLayout bar=a.box(false);bar.setBackground(a.pill(a.PANEL,12));
        search=new EditText(a);search.setSingleLine();search.setBackground(null);
        search.setTextColor(a.INK);search.setHintTextColor(a.SUB);search.setTextSize(15*a.fontScale);
        search.setPadding(dp(12),0,dp(4),0);search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        a.searchHint(search,"Deck or card","Search");
        search.setOnEditorActionListener((v,id,key)->{hideKeyboard();return true;});
        bar.addView(search,new LinearLayout.LayoutParams(0,F,1));
        clear=a.iconButton("x","Clear search",v->search.setText(""));
        clear.setBackground(null);clear.setVisibility(GONE);
        bar.addView(clear,dp(40),F);
        filters.addView(bar,new LinearLayout.LayoutParams(0,dp(48),1));
        sort=a.iconButton("sort","Sort by last edited",v->sortMenu());
        filters.addView(sort,margin(dp(44),dp(48),6,0));
        LinearLayout switcher=a.box(false);
        switcher.setPadding(dp(3),dp(3),dp(3),dp(3));switcher.setBackground(a.pill(a.PANEL,12));
        gridButton=a.iconButton("grid","Gallery view",v->layout(true));
        listButton=a.iconButton("list","List view",v->layout(false));
        switcher.addView(gridButton,dp(40),F);switcher.addView(listButton,dp(40),F);
        filters.addView(switcher,margin(W,dp(48),6,0));
        root.addView(filters,F,W);

        tabs=a.box(false);tabs.setPadding(dp(16),dp(4),dp(16),0);
        for(int i=0;i<STATES.length;i++){
            int index=i;
            TextView tab=a.text("",compact()?12:14,a.INK,true);
            tab.setGravity(Gravity.CENTER);tab.setSingleLine();
            tab.setAutoSizeTextTypeUniformWithConfiguration(10,Math.max(12,(int)(14*a.fontScale)),1,android.util.TypedValue.COMPLEX_UNIT_SP);
            tab.setOnClickListener(v->{if(status!=index){status=index;filter(true);}});
            tab.setFocusable(true);a.interactive(tab,8);
            tabs.addView(tab,new LinearLayout.LayoutParams(0,dp(48),1));
        }
        root.addView(tabs,F,W);
        dropArea=new HorizontalScrollView(a);
        dropArea.setHorizontalScrollBarEnabled(false);targets=a.box(false);
        targets.setPadding(dp(16),0,dp(16),0);
        dropArea.addView(targets,W,F);dropArea.setVisibility(GONE);
        root.addView(dropArea,F,dp(52));

        content=new FrameLayout(a);
        list=new GridView(a);list.setPadding(dp(16),dp(10),dp(16),dp(16));
        list.setVerticalScrollBarEnabled(true);list.setHorizontalSpacing(dp(12));
        list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);list.setScrollBarSize(dp(3));
        list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setAdapter(adapter);content.addView(list,F,F);
        list.addOnLayoutChangeListener((v,x,y,r,b,ox,oy,or,ob)->{
            if(r-x!=or-ox)list.post(()->columns(list.getWidth()));
        });
        layout(gallery);
        emptySearch=a.box(true);emptySearch.setGravity(Gravity.CENTER);
        emptySearch.setPadding(dp(24),0,dp(24),0);
        emptyMessage=a.text("",15,a.SUB,false);emptyMessage.setGravity(Gravity.CENTER);
        emptySearch.addView(emptyMessage,F,W);
        emptySearch.addView(a.button("Show all decks",v->{folder=null;status=0;search.setText("");filter(true);}),margin(W,W,0,12));
        content.addView(emptySearch,F,F);
        root.addView(content,new LinearLayout.LayoutParams(F,0,1));
        undo=a.button("Undo deletion",v->{if(a.ready&&canUndo)a.send("undoDelete","",0);});
        undo.setCompoundDrawablesRelative(a.inlineIcon("undo",a.MINT),null,null,null);
        undo.setCompoundDrawablePadding(dp(8));undo.setVisibility(GONE);
        LinearLayout.LayoutParams undoBox=margin(F,W,16,4);
        undoBox.rightMargin=dp(16);undoBox.bottomMargin=dp(8);root.addView(undo,undoBox);
        content.setVisibility(GONE);filters.setVisibility(GONE);tabs.setVisibility(GONE);
        create.setVisibility(GONE);heading.setEnabled(false);
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable text){
                clear.setVisibility(text.length()>0?VISIBLE:GONE);filter(true);
            }
        });
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){}
            public void onViewDetachedFromWindow(View v){if(openPopup!=null)openPopup.dismiss();}
        });
    }

    View view(){return root;}
    int dp(int i){return a.dp(i);}
    private boolean compact(){return a.getResources().getDisplayMetrics().widthPixels<dp(352)||a.fontScale>1.2f;}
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
            JSONArray names=data.optJSONArray("folders"),items=data.optJSONArray("rows");
            for(int i=0;names!=null&&i<names.length();i++)folders.put(names.optString(i),0);
            for(int i=0;items!=null&&i<items.length();i++){
                JSONObject row=items.optJSONObject(i);
                String f=value(row,"folder");
                folders.put(f,folders.getOrDefault(f,0)+1);
                rows.add(row);
                queries.add((row.optString("name")+" "+f+" "+row.optString("cards")+" "+
                    row.optString("notes")+" "+join(row.optJSONArray("tags")," ")).toLowerCase(Locale.ROOT));
            }
            if(folder!=null&&!folders.containsKey(folder))folder=null;
            canUndo=data.optBoolean("undo");
            if(!moving)undo.setVisibility(canUndo?VISIBLE:GONE);
            boolean first=rows.isEmpty();
            create.setVisibility(first?GONE:VISIBLE);
            heading.setEnabled(!first);
            heading.setCompoundDrawablesRelative(null,null,first?null:a.inlineIcon("chevd",a.SUB),null);
            filters.setVisibility(first?GONE:VISIBLE);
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
        });
    }

    private void columns(int width){
        int minimum=width>=dp(840)?(gallery?284:320):460;
        int count=Math.max(1,(width-dp(20))/dp(minimum+12));
        // A column change resets GridView's attached rows. Request the new layout
        // outside the current layout pass, including on the first tablet frame.
        if(count!=list.getNumColumns())list.setNumColumns(count);
    }
    private void layout(boolean value){
        boolean changed=gallery!=value;
        gallery=value;
        if(changed)a.getPreferences(0).edit().putBoolean("libraryGallery",value).apply();
        for(TextView b:new TextView[]{gridButton,listButton}){
            boolean active=(b==gridButton)==gallery;
            b.setSelected(active);b.setBackground(active?a.pill(a.BLUE,9):null);
        }
        columns(list.getWidth()>0?list.getWidth():a.getResources().getDisplayMetrics().widthPixels);
        list.setVerticalSpacing(dp(gallery?12:9));adapter.notifyDataSetChanged();
        if(changed)a.arrive(list,gallery?-8:8);
    }
    private void filter(boolean top){
        String query=search.getText().toString().trim().toLowerCase(Locale.ROOT);
        int[] counts=new int[4];
        boolean conflicts=false;
        displayed.clear();
        for(int i=0;i<rows.size();i++){
            JSONObject item=rows.get(i);
            boolean conflict=item.optBoolean("conflict");
            conflicts|=conflict;
            if(!query.isEmpty()&&!queries.get(i).contains(query))continue;
            if(folder!=null&&!folder.equals(value(item,"folder")))continue;
            int mode=!conflict&&item.optBoolean("legal")?1:2;
            counts[0]++;counts[mode]++;if(conflict)counts[3]++;
            if(status==0||status==mode||status==3&&conflict)displayed.add(item);
        }
        if(status==3&&!conflicts){status=0;filter(top);return;}
        heading.setText(folder==null?"My decks":(folder.isEmpty()?"No folder":folder)+" · "+folders.getOrDefault(folder,0));
        heading.setContentDescription(heading.isEnabled()?heading.getText()+", choose folder":null);
        tabs.setVisibility(rows.isEmpty()||folder!=null||dropArea.getVisibility()==VISIBLE?GONE:VISIBLE);
        for(int i=0;i<tabs.getChildCount();i++){
            TextView tab=(TextView)tabs.getChildAt(i);
            tab.setVisibility(i==3&&!conflicts?GONE:VISIBLE);
            tab.setText(STATES[i]+"  "+counts[i]);tab.setSelected(i==status);
            tab.setTextColor(i==status?a.MINT:a.SUB);
            GradientDrawable underline=a.pill(i==status?a.MINT:(a.SUB&0xffffff)|0x33000000,1);
            LayerDrawable bg=new LayerDrawable(new Drawable[]{underline});
            bg.setLayerGravity(0,Gravity.BOTTOM|Gravity.FILL_HORIZONTAL);
            bg.setLayerHeight(0,i==status?dp(2):1);
            tab.setBackground(bg);
        }
        switch(order){
            case 1:displayed.sort(Comparator.comparing(r->value(r,"name"),String.CASE_INSENSITIVE_ORDER));break;
            case 2:displayed.sort((x,y)->Double.compare(winRate(y),winRate(x)));break;
            case 3:displayed.sort((x,y)->Integer.compare(y.optInt("main"),x.optInt("main")));break;
            case 4:displayed.sort(Comparator.comparing(r->value(r,"folder"),String.CASE_INSENSITIVE_ORDER));break;
            case 5:displayed.sort((x,y)->Integer.compare(y.optInt("games"),x.optInt("games")));break;
            default:displayed.sort((x,y)->Long.compare(y.optLong("updated"),x.optLong("updated")));
        }
        adapter.notifyDataSetChanged();
        if(top){list.setSelection(0);if(!search.hasFocus())a.arrive(list,8);}
        list.setVisibility(displayed.isEmpty()?GONE:VISIBLE);
        emptySearch.setVisibility(displayed.isEmpty()&&!rows.isEmpty()?VISIBLE:GONE);
        emptyMessage.setText(!query.isEmpty()?"No matching decks. Try a deck name, card name or number.":
            folder!=null?"This folder is empty. Create a deck here or move one from another folder.":
            status==1?"No legal decks yet. Open a draft to see what it needs.":"All your decks are legal.");
    }
    private static double winRate(JSONObject row){
        int games=row.optInt("games");return games==0?-1:row.optInt("wins")/(double)games;
    }
    // All menu entries share the palette, 48 dp touch rows and the active-choice mark.
    private static final class Choice {
        final String label, icon;
        final Runnable run;
        Choice(String label,String icon,Runnable run){this.label=label;this.icon=icon;this.run=run;}
    }
    private void show(View anchor,List<Choice> choices){
        hideKeyboard();
        if(openPopup!=null)openPopup.dismiss();
        ListPopupWindow popup=new ListPopupWindow(a);
        popup.setAnchorView(anchor);popup.setModal(true);
        popup.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NOT_NEEDED);
        popup.setWidth(Math.min(dp(270),root.getWidth()-dp(32)));
        popup.setVerticalOffset(dp(4));
        popup.setDropDownGravity(anchor.getX()>root.getWidth()/2f?Gravity.END:Gravity.START);
        GradientDrawable bg=a.pill(a.PANEL,14);bg.setStroke(1,(a.SUB&0xffffff)|0x44000000);
        popup.setBackgroundDrawable(bg);
        popup.setAdapter(new BaseAdapter(){
            public int getCount(){return choices.size();}
            public Object getItem(int i){return choices.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){
                Choice c=choices.get(i);
                int color=c.icon.equals("trash")?a.DANGER:c.icon.equals("check")?a.MINT:a.INK;
                TextView row=old instanceof TextView?(TextView)old:a.text("",15,color,false);
                row.setText(c.label);row.setTextColor(color);row.setMinHeight(dp(48));
                row.setMaxLines(2);row.setEllipsize(TextUtils.TruncateAt.END);
                row.setPadding(dp(14),dp(8),dp(14),dp(8));
                row.setCompoundDrawablePadding(dp(12));
                row.setCompoundDrawablesRelative(c.icon.isEmpty()?null:a.inlineIcon(c.icon,color),null,null,null);
                return row;
            }
        });
        popup.setOnDismissListener(()->{if(openPopup==popup)openPopup=null;});
        popup.setOnItemClickListener((p,v,i,id)->{popup.dismiss();if(a.ready)choices.get(i).run.run();});
        openPopup=popup;popup.show();
        popup.getListView().setDivider(null);popup.getListView().setPadding(dp(4),dp(4),dp(4),dp(4));
    }
    private void sortMenu(){
        List<Choice> choices=new ArrayList<>();
        for(int i=0;i<SORTS.length;i++){
            int selected=i;
            choices.add(new Choice(SORTS[i],order==i?"check":"",()->{
                order=selected;sort.setContentDescription("Sort by "+SORTS[order]);filter(true);
            }));
        }
        show(sort,choices);
    }
    private void select(String f){folder=f;status=0;filter(true);}
    private void folderMenu(){
        List<Choice> choices=new ArrayList<>();
        choices.add(new Choice("All decks · "+rows.size(),folder==null?"check":"decks",()->select(null)));
        for(String f:folders.keySet()){
            String label=f.isEmpty()?"No folder":f;
            choices.add(new Choice(label+" · "+folders.get(f),f.equals(folder)?"check":"folder",()->select(f)));
        }
        choices.add(new Choice("New folder","folderplus",()->prompt(a,"New folder","Folder name","",name->
            a.apply("folder",obj("name",name).toString(),0,()->{folder=name;status=0;refresh();}))));
        if(folder!=null&&!folder.isEmpty()){
            String current=folder;
            choices.add(new Choice("Rename folder","edit",()->prompt(a,"Rename folder","Folder name",current,name->
                a.apply("folder",obj("old",current,"name",name).toString(),0,()->{folder=name;refresh();}))));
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
        });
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
        if(id.equals(a.openDecks.key)){action.run();return;}
        for(JSONObject row:rows){
            if(!id.equals(row.optString("id")))continue;
            a.apply("switch","",row.optInt("index"),()->{
                if(id.equals(a.openDecks.key))action.run();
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
        else a.send("switch","",item.optInt("index"));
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
                Runnable remove=()->withDeck(item,()->{finishMove();a.send("deleteDeck","",0);});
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
                undo.setText("Undo move");
                undo.setVisibility(VISIBLE);
                undo.setOnClickListener(v->{
                    if(!a.ready)return;
                    finishMove();
                    withDeck(item,()->{
                        if(dest.equals(value(a.snapshot,"folder")))saveDetails(value(a.snapshot,"name"),previous,null);
                        else a.notice("This deck has moved again.");
                    });
                });
                undo.removeCallbacks(endMove);undo.postDelayed(endMove,5500);
                moving=true;
                a.notice(dest.isEmpty()?"Removed from folder":"Moved to "+dest);
            });
        });
    }
    private boolean moving;
    private final Runnable endMove=this::finishMove;
    private void finishMove(){
        moving=false;undo.removeCallbacks(endMove);
        undo.setText("Undo deletion");
        undo.setVisibility(canUndo?VISIBLE:GONE);
        undo.setOnClickListener(v->{if(a.ready&&canUndo)a.send("undoDelete","",0);});
    }

    private void addTarget(JSONObject item,String dest){
        TextView chip=a.button(dest==null?"New folder":dest.isEmpty()?"No folder":dest,null);
        chip.setBackground(a.pill(a.PANEL,10));chip.setPadding(dp(12),0,dp(12),0);
        chip.setSingleLine();chip.setMaxWidth(dp(180));chip.setEllipsize(TextUtils.TruncateAt.END);
        chip.setOnDragListener((v,event)->{
            if(event.getLocalState()!=item)return false;
            switch(event.getAction()){
                case DragEvent.ACTION_DRAG_ENTERED:
                    v.setBackground(a.pill(a.MINT,10));chip.setTextColor(a.BG);break;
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
        tabs.setVisibility(folder==null&&!rows.isEmpty()?VISIBLE:GONE);
        dropArea.setVisibility(GONE);dropArea.setOnDragListener(null);targets.removeAllViews();
    }

    private View firstDeck(JSONArray picks){
        ScrollView scroll=new ScrollView(a);scroll.setFillViewport(true);
        LinearLayout body=a.box(true);body.setGravity(Gravity.CENTER);
        body.setPadding(dp(16),dp(8),dp(16),dp(16));scroll.addView(body,F,W);
        int width=a.getResources().getConfiguration().screenWidthDp>560?dp(512):F;
        LinearLayout browse=a.box(true);
        browse.setBackground(a.pill(a.PANEL,18));browse.setPadding(dp(16),dp(16),dp(16),dp(16));
        browse.setOnClickListener(v->a.showPage("CARDS"));a.interactive(browse,18);
        body.addView(browse,width,W);
        if(picks!=null&&picks.length()>0&&a.enabled("showArtwork",true)){
            int w=dp(compact()||a.getResources().getConfiguration().screenHeightDp<640?70:92);
            int h=w*88/63;
            FrameLayout fan=new FrameLayout(a);browse.addView(fan,F,h+dp(32));
            for(int i:new int[]{1,2,0}){
                if(i>=picks.length())continue;
                int side=i==1?-1:i==2?1:0;
                ImageView image=new ImageView(a);
                image.setRotation(side*12);image.setTranslationY(side==0?-dp(6):dp(4));
                image.setTranslationX(side*w*.72f);
                image.setBackground(a.pill(a.BLUE,6));image.setClipToOutline(true);
                image.setElevation(dp(i==0?5:2));
                fan.addView(image,new FrameLayout.LayoutParams(w,h,Gravity.CENTER));
                a.load(image,picks.optString(i),false);
            }
        }
        JSONArray cards=a.syncCatalog().optJSONArray("cards");
        String label=cards==null?"Browse cards":String.format(Locale.getDefault(),"Browse %,d cards",cards.length());
        TextView cta=a.text(label,15,a.MINT,true);cta.setGravity(Gravity.CENTER);
        cta.setCompoundDrawablesRelative(null,null,a.inlineIcon("chev",a.MINT),null);
        browse.addView(cta,F,dp(40));

        LinearLayout start=a.box(true);
        start.setBackground(a.pill(a.PANEL,18));start.setPadding(dp(18),dp(18),dp(18),dp(18));
        body.addView(start,margin(width,W,0,16));
        start.addView(a.heading("Your first deck",20),F,W);
        start.addView(a.text("Start from scratch or bring in an existing deck.",15,a.SUB,false),margin(F,W,0,6));
        TextView[] buttons={a.primary("New deck",v->newDeck()),
            a.button("Import deck",v->ExchangeTools.importDeck(a)),
            a.button("Get decks from a device",v->a.showPage("SYNC"))};
        String[] icons={"plus","paste","sync"};
        for(int i=0;i<buttons.length;i++){
            TextView b=buttons[i];if(i>0)b.setBackground(a.pill(a.BLUE,14));
            b.setCompoundDrawablesRelative(a.inlineIcon(icons[i],b.getCurrentTextColor()),null,null,null);
            b.setCompoundDrawablePadding(dp(8));start.addView(b,margin(F,W,0,i==0?18:8));
        }
        return scroll;
    }

    private final class Adapter extends BaseAdapter {
        public int getCount(){return displayed.size();}
        public JSONObject getItem(int i){return displayed.get(i);}
        public long getItemId(int i){return i;}
        public int getViewTypeCount(){return 2;}
        public int getItemViewType(int i){return gallery?1:0;}
        public View getView(int i,View old,ViewGroup parent){
            DeckRow row=old instanceof DeckRow&&((DeckRow)old).big==gallery?(DeckRow)old:new DeckRow(gallery);
            row.bind(getItem(i));return row;
        }
    }
    private static String age(long updated){
        if(updated<=0)return "";
        long mins=Math.max(0,System.currentTimeMillis()-updated)/60000;
        return mins==0?"Now":mins<60?mins+"m":mins<1440?(mins/60)+"h":(mins/1440)+"d";
    }
    private static int tint(String name){
        switch(name){
            case "BLUE":return 0xff619af7;
            case "GREEN":return 0xff57c492;
            case "RED":return 0xfff16b64;
            case "WHITE":return 0xffe2e7ee;
            case "PURPLE":return 0xffbb93e5;
            default:return 0xffb5c2d2;
        }
    }

    /** Keep the upper illustration in frame for both portrait and wide covers. */
    private final class Cover extends ImageView {
        private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF dest=new RectF();
        Cover(){super(a);}
        @Override protected void onMeasure(int width,int height){
            // The row metadata sets list height. A decoded bitmap must not stretch it.
            setMeasuredDimension(resolveSize(0,width),resolveSize(0,height));
        }
        @Override protected void onDraw(Canvas canvas){
            Drawable drawable=getDrawable();
            if(!(drawable instanceof BitmapDrawable))return;
            Bitmap b=((BitmapDrawable)drawable).getBitmap();
            if(b==null)return;
            float scale=Math.max(getWidth()/(float)b.getWidth(),getHeight()/(float)b.getHeight())*1.18f;
            float w=scale*b.getWidth(),h=scale*b.getHeight();
            float x=(getWidth()-w)*.5f,y=(getHeight()-h)*.29f;
            dest.set(x,y,x+w,y+h);
            canvas.drawBitmap(b,null,dest,paint);
        }
    }
    private final class DeckRow extends FrameLayout {
        final boolean big;
        final TextView title,summary,time,score,more,initial;
        final Cover art;
        final LinearLayout colors;
        JSONObject item;
        DeckRow(boolean expanded){
            super(a);
            big=expanded;
            setBackground(a.pill(a.PANEL,14));setClipToOutline(true);
            setOnClickListener(v->open(item));
            setOnLongClickListener(v->drag(this));a.interactive(this,14);
            int coverWidth=big?F:dp(compact()?76:94),coverHeight=big?dp(128):F;
            initial=a.heading("",28);initial.setGravity(Gravity.CENTER);
            initial.setBackgroundColor(a.BLUE);addView(initial,coverWidth,coverHeight);
            art=new Cover();addView(art,coverWidth,coverHeight);
            LinearLayout info=a.box(true);info.setPadding(dp(12),dp(2),dp(4),dp(12));
            FrameLayout.LayoutParams offset=new FrameLayout.LayoutParams(F,W);
            if(big)offset.topMargin=coverHeight;else offset.leftMargin=coverWidth;
            addView(info,offset);
            LinearLayout line=a.box(false);
            title=a.heading("",16);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
            line.addView(title,a.flex());
            more=a.iconButton("more","Deck actions",v->actions(item,v));more.setBackground(null);
            line.addView(more,dp(44),dp(44));info.addView(line,F,W);

            LinearLayout marks=a.box(false);marks.setPadding(0,0,dp(8),0);
            colors=a.box(false);marks.addView(colors,W,W);
            score=a.text("",12,a.SUB,false);score.setSingleLine();score.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            score.setEllipsize(TextUtils.TruncateAt.END);marks.addView(score,a.flex());info.addView(marks,F,W);

            LinearLayout meta=a.box(false);meta.setPadding(0,0,dp(8),0);
            summary=a.text("",13,a.SUB,false);summary.setSingleLine();summary.setEllipsize(TextUtils.TruncateAt.END);
            time=a.text("",12,a.SUB,false);
            meta.addView(summary,a.flex());meta.addView(time,margin(W,W,4,0));
            info.addView(meta,margin(F,W,0,8));
            info.setMinimumHeight(dp(96));
        }
        void bind(JSONObject data){
            item=data;
            String name=item.optString("name");
            title.setText(name);more.setContentDescription("Actions for "+name);
            initial.setText(name.isEmpty()?"":name.substring(0,name.offsetByCodePoints(0,1)).toUpperCase(Locale.ROOT));
            a.load(art,value(item,"art"),big);
            boolean conflict=item.optBoolean("conflict"),legal=item.optBoolean("legal");
            String state=conflict?"Review":legal?"Legal":"Draft";
            summary.setText(state+"  ·  "+item.optInt("main")+"/"+item.optInt("limit",50));
            summary.setTextColor(conflict?a.GOLD:legal?a.MINT:a.SUB);
            time.setText(age(item.optLong("updated")));
            JSONArray pips=item.optJSONArray("colors");
            int count=pips==null?0:pips.length();
            while(colors.getChildCount()<count){
                TextView pip=a.text("",11,0xff0b1222,true);pip.setGravity(Gravity.CENTER);
                colors.addView(pip,margin(dp(19),dp(19),colors.getChildCount()==0?0:4,0));
            }
            for(int i=0;i<colors.getChildCount();i++){
                TextView pip=(TextView)colors.getChildAt(i);pip.setVisibility(i<count?VISIBLE:GONE);
                if(i>=count)continue;
                String color=pips.optString(i).toUpperCase(Locale.ROOT);
                pip.setText(color.isEmpty()?"":color.substring(0,1));
                pip.setContentDescription(color);pip.setBackground(a.pill(tint(color),10));
            }
            score.setText(item.optInt("games")>0?item.optString("score"):"");
        }
    }
}
