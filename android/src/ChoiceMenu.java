package app.lockon.rustlab;

import android.app.Dialog;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.util.function.IntConsumer;

/** Anchored selectors and scrollable Settings action menus. */
final class ChoiceMenu {
    private final MainActivity a;
    private final View anchor;
    private final Dialog dialog;
    private final ScrollView scroll;
    private final LinearLayout list;
    private View current;

    static final class Action {
        final String label,icon,detail;
        final Runnable invoke;
        Action(String label,String icon,String detail,Runnable invoke){
            this.label=label;this.icon=icon;this.detail=detail;this.invoke=invoke;
        }
    }
    static void actions(MainActivity a,String title,String note,String[] labels,String[] icons,IntConsumer invoke){
        Action[] items=new Action[labels.length];
        for(int i=0;i<labels.length;i++){
            int id=i;
            items[i]=new Action(labels[i],icons==null?"folder":icons[i],null,()->invoke.accept(id));
        }
        actions(a,title,note,items);
    }
    static void actions(MainActivity a,String title,String note,Action... items){
        Dialog dialog=new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(title);
        dialog.setCanceledOnTouchOutside(true);
        LinearLayout surface=a.box(true);
        int pad=a.dp(12);
        surface.setPadding(pad,pad,pad,pad);
        LinearLayout header=a.box(false);
        TextView heading=a.heading(title,20);
        heading.setPaddingRelative(pad,0,0,0);
        if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        header.addView(heading,a.flex());
        header.addView(a.closeButton(dialog,false),a.dp(48),a.dp(48));
        surface.addView(header,a.F,a.W);
        ScrollView scroll=new MobileScroll.Panel(a);
        LinearLayout rows=a.box(true);
        if(note!=null){
            TextView detail=a.text(note,14,a.SUB,false);
            detail.setPadding(pad,0,pad,pad);
            rows.addView(detail,a.F,a.W);
        }
        for(int i=0;i<items.length;i++){
            Action item=items[i];
            LinearLayout row=a.box(false);
            ImageView icon=new ImageView(a);
            icon.setImageDrawable(a.inlineIcon(item.icon,a.MINT));
            row.addView(icon,a.W,a.W);
            LinearLayout caption=a.box(true);
            caption.setPaddingRelative(a.dp(14),0,0,0);
            TextView label=a.text(item.label,15,a.INK,false);
            label.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            caption.addView(label,a.F,a.W);
            if(item.detail!=null){
                TextView detail=a.text(item.detail,13,a.SUB,false);
                detail.setPadding(0,a.dp(4),0,0);
                caption.addView(detail,a.F,a.W);
            }
            row.addView(caption,a.flex());
            row.setContentDescription(item.detail==null?item.label:item.label+", "+item.detail);
            row.setPadding(a.dp(16),pad,a.dp(16),pad);
            row.setMinimumHeight(a.dp(52));
            row.setBackground(SettingsPanel.surface(a,a.BG,i==0,i==items.length-1));
            row.setClipToOutline(true);row.setFocusable(true);
            row.setOnClickListener(v->{dialog.dismiss();if(a.ready)item.invoke.run();});
            a.interactive(row,5);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.F,a.W);
            lp.topMargin=a.dp(8);
            rows.addView(row,lp);
        }
        scroll.addView(rows,a.F,a.W);
        MobileScroll.addInGutter(surface,scroll,a.W);
        dialog.setContentView(surface);
        Window window=dialog.getWindow();
        window.setBackgroundDrawable(a.pill(a.PANEL,28));
        dialog.create();
        window.setLayout(Math.min(a.dp(400),a.getWindow().getDecorView().getWidth()-a.dp(32)),a.W);
        window.setDimAmount(.44f);
        a.preparePopup(dialog);
        dialog.show();
    }

    ChoiceMenu(MainActivity owner,View anchor,String title){
        a=owner;this.anchor=anchor;
        dialog=new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(true);
        scroll=new MobileScroll.Panel(a);
        list=a.box(true);
        int pad=a.dp(8);
        list.setPadding(pad,pad,pad,pad);
        scroll.addView(list,a.F,a.W);
        dialog.setContentView(scroll);
        if(Build.VERSION.SDK_INT>=28)scroll.setAccessibilityPaneTitle(title);
        dialog.setTitle(title);
    }
    void choice(String label,boolean selected,int color,Runnable action){
        LinearLayout row=a.box(false);
        row.setPaddingRelative(a.dp(14),a.dp(10),a.dp(14),a.dp(10));
        row.setMinimumHeight(a.dp(52));row.setFocusable(true);
        row.setContentDescription(label);row.setSelected(selected);
        row.setOnClickListener(v->{dialog.dismiss();if(a.ready)action.run();});
        if(color!=0){
            View swatch=new View(a);
            GradientDrawable fill=a.pill(color,12);
            fill.setStroke(1,(a.INK&0xffffff)|0x33000000);swatch.setBackground(fill);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(22),a.dp(22));
            lp.setMarginEnd(a.dp(14));row.addView(swatch,lp);
        }
        TextView text=a.text(label,15,selected?a.MINT:a.INK,false);
        text.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        row.addView(text,a.flex());
        ImageView check=new ImageView(a);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(22),a.dp(22));
        lp.setMarginStart(a.dp(10));row.addView(check,lp);
        if(selected){
            current=row;
            row.setBackground(a.pill(a.SELECTED,16));
            check.setImageDrawable(a.icon("check",a.MINT));
        }
        a.interactive(row,16);EditorPages.add(list,row,8);
    }
    void show(){
        if(!anchor.isAttachedToWindow())return;
        Rect bounds=new Rect();anchor.getWindowVisibleDisplayFrame(bounds);
        int[] at=new int[2];anchor.getLocationOnScreen(at);
        int gap=a.dp(12);
        int width=Math.min(bounds.width()-2*gap,a.dp(264));
        int limit=Math.min(bounds.height()-2*gap,a.dp(480));
        if(width<=0||limit<=0)return;
        list.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        int height=Math.min(limit,list.getMeasuredHeight());
        int x=at[0]-bounds.left+(anchor.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?0:anchor.getWidth()-width);
        int below=at[1]-bounds.top+anchor.getHeight()+a.dp(4);
        int above=at[1]-bounds.top-height-a.dp(4);
        int y=below+height<=bounds.height()-gap?below:above>=gap?above:
            Math.max(gap,Math.min(below,bounds.height()-height-gap));
        Window window=dialog.getWindow();
        window.setBackgroundDrawable(a.pill(a.PANEL,24));
        window.setGravity(Gravity.TOP|Gravity.LEFT);
        window.setDimAmount(.26f);
        dialog.create();
        a.trackPopup(dialog);
        window.setWindowAnimations(0);
        WindowManager.LayoutParams params=window.getAttributes();
        params.width=width;params.height=height;
        params.x=Math.max(gap,Math.min(x,bounds.width()-width-gap));params.y=y;
        window.setAttributes(params);
        dialog.show();
        if(a.motion()){
            // A short menu can open on either side of its trigger. Grow the
            // surface from the nearest point, including when edge-clamped.
            View surface=window.getDecorView();
            int centerX=at[0]-bounds.left+anchor.getWidth()/2;
            int centerY=at[1]-bounds.top+anchor.getHeight()/2;
            surface.setPivotX(Math.max(0,Math.min(width,centerX-params.x)));
            surface.setPivotY(Math.max(0,Math.min(height,centerY-params.y)));
            surface.setAlpha(0);surface.setScaleX(.95f);surface.setScaleY(.95f);
            surface.animate().alpha(1).scaleX(1).scaleY(1).setDuration(165).setInterpolator(a.ease);
        }
        if(current!=null)scroll.post(()->{
            if(!dialog.isShowing())return;
            if(!scroll.isInTouchMode())current.requestFocus();
            scroll.scrollTo(0,current.getTop()-(scroll.getHeight()-current.getHeight())/2);
        });
    }
}
