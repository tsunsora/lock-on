package app.lockon.rustlab;

import android.app.Dialog;
import android.content.res.ColorStateList;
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

    SettingsPanel(MainActivity owner,int section){
        this(owner,null);
        category=Math.max(0,Math.min(section,TABS.length-1));
    }

    SettingsPanel(MainActivity owner,String title){
        a=owner;
        int device=a.getResources().getDisplayMetrics().widthPixels;
        boolean wide=title==null&&device>=a.dp(840);
        width=Math.min(a.dp(title==null?760:560),device-a.dp(title==null?(wide?218:0):24));
        root=a.box(true);root.setGravity(Gravity.TOP);
        LinearLayout header=a.box(false);
        header.setPadding(a.dp(title==null?16:20),a.dp(8),a.dp(8),a.dp(4));
        TextView heading=a.heading(title==null?"Settings":title,title==null?24:20);
        heading.setMinHeight(a.dp(44));
        if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        header.addView(heading,a.flex());
        root.addView(header,a.F,a.W);
        scroll=new ScrollView(a);
        scroll.setVerticalScrollBarEnabled(true);
        sections=a.box(true);
        int p=a.dp(title==null?16:12);
        sections.setPadding(p,a.dp(4),p,a.dp(title==null?24:14));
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
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.F,a.W);
            lp.setMargins(a.dp(12),a.dp(8),a.dp(12),a.dp(8));
            page.addView(new Segments("Settings",TABS,()->category,this::select,true,null),lp);
        }
        body.addView(page,new LinearLayout.LayoutParams(0,a.F,1));
        page.addView(scroll,new LinearLayout.LayoutParams(device>a.dp(760)?width:a.F,0,1));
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

    private GradientDrawable panel(int color){
        GradientDrawable shape=a.pill(color,14);
        shape.setStroke(Math.max(1,a.dp(1)),(a.INK&0xffffff)|0x16000000);
        return shape;
    }
    void group(int section,String title,String icon){
        group=a.box(true);
        group.setBackground(panel(a.PANEL));
        int inset=a.dp(14);
        group.setPadding(inset,inset,inset,inset);
        TextView heading=a.heading(title,17);
        heading.setCompoundDrawablesRelative(a.inlineIcon(icon,a.MINT),null,null,null);
        heading.setCompoundDrawablePadding(a.dp(10));
        if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        heading.setMinHeight(a.dp(24));
        group.addView(heading,a.F,a.W);
        group.setTag(section);groups.add(group);
        sections.addView(group,a.F,a.W);
    }
    void choices(){
        group=a.box(true);
        group.setBackground(a.pill(a.BG,14));
        sections.addView(group,a.F,a.W);
    }
    private void add(View child){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.F,a.W);
        if(dialog==null)lp.topMargin=a.dp(12);
        group.addView(child,lp);
    }

    private LinearLayout row(String label,Supplier<String> detail,Runnable action){
        LinearLayout row=a.box(false);
        row.setMinimumHeight(a.dp(dialog==null?48:52));
        if(dialog!=null)row.setPadding(a.dp(14),a.dp(8),a.dp(12),a.dp(8));
        LinearLayout caption=a.box(true);
        TextView name=a.text(label,15,a.INK,dialog==null);
        caption.addView(name,a.F,a.W);
        if(detail!=null){
            TextView sub=a.text("",13,a.SUB,false);
            sub.setPadding(0,a.dp(3),0,0);
            caption.addView(sub,a.F,a.W);
            bindings.add(()->{
                String value=detail.get();
                sub.setText(value);
                sub.setVisibility(value.isEmpty()?View.GONE:View.VISIBLE);
                row.setContentDescription(value.isEmpty()?label:label+", "+value);
            });
        }
        row.addView(caption,a.flex());
        row.setFocusable(true);
        row.setOnClickListener(v->{if(a.ready)action.run();});
        row.setContentDescription(label);
        a.interactive(row,10);
        add(row);
        return row;
    }

    void item(String label,Supplier<String> value,Runnable action){
        LinearLayout row=row(label,null,action);
        TextView current=control();
        current.setCompoundDrawablesRelative(null,null,a.inlineIcon("chevd",a.SUB),null);
        current.setCompoundDrawablePadding(a.dp(6));
        current.setMaxWidth(Math.round((width-a.dp(60))*.53f));
        row.addView(current,a.W,a.W);
        bindings.add(()->{
            String text=value.get();
            if(!text.contentEquals(current.getText())){
                current.setText(text);
                if(current.isLaidOut())a.roll(current,1);
            }
            row.setContentDescription(label+", "+text);
        });
    }

    private TextView control(){
        TextView value=a.text("",14,a.INK,true);
        value.setGravity(Gravity.CENTER);
        value.setBackground(a.pill(a.BLUE,10));
        value.setMinHeight(a.dp(40));
        value.setPadding(a.dp(10),a.dp(6),a.dp(10),a.dp(6));
        return value;
    }

    View action(String label,Supplier<String> detail,String button,Runnable clicked){
        LinearLayout row=row(label,detail,clicked);
        TextView value=control();
        value.setText(button);value.setTextColor(a.MINT);
        value.setMaxWidth(Math.round((width-a.dp(60))*.45f));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.W,a.W);
        lp.setMarginStart(a.dp(8));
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
        LinearLayout row=row(label,detail==null?null:()->detail,action);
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

    void segments(String label,String[] labels,IntSupplier index,Consumer<Integer> pick,Runnable more){
        LinearLayout holder=a.box(width<a.dp(600));
        LinearLayout top=a.box(false);
        top.addView(a.text(label,15,a.INK,true),a.flex());
        if(more!=null)top.addView(a.iconButton("more",label+" options",v->more.run()),a.dp(48),a.dp(48));
        Segments options=new Segments(label,labels,index,pick,false,more);
        if(width<a.dp(600)){
            top.setPadding(0,0,0,more==null?a.dp(8):0);
            holder.addView(top,a.F,a.W);
            holder.addView(options,a.F,a.W);
        }else{
            holder.addView(top,a.flex());
            holder.addView(options,a.dp(312),a.W);
        }
        add(holder);
    }

    /** The indicator moves independently of the labels, even on rapid reversal. */
    private final class Segments extends FrameLayout {
        final View thumb;
        final LinearLayout strip;
        int active=-1;
        Segments(String label,String[] labels,IntSupplier index,Consumer<Integer> pick,boolean tabs,Runnable more){
            super(a);
            setBackground(a.pill(tabs?a.PANEL:a.BLUE,10));
            thumb=new View(a);
            thumb.setBackground(a.pill(tabs?a.BLUE:a.MINT,7));
            addView(thumb,new FrameLayout.LayoutParams(0,0));
            strip=a.box(false);
            strip.setPadding(a.dp(4),a.dp(4),a.dp(4),a.dp(4));
            int limit=more==null?labels.length:3;
            for(int i=0;i<limit;i++){
                int choice=i;
                TextView cell=a.text(labels[i],13,a.INK,true);
                cell.setGravity(Gravity.CENTER);cell.setMinHeight(a.dp(48));
                cell.setPadding(0,a.dp(3),0,a.dp(3));
                cell.setContentDescription(label+", "+labels[i]);
                cell.setOnClickListener(v->{
                    if(!a.ready)return;
                    if(choice!=active)pick.accept(choice);
                    else if(more!=null&&choice==limit-1)more.run();
                });
                a.interactive(cell,7);
                strip.addView(cell,new LinearLayout.LayoutParams(0,a.F,1));
            }
            addView(strip,a.F,a.W);
            bindings.add(()->{
                int selected=index.getAsInt(),next=Math.min(selected,limit-1);
                if(more!=null){
                    TextView last=(TextView)strip.getChildAt(limit-1);
                    String name=labels[Math.max(selected,limit-1)];
                    if(!name.contentEquals(last.getText())){
                        last.setText(name);
                        last.setContentDescription(label+", "+name);
                    }
                }
                if(next==active)return;
                boolean animate=active>=0&&isLaidOut()&&a.motion();
                active=next;
                for(int i=0;i<strip.getChildCount();i++){
                    TextView cell=(TextView)strip.getChildAt(i);
                    cell.setSelected(active==i);
                    cell.setTextColor(i==active?(tabs?a.MINT:a.BG):(tabs?a.SUB:a.INK));
                }
                position(animate);
            });
        }
        void position(boolean animate){
            View cell=strip.getChildAt(active);
            if(cell==null||cell.getWidth()==0)return;
            int x=cell.getLeft(),y=cell.getTop();
            thumb.layout(0,y,cell.getWidth(),cell.getBottom());
            if(animate)thumb.animate().translationX(x).setDuration(140).setInterpolator(a.ease);
            else {thumb.animate().cancel();thumb.setTranslationX(x);}
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            super.onLayout(changed,l,t,r,b);
            if(changed)position(false);
            else {
                View cell=strip.getChildAt(active);
                if(cell!=null)thumb.layout(0,cell.getTop(),cell.getWidth(),cell.getBottom());
            }
        }
    }

    void editorSections(java.util.function.Predicate<String> shown,Consumer<String> toggle){
        LinearLayout holder=a.box(true);
        TextView title=a.text("Visible editor sections",15,a.INK,true);
        title.setPadding(0,a.dp(4),0,a.dp(6));
        holder.addView(title,a.F,a.W);
        LinearLayout grid=a.box(true);
        grid.setBackground(a.pill(a.BG,12));
        grid.setPadding(a.dp(2),a.dp(2),a.dp(2),a.dp(2));
        for(int start=2;start<PhoneShell.PAGES.length;start+=3){
            LinearLayout line=a.box(false);
            for(int i=start;i<start+3;i++){
                String id=PhoneShell.PAGES[i],name=PhoneShell.NAMES[i];
                TextView cell=a.button(name,v->{if(a.ready)toggle.accept(id);});
                cell.setTextSize(13*a.fontScale);
                cell.setPadding(a.dp(3),a.dp(6),a.dp(3),a.dp(6));
                bindings.add(()->{
                    boolean visible=shown.test(id);
                    cell.setSelected(visible);
                    cell.setContentDescription(name+(visible?", shown":", hidden"));
                    cell.setTextColor(visible?a.MINT:a.SUB);
                    cell.setBackground(visible?a.pill(a.BLUE,8):null);
                });
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,a.F,1);
                lp.setMargins(a.dp(2),a.dp(2),a.dp(2),a.dp(2));
                line.addView(cell,lp);
            }
            grid.addView(line,a.F,a.W);
        }
        holder.addView(grid,a.F,a.W);
        add(holder);
    }

    void accents(String[] names,int[] values,int selected,Consumer<Integer> pick){
        LinearLayout colors=a.box(false);
        for(int i=0;i<values.length;i++){
            int index=i;
            FrameLayout target=new FrameLayout(a);
            target.setContentDescription(names[i]);
            target.setSelected(selected==i);
            target.setOnClickListener(v->{if(a.ready&&selected!=index)pick.accept(index);});
            a.interactive(target,12);
            ImageView sample=new ImageView(a);
            GradientDrawable chip=a.pill(values[i],18);
            if(selected==i)chip.setStroke(a.dp(2),a.INK);
            sample.setBackground(chip);
            if(selected==i)sample.setImageDrawable(a.icon("check",a.BG));
            int diameter=Math.min(a.dp(36),(width-a.dp(68))/values.length-a.dp(3));
            target.addView(sample,new FrameLayout.LayoutParams(diameter,diameter,Gravity.CENTER));
            colors.addView(target,new LinearLayout.LayoutParams(0,a.dp(48),1));
        }
        add(colors);
    }
    void choice(String label,boolean selected,int swatch,Runnable action){
        LinearLayout row=row(label,null,()->{dialog.dismiss();action.run();});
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
        button.setBackground(a.pill((a.DANGER&0xffffff)|0x16000000,10));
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
                int gap=first?0:a.dp(16);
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
