package app.lockon.rustlab;

import android.graphics.*;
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
    private static final String[] ICONS={"list","plus","chart","play","trophy","versions","export","text"};
    static final String[] ORDERS={"DECK_ADD_MORE","DECK_MORE_ADD","ADD_DECK_MORE","ADD_MORE_DECK","MORE_DECK_ADD","MORE_ADD_DECK"};
    private final ArrayList<String> slots=new ArrayList<>(), overflow=new ArrayList<>(), pages=new ArrayList<>();
    private FrameLayout menu;
    private boolean keyboard;
    private final MainActivity a;
    private final FrameLayout host;
    final LinearLayout root;
    final BrowserPage browser;
    final Dock dock;
    private DeckLibrary library;
    private String page="", section="DECK", previous="DECKS";
    private String savedPage, savedSection;
    boolean wide(){return a.getResources().getConfiguration().screenWidthDp>=840;}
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
        root=a.box(true);
        root.setGravity(Gravity.TOP);
        // The window already paints the opaque theme background beneath the insets.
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
            v.setPadding(w.getSystemWindowInsetLeft(),w.getSystemWindowInsetTop(),
                w.getSystemWindowInsetRight(),bottom);
            return w.consumeSystemWindowInsets();
        });
        host=new FrameLayout(a);
        root.addView(host,new LinearLayout.LayoutParams(a.F,0,1));
        browser=new BrowserPage(a);
        dock=new Dock();
        editorLayout();
        root.addView(dock,a.F,a.W);
        // Some adjustResize windows consume the IME insets at the decor.
        // Also observe the actual visible frame, including legacy Android 8–10.
        Rect viewport=new Rect();
        root.getViewTreeObserver().addOnGlobalLayoutListener(()->{
            root.getWindowVisibleDisplayFrame(viewport);
            boolean typing=root.getRootView().getHeight()-viewport.bottom>a.dp(112)
                ||root.getPaddingBottom()>a.dp(112);
            if(typing!=keyboard){keyboard=typing;updateDock();}
            browser.keyboard(typing);
        });
        ProgressBar progress=new ProgressBar(a);
        host.addView(progress,new FrameLayout.LayoutParams(a.dp(32),a.dp(32),Gravity.CENTER));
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
        if(a.freshProfile&&!a.getPreferences(0).getBoolean("tourSeen",false))a.showTour();
    }
    private boolean syncShown(){return a.getPreferences(0).getBoolean("syncShown",true);}
    private void closeInput(){
        a.search.removeCallbacks(a.filter);
        View focused=a.getCurrentFocus();
        if(focused!=null){
            ((InputMethodManager)a.getSystemService(a.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focused.getWindowToken(),0);
            focused.clearFocus();
        }
    }
    private void mount(View content,int direction){
        if(content.getParent()!=host){
            host.removeAllViews();
            host.addView(content,a.F,a.F);
        }
        if(direction!=0)a.arrive(content,direction);
        a.getPreferences(0).edit().putString("lastPage",page).apply();
        navigationChanged();
    }
    void show(String target,boolean restore){
        if(!a.ready)return;
        hideMenu();
        if("EDITOR".equals(target)){showEditor("DECK",restore);return;}
        if(!Arrays.asList(HOME).contains(target))target="DECKS";
        if(page.equals(target)){
            if(catalog())a.list.smoothScrollToPosition(0);
            if(library!=null&&page.equals("DECKS"))library.refresh();
            return;
        }
        boolean wasEditor=editor();
        int delta=page.isEmpty()?0:wasEditor?-26:Arrays.asList(HOME).indexOf(target)>Arrays.asList(HOME).indexOf(page)?10:-10;
        a.openDecks.remember();
        closeInput();
        page=target;
        switch(target){
            case "CARDS":
                browser.page(false,"CARDS",restore);
                if(restore)a.openDecks.restore(false);
                mount(browser.root,delta);break;
            case "SYNC":
                mount(SyncTools.page(a),delta);break;
            case "SETTINGS":
                mount(a.tools.settingsView(),delta);a.tools.refreshPanel();break;
            default:
                if(library==null)library=new DeckLibrary(a);
                mount(library.view(),delta);library.refresh();break;
        }
    }
    void showEditor(String target,boolean restore){
        if(!a.ready)return;
        if("MORE".equals(target)){more();return;}
        hideMenu();
        if(!Arrays.asList(PAGES).contains(target))target="DECK";
        boolean entering=!editor();
        String before=section;
        if(!entering&&before.equals(target)&&restore){
            if(!wide()&&(target.equals("DECK")||target.equals("ADD")))a.list.smoothScrollToPosition(0);
            return;
        }
        if(restore)a.openDecks.remember();
        closeInput();
        if(entering&&!page.isEmpty())previous=page;
        page="EDITOR";section=target;
        a.openDecks.openActive();
        browser.page(true,target,restore);
        boolean isGrid=target.equals("DECK")||target.equals("ADD");
        if(!wide()&&isGrid&&restore)a.openDecks.restore(target.equals("DECK"));
        mount(browser.root,entering?26:0);
        if(!wide()&&!entering&&!before.equals(target))
            a.arrive(browser.content,pages.indexOf(target)>pages.indexOf(before)?16:-16);
    }
    void changed(String op){
        if(op.equals("deleteDeck")){show("DECKS",true);return;}
        if(page.equals("DECKS")&&library!=null)library.refresh();
        if(editor()&&!op.equals("switch"))browser.refreshSection();
        if(page.equals("SETTINGS"))a.tools.refreshPanel();
    }
    private void updateDock(){
        dock.setVisibility(keyboard||editor()&&wide()?View.GONE:View.VISIBLE);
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
            if(!overflow.isEmpty())slots.add("MORE");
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
                icons[i]=index<0?"more":ICONS[index];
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
    private void hideMenu(){
        if(menu==null)return;
        host.removeView(menu);menu=null;
        browser.root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        navigationChanged();
    }
    void more(){
        if(menu!=null){hideMenu();return;}
        if(overflow.isEmpty())return;
        menu=new FrameLayout(a);
        menu.setBackgroundColor(0x73000000);
        menu.setOnClickListener(v->hideMenu());
        LinearLayout grid=a.box(true);
        grid.setBackground(a.pill(a.PANEL,18));
        grid.setPadding(a.dp(8),a.dp(8),a.dp(8),a.dp(8));
        grid.setClickable(true);
        int columns=Math.min(3,overflow.size());
        for(int start=0;start<overflow.size();start+=columns){
            LinearLayout row=a.box(false);
            for(int k=start;k<start+columns;k++){
                if(k>=overflow.size()){row.addView(new Space(a),a.flex());continue;}
                String key=overflow.get(k);
                int i=Arrays.asList(PAGES).indexOf(key);
                TextView tile=a.button(NAMES[i],v->showEditor(key,true));
                tile.setSelected(section.equals(key));
                int ink=tile.isSelected()?a.MINT:a.INK;
                tile.setTextSize(13*a.fontScale);tile.setTextColor(ink);
                tile.setBackground(a.pill(tile.isSelected()?a.BLUE:a.PANEL,12));
                tile.setMinHeight(a.dp(76));tile.setPadding(a.dp(4),a.dp(8),a.dp(4),a.dp(8));
                tile.setCompoundDrawablesWithIntrinsicBounds(null,a.icon(ICONS[i],ink),null,null);
                tile.setCompoundDrawablePadding(a.dp(6));
                row.addView(tile,a.flex());
            }
            grid.addView(row,a.F,a.W);
        }
        ScrollView wrapper=new ScrollView(a);
        wrapper.addView(grid,a.F,a.W);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(Math.min(a.dp(440),host.getWidth()-a.dp(24)),a.W,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin=a.dp(8);
        menu.addView(wrapper,lp);
        browser.root.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        host.addView(menu,a.F,a.F);
        navigationChanged();
        if(a.motion()){
            wrapper.setTranslationY(a.dp(16));wrapper.setAlpha(.3f);
            wrapper.animate().translationY(0).alpha(1).setDuration(145).setInterpolator(a.ease);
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
                eligible=editor()&&!wide()&&!keyboard&&menu==null&&downY>browser.swipeTop()&&downY<a.getResources().getDisplayMetrics().heightPixels-a.dp(86)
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
    /** Only the highlight moves. The icon and label stay on a fixed touch target. */
    final class Dock extends FrameLayout {
        private String[] ids={};
        private boolean labels;
        private final LinearLayout row;
        private final View marker;
        private int selected=-1;
        private boolean pending;
        Dock(){
            super(a);
            setBackgroundColor(a.PANEL);
            marker=new View(a);marker.setBackground(a.pill((a.MINT&0xffffff)|0x32000000,18));
            FrameLayout.LayoutParams plate=new FrameLayout.LayoutParams(a.dp(56),a.dp(32));
            plate.topMargin=a.dp(6);
            addView(marker,plate);
            row=a.box(false);addView(row,a.F,a.W);
        }
        void update(String[] next,String[] names,String[] icons,String current,boolean showLabels){
            boolean rebuild=!Arrays.equals(ids,next)||labels!=showLabels;
            int old=selected;
            selected=Arrays.asList(next).indexOf(current);
            if(rebuild){
                ids=next;labels=showLabels;
                row.removeAllViews();
                for(int i=0;i<ids.length;i++){
                    String id=ids[i];
                    TextView item=a.button(labels?names[i]:"",v->{if(editor())showEditor(id,true);else show(id,true);});
                    item.setContentDescription(names[i]);
                    item.setBackground(null);item.setMinWidth(0);
                    item.setTextSize(12);item.setSingleLine(true);
                    item.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
                    item.setPadding(0,labels?a.dp(10):0,0,labels?a.dp(6):0);
                    item.setGravity(Gravity.CENTER);
                    if(labels){
                        item.setCompoundDrawablesWithIntrinsicBounds(null,a.icon(icons[i],a.SUB),null,null);
                        item.setCompoundDrawablePadding(a.dp(8));
                        item.setAutoSizeTextTypeUniformWithConfiguration(10,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                    }else ((MainActivity.PressButton)item).symbol(a.icon(icons[i],a.SUB));
                    item.setTag(icons[i]);
                    row.addView(item,new LinearLayout.LayoutParams(0,a.dp(labels?64:48),1));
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
            marker.setVisibility(selected<0?View.INVISIBLE:View.VISIBLE);
            if(rebuild){pending=true;requestLayout();}else if(old!=selected)position(true);
        }
        private void position(boolean animate){
            if(selected<0||row.getWidth()==0)return;
            View slot=row.getChildAt(selected);
            float x=slot.getLeft()+(slot.getWidth()-marker.getWidth())/2f;
            marker.animate().cancel();
            if(animate&&a.motion())marker.animate().translationX(x).setDuration(190).setInterpolator(a.ease);
            else marker.setTranslationX(x);
            marker.setTranslationY(a.dp(labels?0:2));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            super.onLayout(changed,l,t,r,b);
            if(changed||pending){pending=false;position(false);}
        }
    }
}
