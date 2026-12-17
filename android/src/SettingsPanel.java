package app.lockon.rustlab;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** The four Settings sections belong to the navigation stack. Only a choice list is modal. */
final class SettingsPanel {
    private final MainActivity a;
    private final LinearLayout root,sections;
    private final Dialog dialog;
    private final ScrollView scroll;
    private final int width;
    private final ArrayList<Runnable> bindings=new ArrayList<>();
    private final ArrayList<View> groups=new ArrayList<>();
    private LinearLayout group;
    private int category;
    private static final String[] TABS={"General","Theme","Editor","Data"};
    private static final String[] FULL={"General","Appearance","Deck editor","Data & updates"};
    private static final String[] ICONS={"sliders","palette","decks","database"};

    // Sync and Settings share the same title and tab positions when switching pages.
    static LinearLayout header(MainActivity a,String title,boolean modal){
        LinearLayout header=a.box(false);
        header.setPaddingRelative(a.dp(modal?20:16),a.dp(modal?8:12),a.dp(modal?8:16),a.dp(modal?4:12));
        TextView heading=a.heading(title,modal?20:26);
        heading.setMinHeight(a.dp(48));
        if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        header.addView(heading,a.flex());
        return header;
    }

    SettingsPanel(MainActivity owner,int section){
        this(owner,null);
        category=Math.max(0,Math.min(section,TABS.length-1));
    }

