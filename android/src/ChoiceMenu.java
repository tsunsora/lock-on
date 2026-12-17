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

    static void actions(MainActivity a,String title,String note,String[] labels,String[] icons,IntConsumer invoke){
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
        ScrollView scroll=new ScrollView(a);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setScrollBarSize(a.dp(3));
        LinearLayout rows=a.box(true);
        if(note!=null){
            TextView detail=a.text(note,14,a.SUB,false);
            detail.setPadding(pad,0,pad,pad);
            rows.addView(detail,a.F,a.W);
        }
        for(int i=0;i<labels.length;i++){
            int id=i;
            TextView row=a.text(labels[i],15,a.INK,false);
            row.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
            row.setCompoundDrawablesRelative(a.inlineIcon(icons==null?"folder":icons[i],a.MINT),null,null,null);
            row.setCompoundDrawablePadding(a.dp(14));
            row.setPadding(a.dp(16),pad,a.dp(16),pad);
            row.setMinimumHeight(a.dp(52));
            row.setBackground(SettingsPanel.surface(a,a.BG,i==0,i==labels.length-1));
            row.setClipToOutline(true);row.setFocusable(true);
            row.setOnClickListener(v->{dialog.dismiss();if(a.ready)invoke.accept(id);});
            a.interactive(row,5);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.F,a.W);
            lp.topMargin=a.dp(i==0?4:3);
            rows.addView(row,lp);
        }
        scroll.addView(rows,a.F,a.W);
        surface.addView(scroll,new LinearLayout.LayoutParams(a.F,a.W,1));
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
        scroll=new ScrollView(a);
        scroll.setScrollBarSize(a.dp(3));
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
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
            row.setBackground(a.pill(a.BLUE,16));
            check.setImageDrawable(a.icon("check",a.MINT));
        }
        a.interactive(row,16);list.addView(row,a.F,a.W);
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
        a.preparePopup(dialog);
        WindowManager.LayoutParams params=window.getAttributes();
        params.width=width;params.height=height;
        params.x=Math.max(gap,Math.min(x,bounds.width()-width-gap));params.y=y;
        window.setAttributes(params);
        dialog.show();
        if(current!=null)scroll.post(()->{
            if(!dialog.isShowing())return;
            if(!scroll.isInTouchMode())current.requestFocus();
            scroll.scrollTo(0,current.getTop()-(scroll.getHeight()-current.getHeight())/2);
        });
    }
}
