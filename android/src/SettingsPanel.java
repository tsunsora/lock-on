package app.lockon.rustlab;

import android.app.Dialog;
import android.view.*;
import android.widget.*;

/** A fixed title bar above a scrollable list of settings and their current values. */
final class SettingsPanel {
    private final MainActivity a;
    private final Dialog dialog;
    private final LinearLayout sections;
    private final int width;
    private LinearLayout group;

    SettingsPanel(MainActivity owner,String title){
        a=owner;
        width=Math.min(a.dp(560),a.getResources().getDisplayMetrics().widthPixels-a.dp(24));
        dialog=new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout sheet=a.box(true);
        FrameLayout header=new FrameLayout(a);
        TextView heading=a.text(title,19,a.INK,true);
        heading.setGravity(Gravity.CENTER);
        heading.setPadding(a.dp(52),a.dp(8),a.dp(52),a.dp(8));
        heading.setMinHeight(a.dp(56));
        header.addView(heading,a.F,a.W);
        ImageButton close=new ImageButton(a);
        close.setBackground(null);close.setContentDescription("Close");
        close.setImageDrawable(a.icon("x",a.INK));a.interactive(close,24);
        close.setOnClickListener(v->dialog.dismiss());
        header.addView(close,new FrameLayout.LayoutParams(a.dp(48),a.dp(48),Gravity.END|Gravity.CENTER_VERTICAL));
        sheet.addView(header,a.F,a.W);
        ScrollView scroll=new ScrollView(a);
        sections=a.box(true);
        sections.setPadding(a.dp(14),0,a.dp(14),a.dp(20));
        scroll.addView(sections,a.F,a.W);
        sheet.addView(scroll,a.F,a.W);
        dialog.setContentView(sheet);
        dialog.getWindow().setBackgroundDrawable(a.pill(a.PANEL,22));
        if(!a.motion())dialog.getWindow().setWindowAnimations(0);
    }

    void section(String title){
        if(!title.isEmpty()){
            TextView label=a.text(title,13,a.MINT,true);
            label.setPadding(a.dp(8),sections.getChildCount()==0?0:a.dp(12),a.dp(8),a.dp(6));
            sections.addView(label,a.F,a.W);
        }
        group=a.box(true);
        group.setBackground(a.pill(a.BG,15));
        sections.addView(group,a.F,a.W);
    }

    void item(String label,String value,Runnable action){
        LinearLayout row=a.box(false);
        row.setMinimumHeight(a.dp(48));
        row.setPadding(a.dp(14),a.dp(9),a.dp(14),a.dp(9));
        TextView key=a.text(label,15,a.INK,false);
        row.addView(key,a.flex());
        if(!value.isEmpty()){
            TextView current=a.text(value,14,a.SUB,true);
            current.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            current.setPaddingRelative(a.dp(10),0,0,0);
            current.setMaxWidth(Math.round(width*.41f));
            row.addView(current,a.W,a.W);
        }
        row.setFocusable(true);
        row.setContentDescription(value.isEmpty()?label:label+", "+value);
        row.setOnClickListener(v->{dialog.dismiss();action.run();});
        a.interactive(row,12);
        group.addView(row,a.F,a.W);
    }

    void destructiveAction(String label,Runnable action){
        TextView button=a.button(label,v->{dialog.dismiss();action.run();});
        button.setTextColor(a.DANGER);
        button.setBackground(a.pill((a.DANGER&0xffffff)|0x16000000,15));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.F,a.W);
        lp.topMargin=a.dp(16);
        sections.addView(button,lp);
    }

    void show(){
        dialog.show();
        dialog.getWindow().setLayout(width,a.W);
    }
}