    SettingsPanel(MainActivity owner,String title){
        a=owner;
        int device=title==null?a.phone.pageWidth():a.getResources().getDisplayMetrics().widthPixels;
        boolean wide=title==null&&device>=a.dp(840);
        width=Math.min(a.dp(title==null?760:560),device-a.dp(title==null?(wide?218:0):24));
        root=a.box(true);root.setGravity(Gravity.TOP);
        LinearLayout header=header(a,title==null?"Settings":title,title!=null);
        root.addView(header,a.F,a.W);
        // Insets and the navigation rail reduce the space available to the
        // settings column. Bound it by the measured pane even on wide phones.
        scroll=new ScrollView(a){
            @Override protected void onMeasure(int w,int h){
                int available=MeasureSpec.getSize(w);
                if(available>a.dp(760))w=MeasureSpec.makeMeasureSpec(a.dp(760),MeasureSpec.EXACTLY);
                super.onMeasure(w,h);
            }
        };
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollBarSize(a.dp(3));
        scroll.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        sections=a.box(true);
        int p=a.dp(title==null?16:12);
        sections.setPadding(p,a.dp(title==null?16:4),p,a.dp(title==null?24:12));
        scroll.addView(sections,new FrameLayout.LayoutParams(a.F,a.W,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        if(title!=null){
            dialog=new Dialog(a);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            header.addView(a.closeButton(dialog,false),a.dp(48),a.dp(48));
            root.addView(scroll,a.F,a.W);
            dialog.setContentView(root);
            int side=a.dp(12);
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(a.pill(a.PANEL,22),side,0,side,0));
            return;
        }
        dialog=null;
        LinearLayout body=a.box(false);
        body.setGravity(Gravity.TOP);
        root.addView(body,new LinearLayout.LayoutParams(a.F,0,1));
        LinearLayout page=a.box(true);
        page.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        if(wide){
            LinearLayout rail=a.box(true);
            rail.setPadding(a.dp(12),a.dp(8),a.dp(12),0);
            for(int i=0;i<FULL.length;i++){
                int id=i;
                TextView tab=a.button(FULL[i],v->select(id));
                tab.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                tab.setCompoundDrawablePadding(a.dp(10));
                bindings.add(()->{
                    boolean chosen=category==id;
                    int ink=chosen?a.MINT:a.INK;
                    tab.setSelected(chosen);tab.setTextColor(ink);
                    tab.setCompoundDrawablesRelative(a.inlineIcon(ICONS[id],ink),null,null,null);
                    tab.setBackground(chosen?a.pill(a.BLUE,10):null);
                });
                rail.addView(tab,a.F,a.W);
            }
            ScrollView railScroll=new ScrollView(a);
            railScroll.addView(rail,a.F,a.W);
            body.addView(railScroll,a.dp(218),a.F);
        }else{
            Segments navigation=new Segments(a,"Settings",TABS,()->category,this::select,true);
            bindings.add(navigation::refresh);
            page.addView(navigation);
        }
        body.addView(page,new LinearLayout.LayoutParams(0,a.F,1));
        page.addView(scroll,new LinearLayout.LayoutParams(a.F,0,1));
    }

    private void select(int section){
        int old=category;
        category=section;
        refresh();
        scroll.scrollTo(0,0);
        if(old!=section)a.arrive(sections,old<section?8:-8);
    }
    View page(int offset){
        refresh();
        if(offset>0)scroll.post(()->scroll.scrollTo(0,offset));
        return root;
    }
    int category(){return category;}
    int offset(){return scroll.getScrollY();}

    void group(int section,String title,String icon){
        LinearLayout block=a.box(true);
        block.setTag(section);groups.add(block);
        sections.addView(block,a.F,a.W);
        // The selected category already identifies the first group.
        if(!title.equals(FULL[section])){
            TextView heading=a.heading(title,16);
            heading.setCompoundDrawablesRelative(a.inlineIcon(icon,a.MINT),null,null,null);
            heading.setCompoundDrawablePadding(a.dp(8));
            heading.setPadding(0,0,0,a.dp(8));
            if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
            block.addView(heading,a.F,a.W);
        }
        group=a.box(true);
        group.setBackground(a.pill(a.PANEL,14));
        group.setClipToOutline(true);
        GradientDrawable divider=a.pill((a.SUB&0xffffff)|0x38000000,0);
        divider.setSize(1,1);
        group.setDividerDrawable(divider);
        group.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        group.setDividerPadding(a.dp(16));
        block.addView(group,a.F,a.W);
    }
    void choices(){
        group=a.box(true);
        sections.addView(group,a.F,a.W);
    }
    private void add(View child){group.addView(child,a.F,a.W);}
    private TextView label(String text){
        TextView view=a.text(text,15,a.INK,false);
        view.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return view;
    }
    private void inset(View child){
        child.setPadding(a.dp(16),a.dp(12),a.dp(16),a.dp(12));
    }
    private LinearLayout row(String label,View caption,Runnable action){
        LinearLayout row=a.box(false);
        row.setMinimumHeight(a.dp(56));
        inset(row);
        row.addView(caption,a.flex());
        row.setFocusable(true);
        row.setOnClickListener(v->{if(a.ready)action.run();});
        row.setContentDescription(label);
        a.interactive(row,10);
        add(row);
        return row;
    }
    private LinearLayout description(String label,Supplier<String> detail,Runnable action){
        LinearLayout caption=a.box(true);
        caption.addView(label(label),a.F,a.W);
        LinearLayout row=row(label,caption,action);
        if(detail!=null){
            TextView sub=a.text("",13,a.SUB,false);
            sub.setPadding(0,a.dp(4),0,0);
            caption.addView(sub,a.F,a.W);
            bindDetail(row,label,sub,detail);
        }
        return row;
    }
    private void bindDetail(View row,String label,TextView sub,Supplier<String> detail){
        bindings.add(()->{
            String value=detail.get();
            if(!value.contentEquals(sub.getText())){
                sub.setText(value);
                if(dialog==null&&sub.isShown()&&sub.isLaidOut())a.roll(sub,1);
            }
            sub.setVisibility(value.isEmpty()?View.GONE:View.VISIBLE);
            row.setContentDescription(value.isEmpty()?label:label+", "+value);
        });
    }

    void item(String label,Supplier<String> value,Runnable action){
        TextView name=label(label);
        TextView choice=a.text("",14,a.MINT,false);
        choice.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        // Short choices sit by their arrow. Long ruleset names use the entire next line.
        LinearLayout caption=new LinearLayout(a){
            @Override protected void onMeasure(int w,int h){
                float needed=name.getPaint().measureText(label)+a.dp(12)
                    +choice.getPaint().measureText(choice.getText(),0,choice.length());
                boolean stack=needed>MeasureSpec.getSize(w);
                if(stack!=(getOrientation()==VERTICAL)){
                    setOrientation(stack?VERTICAL:HORIZONTAL);
                    choice.setGravity((stack?Gravity.START:Gravity.END)|Gravity.CENTER_VERTICAL);
                    choice.setPadding(0,stack?a.dp(4):0,0,0);
                }
                super.onMeasure(w,h);
            }
        };
        caption.setGravity(Gravity.CENTER_VERTICAL);
        caption.addView(name,a.W,a.W);
        caption.addView(choice,a.F,a.W);
        LinearLayout row=row(label,caption,action);
        bindDetail(row,label,choice,value);
        ImageView arrow=new ImageView(a);
        arrow.setImageDrawable(a.inlineIcon("chevd",a.MINT));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(20),a.dp(20));
        lp.setMarginStart(a.dp(8));
        row.addView(arrow,lp);
    }

