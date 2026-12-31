package app.lockon.rustlab;

import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.util.*;

/** The library and catalog are destinations. A deck has its own navigation and back stack. */
final class PhoneShell {
    private static final String[] HOME={"DECKS","CARDS","SYNC","SETTINGS"};
    static final String[] PAGES={"DECK","ADD","ANALYSIS","TEST","MATCHES","VERSIONS","EXPORT","TEXT"};
    static final String[] NAMES={"Deck","Add cards","Analysis","Test","Matches","Versions","Export","Edit as text"};
    private static final String[] ICONS={"decks","plus","chart","play","trophy","versions","export","text"};
    static final String[] ORDERS={"DECK_ADD_MORE","DECK_MORE_ADD","ADD_DECK_MORE","ADD_MORE_DECK","MORE_DECK_ADD","MORE_ADD_DECK"};
    private final ArrayList<String> slots=new ArrayList<>(), overflow=new ArrayList<>(), pages=new ArrayList<>();
    private FrameLayout menu;
    private View menuSurface;
    private View outgoing;
    private boolean keyboard;
    private final ColorDrawable decorBar;
    private final boolean rail,split;
    // Declare the size boundaries as resources. This lets Android rebuild the
    // whole layout when a freeform window crosses one without rotating.
    private boolean layoutFlag(String name){
        android.content.res.Resources res=a.getResources();
        return res.getBoolean(res.getIdentifier(name,"bool",a.getPackageName()));
    }
    private final MainActivity a;
    private final FrameLayout host;
    final LinearLayout root;
    final BrowserPage browser;
    final Dock dock;
    final NoticeBar notices;
    private DeckLibrary library;
    private String page="", section="DECK", previous="DECKS";
    private String savedPage, savedSection;
    private static final int RAIL_WIDTH=76;
    int pageWidth(){
        return a.getResources().getDisplayMetrics().widthPixels-(rail?a.dp(RAIL_WIDTH):0);
    }
    boolean wide(){return split;}
    String testDestination(){
        if(wide()||slots.contains("TEST"))return "Test";
        return overflow.contains("TEST")?"More → Test":"";
    }
    boolean editor(){return page.equals("EDITOR");}
    boolean catalog(){return page.equals("CARDS");}
    String page(){return page;}
    String section(){return section;}
    PhoneShell(MainActivity owner,Bundle state){
        a=owner;
        if(state!=null){
            savedPage=state.getString("page");
            savedSection=state.getString("editorSection","DECK");
            previous=state.getString("returnPage","DECKS");
        }
        rail=layoutFlag("side_navigation");
        split=layoutFlag("wide_editor")&&a.getResources().getConfiguration().screenHeightDp>=480;
        dock=new Dock();
        decorBar=new ColorDrawable(a.PANEL);
        root=a.box(!rail);
        root.setGravity(Gravity.TOP);
        // The bottom dock takes the system inset so its color continues below the buttons.
        root.setOnApplyWindowInsetsListener((v,w)->{
            // The decor may already have consumed bars. Use root insets for IME visibility
            // and only the remaining insets for content padding, so nothing is counted twice.
            WindowInsets all=v.getRootWindowInsets();
            if(all==null)all=w;
            int bottom=w.getSystemWindowInsetBottom();
            if(android.os.Build.VERSION.SDK_INT>=30){
                bottom=Math.max(bottom,w.getInsets(WindowInsets.Type.ime()).bottom);
                keyboard=w.isVisible(WindowInsets.Type.ime())||all.isVisible(WindowInsets.Type.ime())
                    ||bottom>w.getStableInsetBottom()+a.dp(80);
            }else keyboard=all.getSystemWindowInsetBottom()>all.getStableInsetBottom()+a.dp(72);
            updateDock();
            boolean showDock=!rail&&!keyboard&&dock.getVisibility()==View.VISIBLE;
            int dockInset=showDock?bottom:0;
            if(!rail)dock.setPadding(a.dp(4),a.dp(8),a.dp(4),a.dp(4)+dockInset);
            v.setPadding(w.getSystemWindowInsetLeft(),w.getSystemWindowInsetTop(),
                w.getSystemWindowInsetRight(),bottom-dockInset);
            return w.consumeSystemWindowInsets();
        });
        host=new FrameLayout(a);
        notices=new NoticeBar(a,host);
        root.addView(host,rail?new LinearLayout.LayoutParams(0,a.F,1):new LinearLayout.LayoutParams(a.F,0,1));
        browser=new BrowserPage(a,rail&&!split,split);
        editorLayout();
        if(rail)root.addView(dock,0,new LinearLayout.LayoutParams(a.dp(RAIL_WIDTH),a.F));
        else root.addView(dock,a.F,a.W);
        // Some adjustResize windows consume the IME insets at the decor.
        // Also observe the actual visible frame, including legacy Android 8–10.
        Rect viewport=new Rect();
        int[] position=new int[2];
        root.getViewTreeObserver().addOnGlobalLayoutListener(()->{
            root.getWindowVisibleDisplayFrame(viewport);
            boolean typing=root.getRootView().getHeight()-viewport.bottom>a.dp(112)
                ||root.getPaddingBottom()>a.dp(112);
            if(typing!=keyboard){keyboard=typing;updateDock();}
            browser.keyboard(typing);
            // Android 15 can move the content inside the system bars after a
            // theme change. The inset passed to the content is then zero. Fill
            // only the gap between the measured dock and the window edge.
            if(!rail&&android.os.Build.VERSION.SDK_INT>=35&&root.isAttachedToWindow()){
                View window=root.getRootView();
                dock.getLocationInWindow(position);
                int bottom=position[1]+dock.getHeight();
                int gap=window.getHeight()-bottom;
                if(!typing&&dock.isShown()&&gap>0&&gap<=a.dp(112)){
                    decorBar.setBounds(0,bottom,window.getWidth(),window.getHeight());
                    if(decorBar.getCallback()==null)window.getOverlay().add(decorBar);
                }else if(decorBar.getCallback()!=null)window.getOverlay().remove(decorBar);
            }
        });
        ProgressBar progress=new ProgressBar(a);
        host.addView(progress,new FrameLayout.LayoutParams(a.dp(32),a.dp(32),Gravity.CENTER));
    }
    void detach(){
        notices.clear();
        if(decorBar.getCallback()!=null)a.getWindow().getDecorView().getOverlay().remove(decorBar);
    }
    void save(Bundle state){
        String current=page.isEmpty()?savedPage:page;
        if(current!=null)state.putString("page",current);
        state.putString("editorSection",page.isEmpty()&&savedSection!=null?savedSection:section);
        state.putString("returnPage",previous);
    }
    String launchPage(){
        String choice=savedPage!=null?savedPage:a.pref("settings.start","DECKS");
        if(choice.equals("LAST"))choice=a.getPreferences(0).getString("lastPage","DECKS");
        return choice.equals("SYNC")&&!syncShown()?"DECKS":choice;
    }
    boolean startsInAdd(){return "ADD".equals(savedSection);}
    void focusSearch(){
        if(page.equals("DECKS")&&library!=null)library.focusSearch();
        else {
            if(editor())showEditor("ADD",true);
            else if(!catalog())show("CARDS",true);
            a.search.requestFocus();a.search.selectAll();
        }
    }
    void start(){
        String initial=launchPage();
        if(initial.equals("EDITOR"))showEditor(savedSection==null?"DECK":savedSection,false);
        else show(initial,false);
    }
    boolean syncShown(){return a.getPreferences(0).getBoolean("syncShown",true);}
    private void closeInput(){
        a.search.removeCallbacks(a.filter);
        View focused=a.getCurrentFocus();
        if(focused!=null){
            ((InputMethodManager)a.getSystemService(a.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focused.getWindowToken(),0);
            focused.clearFocus();
        }
    }
    // Let Android finish drawing the previous page while the destination is
    // already interactive. Finish the old transition before reusing a page.
    private void finishExit(){
        if(outgoing==null)return;
        View old=outgoing;outgoing=null;
        old.animate().cancel();
        host.endViewTransition(old);
        old.setAlpha(1);old.setScaleX(1);old.setScaleY(1);
    }
    private void mount(View content,boolean transition){
        notices.clear();
        finishExit();
        if(content.getParent()!=host){
            View before=host.getChildAt(0);
            boolean fade=transition&&a.motion()&&before!=null&&before.isLaidOut();
            if(fade){
                before.animate().cancel();
                outgoing=before;
                host.startViewTransition(before);
            }
            if(before!=null)host.removeView(before);
            host.addView(content,0,new FrameLayout.LayoutParams(a.F,a.F));
            // A rapid return can reattach a page halfway through its arrival.
            content.animate().cancel();
            content.setScaleX(1);content.setScaleY(1);content.setAlpha(1);
            if(fade){
                // The old surface is drawn on top. No snapshot or off-screen bitmap.
                before.animate().setStartDelay(0).alpha(0).setDuration(95).setInterpolator(a.ease)
                    .withEndAction(()->{if(outgoing==before)finishExit();});
                // Phase the two title layers. The outgoing text has mostly
                // disappeared before the new heading becomes legible.
                content.setAlpha(0);content.setScaleX(.975f);content.setScaleY(.975f);
                content.animate().alpha(1).scaleX(1).scaleY(1).setStartDelay(30)
                    .setDuration(165).setInterpolator(a.ease);
            }
        }else if(transition)a.arrive(content);
        a.getPreferences(0).edit().putString("lastPage",page).apply();
        navigationChanged();
    }
    void show(String target,boolean restore){
        if(!a.ready)return;
        if("EDITOR".equals(target)){showEditor("DECK",restore);return;}
        hideMenu(false);
        if(!Arrays.asList(HOME).contains(target))target="DECKS";
        if(page.equals(target)){
            if(catalog())MobileScroll.toTop(a,a.list);
            if(library!=null&&page.equals("DECKS"))library.toTop();
            return;
        }
        boolean transition=!page.isEmpty();
        a.editorState.remember();
        closeInput();
        page=target;
        switch(target){
            case "CARDS":
                browser.page(false,"CARDS",restore);
                if(restore)a.editorState.restore(false);
                mount(browser.root,transition);break;
            case "SYNC":
                mount(SyncTools.page(a),transition);break;
            case "SETTINGS":
                mount(a.tools.settingsView(),transition);a.tools.refreshPanel();break;
            default:
                if(library==null)library=new DeckLibrary(a,rail);
                mount(library.view(),transition);library.refresh();break;
        }
    }
    void showEditor(String target,boolean restore){
        if(!a.ready)return;
        if("MORE".equals(target)){more();return;}
        hideMenu(section.equals(target));
        if(!Arrays.asList(PAGES).contains(target))target="DECK";
        boolean entering=!editor(),transition=entering&&!page.isEmpty();
        String before=section;
        if(!entering&&before.equals(target)&&restore){
            if(!wide()&&(target.equals("DECK")||target.equals("ADD")))MobileScroll.toTop(a,a.list);
            return;
        }
        if(restore)a.editorState.remember();
        closeInput();
        if(entering&&!page.isEmpty())previous=page;
        page="EDITOR";section=target;
        browser.page(true,target,restore);
        boolean isGrid=target.equals("DECK")||target.equals("ADD");
        if(!wide()&&isGrid&&restore)a.editorState.restore(target.equals("DECK"));
        mount(browser.root,transition);
        if(!wide()&&!entering&&!before.equals(target))
            a.enterSection(browser.content,pages.indexOf(target)-pages.indexOf(before));
    }
    void changed(String op){
        if(page.equals("DECKS")&&library!=null)library.refresh();
        else if(op.equals("deleteDeck")){show("DECKS",true);return;}
        if(editor()&&!op.equals("switch"))browser.refreshSection();
        if(page.equals("SETTINGS"))a.tools.refreshPanel();
    }
    boolean noticeAtTop(){
        if(page.equals("DECKS"))return library.empty();
        // Leave pinned search fields, forms and action rows usable.
        return catalog()||editor()&&(section.equals("MATCHES")||section.equals("ADD")
            ||section.equals("VERSIONS")||section.equals("TEST"));
    }
    private void updateDock(){
        int next=keyboard||editor()&&wide()?View.GONE:View.VISIBLE;
        if(dock.getVisibility()==next)return;
        dock.setVisibility(next);
        // The dock normally absorbs bottom system bars. Reassign that inset
        // to the host as soon as the split editor replaces it, and vice versa.
        root.requestApplyInsets();
    }
    // The same mapping drives the dock, overflow and horizontal swipes.
    private void editorLayout(){
        android.content.SharedPreferences prefs=a.getPreferences(0);
        String order=prefs.getString("editorBar",ORDERS[0]);
        if(!Arrays.asList(ORDERS).contains(order))order=ORDERS[0];
        Set<String> hidden=prefs.getStringSet("moreHidden",Collections.emptySet());
        boolean extras=prefs.getBoolean("barExtras",false);
        slots.clear();overflow.clear();pages.clear();
        for(String id:order.split("_")){
            if(!id.equals("MORE")){slots.add(id);pages.add(id);continue;}
            for(int i=2;i<PAGES.length;i++){
                String key=PAGES[i];
                if(hidden.contains(key))continue;
                if(extras&&i<4)slots.add(key);
                else overflow.add(key);
                pages.add(key);
            }
            slots.add("MORE");
        }
    }
    void navigationChanged(){
        updateDock();
        boolean labels=a.getPreferences(0).getBoolean("navLabels",true);
        if(page.equals("SETTINGS"))editorLayout();
        if(editor()){
            if(wide())return;
            String[] names=new String[slots.size()],icons=new String[slots.size()];
            for(int i=0;i<slots.size();i++){
                int index=Arrays.asList(PAGES).indexOf(slots.get(i));
                names[i]=index<0?"More":NAMES[index];
                icons[i]=index<0?"tools":ICONS[index];
            }
            dock.update(slots.toArray(new String[0]),names,icons,menu!=null||!slots.contains(section)?"MORE":section,labels);
        }else if(syncShown()){
            dock.update(HOME,new String[]{"Decks","Cards","Sync","Settings"},
                new String[]{"decks","cards","sync","settings"},page,labels);
        }else{
            dock.update(new String[]{"DECKS","CARDS","SETTINGS"},new String[]{"Decks","Cards","Settings"},
                new String[]{"decks","cards","settings"},page,labels);
        }
    }
    private void hideMenu(){hideMenu(true);}
    private void hideMenu(boolean update){
        if(menu==null)return;
        FrameLayout old=menu;menu=null;
        View surface=menuSurface;menuSurface=null;
        surface.animate().cancel();old.animate().cancel();
        if(a.motion()&&old.isLaidOut()){
            host.startViewTransition(old);
            surface.animate().translationY(a.dp(14)).setDuration(120)
                .setInterpolator(new android.view.animation.AccelerateInterpolator());
            old.animate().alpha(0).setDuration(120).setInterpolator(a.ease)
                .withEndAction(()->host.endViewTransition(old));
        }
        // Removed immediately from focus, hit testing and accessibility.
        host.removeView(old);
        browser.root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        if(update)navigationChanged();
    }
    void more(){
        if(menu!=null){hideMenu();return;}
        notices.clear();
        finishExit();
        closeInput();
        if(overflow.isEmpty()){DeckTools.menu(a);return;}
        menu=new FrameLayout(a);
        menu.setBackgroundColor(0x94000000);
        menu.setOnClickListener(v->hideMenu());
        // Keep the header and rounded sheet still when large text makes the
        // tools taller than the available window.
        LinearLayout wrapper=a.box(true);
        wrapper.setBackground(a.pill(a.PANEL,24));
        wrapper.setClickable(true);wrapper.setClipToOutline(true);
        wrapper.setPadding(0,a.dp(8),0,a.dp(12));
        LinearLayout header=a.box(false);header.setPadding(a.dp(16),0,a.dp(8),a.dp(4));
        TextView title=a.heading("Deck tools",20);
        if(android.os.Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);
        header.addView(title,a.flex());
        header.addView(a.iconButton("x","Close deck tools",v->hideMenu()));
        wrapper.addView(header,a.F,a.W);
        LinearLayout grid=a.box(true);
        grid.setPadding(a.dp(8),0,a.dp(8),0);
        boolean large=a.getResources().getConfiguration().fontScale*a.fontScale>1.18f;
        int columns=Math.min(overflow.size(),large||overflow.size()==4?2:3);
        for(int start=0;start<overflow.size();start+=columns){
            LinearLayout row=a.box(false);
            for(int k=start;k<Math.min(start+columns,overflow.size());k++){
                String key=overflow.get(k);
                int i=Arrays.asList(PAGES).indexOf(key);
                TextView tile=a.button(NAMES[i],v->showEditor(key,true));
                tile.setSelected(section.equals(key));
                int ink=tile.isSelected()?a.MINT:a.INK;
                tile.setTextSize(13*a.fontScale);tile.setTextColor(ink);
                tile.setBackground(a.pill(tile.isSelected()?a.SELECTED:a.BG,12));
                // Size the tile from its contents. Extra minimum height on a
                // TextView separates the top drawable from its centered label.
                tile.setMinHeight(a.dp(48));tile.setPadding(a.dp(4),a.dp(12),a.dp(4),a.dp(12));
                tile.setCompoundDrawablesWithIntrinsicBounds(null,a.icon(ICONS[i],tile.isSelected()?a.MINT:a.SUB),null,null);
                tile.setCompoundDrawablePadding(a.dp(4));
                LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,a.F,1);
                cell.setMargins(a.dp(4),a.dp(4),a.dp(4),a.dp(4));row.addView(tile,cell);
            }
            grid.addView(row,a.F,a.W);
        }
        TextView manage=a.button("Manage deck",v->{hideMenu();DeckTools.menu(a);});
        manage.setCompoundDrawablesRelative(a.inlineIcon("settings",a.SUB),null,a.inlineIcon("chev",a.SUB),null);
        manage.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        manage.setCompoundDrawablePadding(a.dp(10));manage.setPadding(a.dp(12),0,a.dp(12),0);
        manage.setTextColor(a.INK);
        LinearLayout.LayoutParams manageParams=new LinearLayout.LayoutParams(a.F,a.W);
        manageParams.setMargins(a.dp(4),a.dp(8),a.dp(4),0);
        grid.addView(manage,manageParams);
        ScrollView scroll=new MobileScroll.Panel(a);
        scroll.addView(grid,a.F,a.W);
        wrapper.addView(scroll,new LinearLayout.LayoutParams(a.F,a.W,1));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.min(a.dp(440),host.getWidth()-a.dp(24)),a.W,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin=a.dp(8);
        menuSurface=wrapper;menu.addView(wrapper,lp);
        browser.root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        host.addView(menu,a.F,a.F);
        navigationChanged();
        if(a.motion()){
            menu.setAlpha(0);menu.animate().alpha(1).setDuration(130);
            wrapper.setTranslationY(a.dp(12));
            wrapper.animate().translationY(0).setDuration(190).setInterpolator(a.ease);
        }
    }
    boolean back(){
        if(!a.ready)return true;
        if(menu!=null){hideMenu();return true;}
        if(editor()){
            if(!section.equals("DECK"))showEditor("DECK",true);
            else show(previous,true);
            return true;
        }
        if(page.equals("SYNC")&&!syncShown()){show("SETTINGS",true);return true;}
        if(!page.equals("DECKS")){show("DECKS",true);return true;}
        return false;
    }

