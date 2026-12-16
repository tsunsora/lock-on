package app.lockon.rustlab;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.*;
import android.view.*;
import android.animation.ValueAnimator;
import org.json.*;

final class Practice {
    private static final int PER_ROW=7;
    final MainActivity a;
    final LinearLayout hand, actions, table;
    final ScrollView scroll;
    boolean fan;
    int shown;
    final TextView status;
    final AlertDialog dialog;
    static void open(MainActivity a){
        a.query("practice","deal",0,initial->new Practice(a,initial));
    }
    private Practice(MainActivity owner,JSONObject initial){
        a=owner;
        LinearLayout root=a.box(true);root.setBackgroundColor(a.BG);
        int pad=a.dp(12);root.setPadding(pad,pad,pad,pad);
        status=a.text("",14,a.SUB,true);status.setGravity(Gravity.CENTER);
        status.setPadding(0,0,0,a.dp(8));root.addView(status,a.F,a.W);
        scroll=new ScrollView(a);
        table=a.box(true);hand=a.box(true);
        table.addView(hand,a.F,a.W);
        scroll.addView(table);
        root.addView(scroll,new LinearLayout.LayoutParams(a.F,0,1));
        actions=a.box(false);root.addView(actions,a.F,a.W);
        dialog=a.alert("Opening hand").setView(root)
            .setNegativeButton("Close",null).create();
        dialog.show();
        dialog.getWindow().setLayout(a.F,a.W);
        render(initial,"deal");
    }
    void action(String title,String command){
        TextView b=a.button(title,v->{
            for(int i=0;i<actions.getChildCount();i++)actions.getChildAt(i).setEnabled(false);
            a.query("practice",command,0,s->render(s,command));
        });
        LinearLayout.LayoutParams space=a.flex();
        if(actions.getChildCount()>0)space.setMarginStart(a.dp(6));
        actions.addView(b,space);
    }
    void render(JSONObject state,String command){
        if(!dialog.isShowing())return;
        JSONArray cards=state.optJSONArray("hand");
        int left=state.optInt("left"), shields=state.optInt("shields");
        status.setText(cards.length()+" in hand   ·   "+shields+" shields   ·   "+left+" in deck");
        actions.removeAllViews();
        // A draw reveals one new card. Keep the earlier rows and their loaded artwork.
        boolean reset=command.equals("deal")||command.equals("mulligan");
        if(reset){
            hand.removeAllViews();
            while(table.getChildCount()>1)table.removeViewAt(1);
            shown=0;
            fan=a.grid&&a.enabled("showArtwork",true);
            scroll.scrollTo(0,0);
        }
        for(int i=shown;i<cards.length();i++){
            JSONObject c=cards.optJSONObject(i);
            if(fan){
                if(i%PER_ROW==0)hand.addView(new Fan(),a.F,a.W);
                Fan row=(Fan)hand.getChildAt(i/PER_ROW);
                row.addCard(c,i%PER_ROW);
                if(!reset)scroll.post(()->scroll.smoothScrollTo(0,row.getTop()));
                continue;
            }
            LinearLayout row=a.box(false);row.setPadding(0,a.dp(4),0,a.dp(4));
            FrameLayout stack=new FrameLayout(a);
            ImageView art=new ImageView(a);
            stack.addView(art,a.dp(64),a.dp(90));
            a.load(art,c.optString("art"),false);
            row.addView(stack,a.dp(64),a.dp(90));
            if(a.motion()&&a.enabled("showArtwork",true)&&!c.optString("art").isEmpty())
                flip(stack,art,Math.min(4,cards.length()-1-i)*35);
            TextView t=a.text(c.optString("name")+"\n"+c.optString("id"),15,a.INK,true);
            t.setPadding(a.dp(12),0,0,0);row.addView(t,a.flex());
            a.interactive(row,12);
            row.setOnClickListener(v->CardInspect.open(a,c,""));
            hand.addView(row,0,new LinearLayout.LayoutParams(a.F,a.W));
        }
        shown=cards.length();
        if(shields>0&&table.getChildCount()==1)showShields(state.optJSONArray("shieldCards"));
        if(shields==0 && left>=6){
            if(!state.optBoolean("redrawn"))action("Redraw","mulligan");
            action("Keep","keep");
        }else if(shields>0 && left>0)action("Draw","draw");
        else if(shields==0)status.append("\nUse at least 11 cards to set shields.");
        action("Deal again","deal");
    }
    // Overlap the faces, keeping a full-width hit area on the last card and
    // an exposed strip on every other one. Start a second row before the strips get too narrow.
    final class Fan extends FrameLayout {
        Fan(){super(Practice.this.a);}
        void addCard(JSONObject card,int slot){
            FrameLayout stack=new FrameLayout(a);
            stack.setContentDescription(card.optString("name"));
            stack.setOnClickListener(v->CardInspect.open(a,card,""));
            stack.setFocusable(true);
            a.interactive(stack,7);
            ImageView face=picture(card);
            stack.addView(face,a.F,a.F);
            if(card.optString("art").isEmpty())stack.addView(label(card),a.F,a.F);
            addView(stack);
            if(a.motion())flip(stack,face,slot*18);
        }
        @Override protected void onMeasure(int w,int h){
            int width=MeasureSpec.getSize(w);
            int card=Math.min(a.dp(154),Math.round(width*.37f));
            int height=Math.round(card*88f/63);
            for(int i=0;i<getChildCount();i++)getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(card,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height,MeasureSpec.EXACTLY));
            setMeasuredDimension(width,height+Math.round(card*.41f));
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            int width=r-l,count=getChildCount();
            for(int i=0;i<count;i++){
                View card=getChildAt(i);
                float from=i-(count-1)*.5f;
                int w=card.getMeasuredWidth(),h=card.getMeasuredHeight();
                float step=Math.min(w*.78f,(width-w*1.28f)/Math.max(1,count-1));
                int x=Math.round((width-w)*.5f+step*from);
                int y=Math.round(w*(.11f+.021f*from*from));
                float angle=from*Math.min(4.5f,20f/count);
                if(card.isLaidOut()&&card.getLeft()!=x&&a.motion()){
                    // Preserve the previous position during a draw, then fan out.
                    card.animate().cancel();
                    card.setTranslationX(card.getX()-x);
                    card.setTranslationY(card.getY()-y);
                    card.animate().translationX(0).translationY(0).rotation(angle).setDuration(140).setInterpolator(a.ease);
                }else card.setRotation(angle);
                card.layout(x,y,x+w,y+h);
            }
        }
    }
    ImageView picture(JSONObject card){
        ImageView art=new ImageView(a);
        art.setBackground(a.pill(a.PANEL,7));
        art.setClipToOutline(true);
        a.load(art,card.optString("art"),true);
        return art;
    }
    TextView label(JSONObject card){
        TextView text=a.text(card.optString("id"),12,a.INK,true);
        text.setGravity(Gravity.CENTER);
        text.setBackground(a.pill(a.PANEL,6));
        return text;
    }
    void showShields(JSONArray cards){
        if(cards==null||cards.length()!=6)return;
        TextView toggle=a.button("Reveal shields",null);
        LinearLayout strip=a.box(false);
        int width=Math.min(a.dp(76),(a.getResources().getDisplayMetrics().widthPixels-a.dp(82))/6);
        strip.setGravity(Gravity.CENTER);
        strip.setPadding(0,a.dp(10),0,a.dp(8));
        table.addView(strip,a.F,a.W);
        LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(a.F,a.W);
        gap.bottomMargin=a.dp(8);
        table.addView(toggle,gap);
        for(int i=0;i<6;i++){
            JSONObject card=cards.optJSONObject(i);
            FrameLayout stack=new FrameLayout(a);
            ImageView back=back();
            stack.addView(back,a.F,a.F);
            stack.setContentDescription("Shield "+(i+1));
            stack.setOnClickListener(v->CardInspect.open(a,card,""));
            stack.setEnabled(false);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(width,Math.round(width*88f/63));
            if(i!=0)lp.setMarginStart(a.dp(4));
            strip.addView(stack,lp);
            if(a.motion())a.arrive(stack,14);
        }
        toggle.setOnClickListener(v->{
            boolean reveal=!strip.getChildAt(0).isEnabled();
            toggle.setText(reveal?"Hide shields":"Reveal shields");
            for(int i=0;i<6;i++){
                JSONObject card=cards.optJSONObject(i);
                FrameLayout stack=(FrameLayout)strip.getChildAt(i);
                stack.setEnabled(reveal);
                stack.setContentDescription(reveal?card.optString("name"):"Shield "+(i+1));
                View showing=reveal?(a.enabled("showArtwork",true)&&!card.optString("art").isEmpty()?picture(card):label(card)):back();
                // Supersede an in-progress flip when the user taps twice.
                View previous=stack.getChildAt(stack.getChildCount()-1);
                stack.removeAllViews();
                stack.setRotationY(0);
                stack.addView(showing,a.F,a.F);
                if(a.motion())turn(stack,showing,previous,i*18);
            }
        });
    }
    ImageView back(){
        Bitmap image=a.cache.get("gundam_card_back");
        if(image==null){
            int id=a.getResources().getIdentifier("gundam_card_back","drawable",a.getPackageName());
            Bitmap stack=BitmapFactory.decodeResource(a.getResources(),id);
            // Match the desktop crop of the top card in the play guide stack.
            image=Bitmap.createBitmap(stack,0,0,stack.getWidth(),424);
            a.cache.put("gundam_card_back",image);
        }
        ImageView back=new ImageView(a);
        back.setBackground(a.pill(a.PANEL,6));
        back.setClipToOutline(true);
        back.setScaleType(ImageView.ScaleType.CENTER_CROP);
        back.setImageBitmap(image);
        return back;
    }
    void flip(FrameLayout stack,ImageView face,int delay){
        turn(stack,face,back(),delay);
    }
    void turn(FrameLayout stack,View face,View back,int delay){
        if(stack.getTag() instanceof ValueAnimator)((ValueAnimator)stack.getTag()).cancel();
        back.setVisibility(View.VISIBLE);
        stack.addView(back,a.F,a.F);
        face.setVisibility(View.INVISIBLE);
        stack.setCameraDistance(a.dp(800));
        ValueAnimator turn=ValueAnimator.ofFloat(0,180);
        turn.setStartDelay(delay);turn.setDuration(190);
        turn.addUpdateListener(anim->{
            float angle=(float)anim.getAnimatedValue();
            if(angle>=90&&back.getParent()!=null){
                stack.removeView(back);face.setVisibility(View.VISIBLE);
            }
            stack.setRotationY(angle>=90?angle-180:angle);
        });
        stack.setTag(turn);
        turn.start();
    }
}