    View action(String label,Supplier<String> detail,String button,Runnable clicked){
        LinearLayout row=description(label,detail,clicked);
        TextView value=a.text(button,14,a.MINT,false);
        value.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        value.setMaxWidth(Math.round((width-a.dp(64))*.42f));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.W,a.W);
        lp.setMarginStart(a.dp(12));
        row.addView(value,lp);
        bindings.add(()->{
            String text=detail==null?"":detail.get();
            row.setContentDescription(label+", "+(text.isEmpty()?"":text+", ")+button);
        });
        return row;
    }
    void visibleWhen(View row,BooleanSupplier visible){
        bindings.add(()->row.setVisibility(visible.getAsBoolean()?View.VISIBLE:View.GONE));
    }
    void toggle(String label,String detail,BooleanSupplier value,Runnable action){
        LinearLayout row=description(label,detail==null?null:()->detail,action);
        Switch mark=new Switch(a);
        mark.setFocusable(false);mark.setClickable(false);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int[][] states={{android.R.attr.state_checked},{}};
        ColorStateList tint=new ColorStateList(states,new int[]{a.MINT,a.SUB});
        mark.setThumbTintList(tint);
        mark.setTrackTintList(new ColorStateList(states,new int[]{
            (a.MINT&0xffffff)|0x78000000,(a.SUB&0xffffff)|0x48000000}));
        row.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View view,android.view.accessibility.AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(view,info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(mark.isChecked());
            }
        });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.W,a.W);
        lp.setMarginStart(a.dp(8));row.addView(mark,lp);
        bindings.add(()->{
            mark.setChecked(value.getAsBoolean());
            if(!a.motion())mark.jumpDrawablesToCurrentState();
        });
    }

    void segments(String label,String[] labels,IntSupplier index,Consumer<Integer> pick){
        boolean stacked=width<a.dp(600)||a.fontScale*a.getResources().getConfiguration().fontScale>1.25f;
        LinearLayout holder=a.box(stacked);
        inset(holder);
        TextView title=label(label);
        Segments options=new Segments(a,label,labels,index,pick,false);
        bindings.add(options::refresh);
        if(stacked){
            title.setPadding(0,0,0,a.dp(8));
            holder.addView(title,a.F,a.W);
            holder.addView(options,a.F,a.W);
        }else{
            holder.addView(title,a.flex());
            holder.addView(options,a.dp(312),a.W);
        }
        add(holder);
    }

    /** The indicator moves independently of the labels, even on rapid reversal. */
    static final class Segments extends FrameLayout {
        final MainActivity a;
        final View thumb;
        final TextView[] cells;
        final IntSupplier index;
        final boolean tabs;
        private int active=-1,columns,cellWidth,cellHeight,minWidth;
        Segments(MainActivity owner,String label,String[] labels,IntSupplier index,Consumer<Integer> pick,boolean tabs){
            super(owner);
            a=owner;this.index=index;this.tabs=tabs;
            if(tabs){
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.F,a.W);
                lp.setMargins(a.dp(16),0,a.dp(16),0);
                setLayoutParams(lp);
            }
            setBackground(a.pill(tabs?a.PANEL:a.BG,14));
            int p=a.dp(4);
            setPadding(p,p,p,p);
            thumb=new View(a);
            thumb.setBackground(a.pill(tabs?a.BLUE:a.MINT,10));
            addView(thumb);
            cells=new TextView[labels.length];
            for(int i=0;i<labels.length;i++){
                int choice=i;
                TextView cell=cells[i]=a.text(labels[i],tabs?14:13,a.INK,false);
                cell.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
                cell.setGravity(Gravity.CENTER);cell.setMinHeight(a.dp(48));
                cell.setPadding(p,p,p,p);
                minWidth=Math.max(minWidth,(int)Math.ceil(cell.getPaint().measureText(labels[i]))+2*p);
                cell.setContentDescription(label+", "+labels[i]);
                cell.setOnClickListener(v->{
                    if(!a.ready)return;
                    if(choice!=active)pick.accept(choice);
                });
                a.interactive(cell,10);
                addView(cell);
            }
        }
        void refresh(){
            int next=index.getAsInt();
            if(next==active)return;
            boolean animate=active>=0&&isShown()&&isLaidOut()&&a.motion();
            active=next;
            for(int i=0;i<cells.length;i++){
                TextView cell=cells[i];
                cell.setSelected(active==i);
                cell.setTextColor(i==active?(tabs?a.MINT:a.BG):(tabs?a.SUB:a.INK));
            }
            position(animate);
        }
        // Measure the actual labels at the current font scale. On a narrow screen
        // reflow whole choices into a grid before a word can break across lines.
        @Override protected void onMeasure(int w,int h){
            int width=MeasureSpec.getSize(w);
            int room=Math.max(0,width-getPaddingLeft()-getPaddingRight());
            int fit=room/Math.max(minWidth,a.dp(48));
            columns=fit>=cells.length?cells.length:cells.length==4&&fit>=2?2:1;
            cellWidth=room/columns;
            int exact=MeasureSpec.makeMeasureSpec(cellWidth,MeasureSpec.EXACTLY);
            cellHeight=0;
            for(TextView cell:cells){
                cell.measure(exact,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
                cellHeight=Math.max(cellHeight,cell.getMeasuredHeight());
            }
            thumb.measure(exact,MeasureSpec.makeMeasureSpec(cellHeight,MeasureSpec.EXACTLY));
            int height=cellHeight*(cells.length/columns)+getPaddingTop()+getPaddingBottom();
            setMeasuredDimension(width,resolveSize(height,h));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            thumb.layout(0,0,cellWidth,cellHeight);
            int left=(r-l-columns*cellWidth)/2;
            for(int i=0;i<cells.length;i++){
                int col=getLayoutDirection()==LAYOUT_DIRECTION_RTL?columns-1-i%columns:i%columns;
                int x=left+cellWidth*col, y=getPaddingTop()+cellHeight*(i/columns);
                cells[i].layout(x,y,x+cellWidth,y+cellHeight);
            }
            if(changed)position(false);
        }
        private void position(boolean animate){
            if(active<0||cells[active].getWidth()==0)return;
            int x=cells[active].getLeft(),y=cells[active].getTop();
            if(animate)thumb.animate().translationX(x).translationY(y).setDuration(140).setInterpolator(a.ease);
            else {thumb.animate().cancel();thumb.setTranslationX(x);thumb.setTranslationY(y);}
        }
    }

    void editorSections(java.util.function.Predicate<String> shown,Consumer<String> toggle){
        LinearLayout holder=a.box(true);
        inset(holder);
        TextView title=label("Visible editor sections");
        title.setPadding(0,a.dp(4),0,a.dp(6));
        holder.addView(title,a.F,a.W);
        LinearLayout grid=a.box(true);
        float scale=a.fontScale*a.getResources().getConfiguration().fontScale;
        int cols=width>=a.dp(600)?3:width<a.dp(245)*scale?1:2;
        for(int start=2;start<PhoneShell.PAGES.length;start+=cols){
            LinearLayout line=a.box(false);
            for(int i=start;i<start+cols;i++){
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,a.F,1);
                lp.setMargins(a.dp(3),a.dp(3),a.dp(3),a.dp(3));
                if(i>=PhoneShell.PAGES.length){line.addView(new Space(a),lp);continue;}
                String id=PhoneShell.PAGES[i],name=PhoneShell.NAMES[i];
                TextView cell=a.button(name,v->{if(a.ready)toggle.accept(id);});
                cell.setTextSize(13*a.fontScale);
                cell.setPadding(a.dp(9),a.dp(5),a.dp(9),a.dp(5));
                cell.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                cell.setCompoundDrawablePadding(a.dp(7));
                bindings.add(()->{
                    boolean visible=shown.test(id);
                    if(cell.getContentDescription()!=null&&cell.isSelected()==visible)return;
                    cell.setSelected(visible);
                    cell.setContentDescription(name+(visible?", shown":", hidden"));
                    int tint=visible?a.MINT:a.SUB;
                    cell.setTextColor(tint);
                    cell.setCompoundDrawablesRelative(a.inlineIcon(visible?"check":"plus",tint),null,null,null);
                    cell.setBackground(a.pill(visible?a.BLUE:a.BG,12));
                });
                line.addView(cell,lp);
            }
            grid.addView(line,a.F,a.W);
        }
        holder.addView(grid,a.F,a.W);
        add(holder);
    }

    void choice(String label,boolean selected,int swatch,Runnable action){
        LinearLayout row=row(label,label(label),()->{dialog.dismiss();action.run();});
        row.setSelected(selected);
        if(swatch!=0){
            View sample=new View(a);
            sample.setBackground(a.pill(swatch,12));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(22),a.dp(22));
            lp.setMarginEnd(a.dp(12));
            row.addView(sample,0,lp);
        }
        if(selected){
            row.setBackground(a.pill(a.BLUE,12));
            ImageView check=new ImageView(a);
            check.setImageDrawable(a.icon("check",a.MINT));
            row.addView(check,a.dp(20),a.dp(20));
        }
    }
    void destructiveAction(String label,Runnable action){
        TextView button=a.button(label,v->{if(a.ready)action.run();});
        button.setTextColor(a.DANGER);
        button.setCompoundDrawablesRelative(a.inlineIcon("trash",a.DANGER),null,null,null);
        button.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        button.setCompoundDrawablePadding(a.dp(10));
        button.setMinHeight(a.dp(54));
        inset(button);
        button.setBackground(a.pill((a.DANGER&0xffffff)|0x16000000,16));
        add(button);
    }

    void refresh(){
        if(dialog!=null)dialog.getWindow().setWindowAnimations(a.motion()?android.R.style.Animation_Dialog:0);
        boolean first=true;
        for(View tile:groups){
            boolean visible=(Integer)tile.getTag()==category;
            tile.setVisibility(visible?View.VISIBLE:View.GONE);
            if(visible){
                LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)tile.getLayoutParams();
                int gap=first?0:a.dp(24);
                if(lp.topMargin!=gap){lp.topMargin=gap;tile.setLayoutParams(lp);}
                first=false;
            }
        }
        for(Runnable binding:bindings)binding.run();
    }
    void dismiss(){if(dialog!=null)dialog.dismiss();}
    void show(Runnable onDismiss){
        refresh();
        dialog.setOnDismissListener(d->onDismiss.run());
        dialog.show();
        dialog.getWindow().setLayout(width==a.dp(560)?a.dp(584):a.F,a.W);
    }
}
