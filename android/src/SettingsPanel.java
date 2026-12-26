package app.lockon.rustlab;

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
    private final ScrollView scroll;
    private final int width;
    private final ArrayList<Runnable> bindings=new ArrayList<>();
    private final ArrayList<View> groups=new ArrayList<>();
    private final ArrayList<LinearLayout> clusters=new ArrayList<>();
    private LinearLayout group;
    private int category;
    private static final String[] TABS={"General","Theme","Editor","Data"};
    private static final String[] FULL={"General","Appearance","Deck editor","Data & updates"};
    private static final String[] ICONS={"sliders","palette","decks","database"};
    private final int[] offsets=new int[TABS.length];
    private int pendingOffset=-1;

    // Sync and Settings share the same title and tab positions when switching pages.
    static LinearLayout header(MainActivity a,String title){
        LinearLayout header=a.box(false);
        header.setPaddingRelative(a.dp(16),a.dp(12),a.dp(16),a.dp(12));
        TextView heading=a.heading(title,26);
        heading.setMinHeight(a.dp(48));
        if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        header.addView(heading,a.flex());
        return header;
    }

    SettingsPanel(MainActivity owner,int section){
        a=owner;
        category=Math.max(0,Math.min(section,TABS.length-1));
        int device=a.phone.pageWidth();
        boolean wide=device>=a.dp(840);
        width=Math.min(a.dp(760),device-a.dp(wide?218:0));
        root=a.box(true);root.setGravity(Gravity.TOP);
        LinearLayout header=header(a,"Settings");
        root.addView(header,a.F,a.W);
        // Insets and the navigation rail reduce the space available to the
        // settings column. Bound it by the measured pane even on wide phones.
        scroll=new MobileScroll.Panel(a){
            @Override protected void onMeasure(int w,int h){
                int available=MeasureSpec.getSize(w);
                if(available>a.dp(760))w=MeasureSpec.makeMeasureSpec(a.dp(760),MeasureSpec.EXACTLY);
                super.onMeasure(w,h);
            }
            @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
                super.onLayout(changed,left,top,right,bottom);
                // Restore against the incoming section's actual height, before its first frame.
                if(pendingOffset>=0){
                    scrollTo(0,pendingOffset);
                    pendingOffset=-1;
                }
            }
        };
        sections=a.box(true);
        int p=a.dp(16);
        sections.setPadding(p,p,p,a.dp(24));
        scroll.addView(sections,new FrameLayout.LayoutParams(a.F,a.W,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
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
                SelectionMark.tab(a,tab);
                tab.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                tab.setCompoundDrawablePadding(a.dp(10));
                bindings.add(()->{
                    boolean chosen=category==id;
                    int ink=chosen?a.MINT:a.INK;
                    tab.setSelected(chosen);tab.setTextColor(ink);
                    tab.setCompoundDrawablesRelative(a.inlineIcon(ICONS[id],ink),null,null,null);
                });
                EditorPages.add(rail,tab,8);
            }
            ScrollView railScroll=new MobileScroll.Panel(a);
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
        if(old==section)return;
        offsets[old]=offset();
        category=section;
        pendingOffset=offsets[section];
        refresh();
        a.enterSection(scroll,section-old);
    }
    View page(int offset){
        refresh();
        if(offset>0)pendingOffset=offset;
        return root;
    }
    int category(){return category;}
    int offset(){return pendingOffset>=0?pendingOffset:scroll.getScrollY();}

    void group(int section,String title){
        LinearLayout block=a.box(true);
        block.setTag(section);groups.add(block);
        sections.addView(block,a.F,a.W);
        // The selected category already identifies the first group.
        if(!title.equals(FULL[section])){
            TextView heading=a.heading(title,18);
            heading.setPadding(0,0,0,a.dp(8));
            if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
            block.addView(heading,a.F,a.W);
        }
        group=a.box(true);
        // Only separate visible rows, including when the Sync shortcut changes.
        GradientDrawable divider=a.pill(android.graphics.Color.TRANSPARENT,0);
        divider.setSize(1,a.dp(8));
        group.setDividerDrawable(divider);
        group.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        clusters.add(group);
        block.addView(group,a.F,a.W);
    }
    static GradientDrawable surface(MainActivity a,int color,boolean first,boolean last){
        float top=a.dp(first?16:4),bottom=a.dp(last?16:4);
        GradientDrawable shape=a.pill(color,0);
        shape.setCornerRadii(new float[]{top,top,top,top,bottom,bottom,bottom,bottom});
        return shape;
    }
    private void shape(LinearLayout cluster){
        int first=-1,last=-1;
        for(int i=0;i<cluster.getChildCount();i++)if(cluster.getChildAt(i).getVisibility()!=View.GONE){
            if(first<0)first=i;
            last=i;
        }
        for(int i=first;i>=0&&i<=last;i++){
            View item=cluster.getChildAt(i);
            if(item.getVisibility()==View.GONE)continue;
            int corners=(first==i?1:0)|(last==i?2:0);
            if(Integer.valueOf(corners).equals(item.getTag()))continue;
            item.setTag(corners);
            item.setBackground(surface(a,a.PANEL,first==i,last==i));
            item.setClipToOutline(true);
        }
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
        if(action!=null)row.setOnClickListener(v->{if(a.ready)action.run();});
        row.setContentDescription(label);
        a.interactive(row,10);
        add(row);
        return row;
    }
    private LinearLayout description(String label,Supplier<String> detail,Runnable action){
        return description(label,detail,action,a.box(true));
    }
    private LinearLayout description(String label,Supplier<String> detail,Runnable action,LinearLayout caption){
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
                if(sub.isShown()&&sub.isLaidOut())a.arrive(sub);
            }
            sub.setVisibility(value.isEmpty()?View.GONE:View.VISIBLE);
            row.setContentDescription(value.isEmpty()?label:label+", "+value);
        });
    }

    private void leading(LinearLayout row,String icon){
        ImageView glyph=new ImageView(a);
        glyph.setImageDrawable(a.icon(icon,a.SUB));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(24),a.dp(24));
        lp.setMarginEnd(a.dp(12));
        row.addView(glyph,0,lp);
    }
    private void disclosure(LinearLayout row,String symbol){
        ImageView arrow=new ImageView(a);
        arrow.setImageDrawable(a.inlineIcon(symbol,a.SUB));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(20),a.dp(20));
        lp.setMarginStart(a.dp(8));
        row.addView(arrow,lp);
    }
    void item(String label,String icon,Supplier<String> value,Consumer<View> open){
        LinearLayout row=description(label,value,null);
        row.setOnClickListener(v->{if(a.ready)open.accept(v);});
        leading(row,icon);
        disclosure(row,"chevd");
    }

    View action(String label,String icon,Supplier<String> detail,String button,Runnable clicked){
        LinearLayout caption=a.box(true);
        LinearLayout row=description(label,detail,clicked,caption);
        leading(row,icon);
        if(button==null){
            disclosure(row,"chev");
            return row;
        }
        TextView value=a.text(button,14,a.MINT,false);
        value.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        // Keep the entire row as a single action. A trailing label should
        // never squeeze a device name or description into a narrow column.
        if(width<a.dp(310)*a.fontScale*a.getResources().getConfiguration().fontScale){
            value.setPadding(0,a.dp(8),0,0);
            caption.addView(value,a.F,a.W);
        }else{
            value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            value.setMaxWidth(Math.round((width-a.dp(64))*.42f));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.W,a.W);
            lp.setMarginStart(a.dp(12));row.addView(value,lp);
        }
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
        lp.setMarginStart(a.dp(16));row.addView(mark,lp);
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
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(312),a.W);
            lp.setMarginStart(a.dp(8));holder.addView(options,lp);
        }
        add(holder);
    }

    /** A stationary selection for each cell, including wrapped rows. */
    static final class Segments extends FrameLayout {
        final MainActivity a;
        final TextView[] cells;
        final IntSupplier index;
        final boolean tabs;
        final int gap;
        private int active=-1,columns,cellWidth,cellHeight,minWidth;
        Segments(MainActivity owner,String label,String[] labels,IntSupplier index,Consumer<Integer> pick,boolean tabs){
            super(owner);
            a=owner;this.index=index;this.tabs=tabs;gap=a.dp(8);
            if(tabs){
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.F,a.W);
                lp.setMargins(a.dp(16),0,a.dp(16),0);
                setLayoutParams(lp);
            }
            setBackground(a.pill(tabs?a.PANEL:a.BG,14));
            int p=a.dp(4);
            setPadding(p,p,p,p);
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
                SelectionMark.tab(a,cell);
                addView(cell);
            }
        }
        void refresh(){
            int next=index.getAsInt();
            if(next==active)return;
            active=next;
            for(int i=0;i<cells.length;i++){
                TextView cell=cells[i];
                cell.setSelected(active==i);
                cell.setTextColor(i==active?a.MINT:(tabs?a.SUB:a.INK));
            }
        }
        // Measure the actual labels at the current font scale. On a narrow screen
        // reflow whole choices into a grid before a word can break across lines.
        @Override protected void onMeasure(int w,int h){
            int width=MeasureSpec.getSize(w);
            int room=Math.max(0,width-getPaddingLeft()-getPaddingRight());
            int fit=(room+gap)/(Math.max(minWidth,a.dp(48))+gap);
            columns=fit>=cells.length?cells.length:cells.length==4&&fit>=2?2:1;
            cellWidth=(room-gap*(columns-1))/columns;
            int exact=MeasureSpec.makeMeasureSpec(cellWidth,MeasureSpec.EXACTLY);
            cellHeight=0;
            for(TextView cell:cells){
                cell.measure(exact,MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
                cellHeight=Math.max(cellHeight,cell.getMeasuredHeight());
            }
            int rows=cells.length/columns;
            int height=cellHeight*rows+gap*(rows-1)+getPaddingTop()+getPaddingBottom();
            setMeasuredDimension(width,resolveSize(height,h));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            int left=(r-l-columns*cellWidth-gap*(columns-1))/2;
            for(int i=0;i<cells.length;i++){
                int col=getLayoutDirection()==LAYOUT_DIRECTION_RTL?columns-1-i%columns:i%columns;
                int x=left+(cellWidth+gap)*col, y=getPaddingTop()+(cellHeight+gap)*(i/columns);
                cells[i].layout(x,y,x+cellWidth,y+cellHeight);
            }
        }
    }

    void editorSections(java.util.function.Predicate<String> shown,Consumer<String> toggle){
        LinearLayout holder=a.box(true);
        inset(holder);
        TextView title=label("Visible editor sections");
        title.setPadding(0,0,0,a.dp(8));
        holder.addView(title,a.F,a.W);
        LinearLayout grid=a.box(true);
        float scale=a.fontScale*a.getResources().getConfiguration().fontScale;
        int cols=width>=a.dp(600)?3:width<a.dp(245)*scale?1:2;
        for(int start=2;start<PhoneShell.PAGES.length;start+=cols){
            LinearLayout line=a.box(false);
            for(int i=start;i<start+cols;i++){
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,a.F,1);
                lp.setMargins(a.dp(4),a.dp(4),a.dp(4),a.dp(4));
                if(i>=PhoneShell.PAGES.length){line.addView(new Space(a),lp);continue;}
                String id=PhoneShell.PAGES[i],name=PhoneShell.NAMES[i];
                TextView cell=a.button(name,v->{if(a.ready)toggle.accept(id);});
                cell.setTextSize(13*a.fontScale);
                cell.setPadding(a.dp(8),a.dp(4),a.dp(8),a.dp(4));
                cell.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                cell.setCompoundDrawablePadding(a.dp(8));
                a.selectionSurface(cell,a.BG,12,false);
                bindings.add(()->{
                    boolean visible=shown.test(id);
                    if(cell.getContentDescription()!=null&&cell.isSelected()==visible)return;
                    cell.setSelected(visible);
                    cell.setContentDescription(name+(visible?", shown":", hidden"));
                    int tint=visible?a.MINT:a.SUB;
                    cell.setTextColor(tint);
                    cell.setCompoundDrawablesRelative(a.inlineIcon(visible?"check":"plus",tint),null,null,null);
                });
                line.addView(cell,lp);
            }
            grid.addView(line,a.F,a.W);
        }
        holder.addView(grid,a.F,a.W);
        add(holder);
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
        group.addView(button,a.F,a.W);
        clusters.remove(group);
    }

    void refresh(){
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
        for(LinearLayout cluster:clusters)shape(cluster);
    }
}