    // Only commit mostly horizontal gestures originating outside interactive scrolling strips.
    private float downX,downY;
    private boolean eligible;
    boolean swipe(MotionEvent event){
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                downX=event.getRawX();downY=event.getRawY();
                eligible=editor()&&!wide()&&!keyboard&&menu==null&&browser.swipeArea(downY)
                    &&!notices.containsTouch(event)
                    &&downX>a.dp(22)&&downX<root.getWidth()-a.dp(22);
                break;
            case MotionEvent.ACTION_POINTER_DOWN: case MotionEvent.ACTION_CANCEL: eligible=false;break;
            case MotionEvent.ACTION_MOVE:
                if(Math.abs(event.getRawY()-downY)>a.dp(38))eligible=false;
                break;
            case MotionEvent.ACTION_UP:
                if(!eligible||!a.ready||a.dropZone.getVisibility()==View.VISIBLE)return false;
                float dx=event.getRawX()-downX;
                if(Math.abs(dx)<Math.max(root.getWidth()*.23f,a.dp(72))||event.getEventTime()-event.getDownTime()>600)return false;
                int current=pages.indexOf(section);
                int i=current<0?pages.indexOf("DECK"):current+(dx<0?1:-1);
                if(i>=0&&i<pages.size()){showEditor(pages.get(i),true);return true;}
                break;
        }
        return false;
    }
    /** A stationary, independently fading highlight for each destination. */
    final class Dock extends FrameLayout {
        private String[] ids={};
        private boolean labels;
        private final LinearLayout row;
        Dock(){
            super(a);
            setBackgroundColor(a.PANEL);
            int inset=a.dp(rail?6:4);
            setPadding(inset,inset,inset,inset);
            row=a.box(rail);addView(row,a.F,rail?a.F:a.W);
        }
        void update(String[] next,String[] names,String[] icons,String current,boolean showLabels){
            if(rail&&a.getResources().getConfiguration().screenHeightDp<next.length*54+100)showLabels=false;
            boolean rebuild=!Arrays.equals(ids,next)||labels!=showLabels;
            int selected=Arrays.asList(next).indexOf(current);
            if(rebuild){
                ids=next;labels=showLabels;
                row.removeAllViews();
                for(int i=0;i<ids.length;i++){
                    String id=ids[i];
                    boolean compact=rail||a.getResources().getConfiguration().screenWidthDp<380
                        ||a.getResources().getConfiguration().fontScale>1.1f;
                    String shortName=compact&&ids.length==5&&id.equals("ADD")?"Add":names[i];
                    TextView item=a.button(labels?shortName:"",v->{if(editor())showEditor(id,true);else show(id,true);});
                    item.setContentDescription(names[i]);
                    if(!labels)item.setTooltipText(names[i]);
                    item.setBackground(null);item.setMinWidth(0);
                    item.setTextSize(12);item.setMaxLines(1);
                    item.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
                    item.setPadding(0,labels?a.dp(6):0,0,labels?a.dp(4):0);item.setIncludeFontPadding(false);
                    if(rail&&labels)item.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                        int pad=Math.max(0,(b-t-a.dp(30)-item.getLineHeight())/2);
                        if(v.getPaddingTop()!=pad)v.setPadding(0,pad,0,pad);
                    });
                    item.setGravity(Gravity.CENTER);
                    if(labels){
                        Drawable glyph=a.icon(icons[i],a.SUB);
                        glyph.setBounds(0,0,a.dp(24),a.dp(24));
                        item.setCompoundDrawables(null,glyph,null,null);
                        item.setCompoundDrawablePadding(a.dp(6));
                        item.setAutoSizeTextTypeUniformWithConfiguration(10,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                    }else ((MainActivity.PressButton)item).symbol(a.icon(icons[i],a.SUB));
                    new SelectionMark(a,item,true,labels);
                    item.setTag(icons[i]);
                    LinearLayout.LayoutParams slot=rail?new LinearLayout.LayoutParams(a.F,0,1)
                        :new LinearLayout.LayoutParams(0,a.dp(labels?56:48),1);
                    if(i>0){
                        if(rail)slot.topMargin=a.dp(8);
                        else slot.setMarginStart(a.dp(8));
                    }
                    row.addView(item,slot);
                }
            }
            for(int i=0;i<ids.length;i++){
                MainActivity.PressButton item=(MainActivity.PressButton)row.getChildAt(i);
                item.setSelected(i==selected);
                int tint=selected==i?a.MINT:a.SUB;
                item.setTextColor(tint);
                if(labels)item.getCompoundDrawables()[1].setTint(tint);
                else item.symbol(a.icon((String)item.getTag(),tint));
                item.setOnLongClickListener(editor()&&ids[i].equals("DECK")?v->{hideMenu();if(!section.equals("DECK"))showEditor("DECK",true);browser.toggleGrid();return true;}:null);
            }
        }
    }
}
