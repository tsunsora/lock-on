package app.lockon.rustlab;

import android.app.AlertDialog;
import android.widget.*;
import org.json.*;

final class Practice {
    final MainActivity a;
    final LinearLayout hand, actions;
    final TextView status;
    final AlertDialog dialog;
    static void open(MainActivity a){
        a.query("practice","deal",0,initial->new Practice(a,initial));
    }
    private Practice(MainActivity owner,JSONObject initial){
        a=owner;
        LinearLayout root=a.box(true);root.setBackgroundColor(a.BG);
        int pad=a.dp(12);root.setPadding(pad,pad,pad,pad);
        status=a.text("",14,a.SUB,true);root.addView(status);
        ScrollView scroll=new ScrollView(a);hand=a.box(true);scroll.addView(hand);
        root.addView(scroll,new LinearLayout.LayoutParams(a.F,0,1));
        actions=a.box(false);root.addView(actions,a.F,a.W);
        dialog=new AlertDialog.Builder(a).setTitle("Opening hand").setView(root)
            .setNegativeButton("Close",null).create();
        dialog.show();
        dialog.getWindow().setLayout(a.F,(int)(a.getResources().getDisplayMetrics().heightPixels*.88));
        render(initial);
    }
    void action(String title,String command){
        TextView b=a.button(title,v->{
            for(int i=0;i<actions.getChildCount();i++)actions.getChildAt(i).setEnabled(false);
            a.query("practice",command,0,this::render);
        });
        actions.addView(b,a.flex());
    }
    void render(JSONObject state){
        if(!dialog.isShowing())return;
        JSONArray cards=state.optJSONArray("hand");
        int left=state.optInt("left"), shields=state.optInt("shields");
        status.setText(cards.length()+" in hand   ·   "+shields+" shields   ·   "+left+" in deck");
        hand.removeAllViews();actions.removeAllViews();
        for(int i=cards.length()-1;i>=0;i--){
            JSONObject c=cards.optJSONObject(i);
            LinearLayout row=a.box(false);row.setPadding(0,a.dp(4),0,a.dp(4));
            ImageView art=new ImageView(a);a.load(art,c.optString("art"),false);
            row.addView(art,a.dp(64),a.dp(90));
            TextView t=a.text(c.optString("name")+"\n"+c.optString("id"),15,a.INK,true);
            t.setPadding(a.dp(12),0,0,0);row.addView(t,a.flex());
            row.setOnClickListener(v->{
                ImageView large=new ImageView(a);large.setAdjustViewBounds(true);
                a.load(large,c.optString("art"),true);
                new AlertDialog.Builder(a).setTitle(c.optString("name")).setView(large).setPositiveButton("Done",null).show();
            });
            hand.addView(row,a.F,a.W);
        }
        if(shields==0 && left>=6){
            if(!state.optBoolean("redrawn"))action("Redraw","mulligan");
            action("Keep","keep");
        }else if(shields>0 && left>0)action("Draw","draw");
        else if(shields==0)status.append("\nUse at least 11 cards to set shields.");
        action("Deal again","deal");
    }
}
