package app.lockon.rustlab;

import android.widget.*;
import android.view.*;
import android.animation.ValueAnimator;
import org.json.*;

final class Practice {
    private static final int PER_ROW=5;
    final MainActivity a;
    final LinearLayout hand, actions;
    final ScrollView scroll;
    boolean fan;
    int shown;
    final LinearLayout root;
    final TextView title,status,counts;
    final LinearLayout shieldsArea;
    boolean busy;
    static View page(MainActivity a){
        if(a.total<11){
            LinearLayout empty=EditorPages.column(a);empty.setGravity(Gravity.CENTER);
            int needed=11-a.total;
            empty.addView(EditorPages.empty(a,"Test an opening hand",
                "Add "+needed+" more main-deck "+(needed==1?"card":"cards")+" to draw five and set six shields."),a.F,a.W);
            ScrollView scroll=new ScrollView(a);scroll.setFillViewport(true);
            scroll.addView(empty,a.F,a.W);return scroll;
        }
        return new Practice(a).root;
    }
    private Practice(MainActivity owner){
        a=owner;
        root=EditorPages.column(a);
        int pad=a.dp(16);root.setPadding(pad,a.dp(8),pad,a.dp(10));
        LinearLayout header=a.box(false);
        title=a.heading("Opening hand",20);
        counts=a.text("",13,a.SUB,false);
        counts.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout state=EditorPages.column(a);
        state.addView(title,a.F,a.W);
        EditorPages.add(state,counts,3);
        header.addView(state,a.flex());
        TextView restart=a.button("Restart",v->run("deal"));
        restart.setCompoundDrawablesRelative(a.inlineIcon("undo",a.MINT),null,null,null);
        restart.setCompoundDrawablePadding(a.dp(6));
        header.addView(restart);
        root.addView(header,a.F,a.W);
        scroll=new ScrollView(a);
        LinearLayout table=EditorPages.column(a);hand=EditorPages.column(a);
        table.setPadding(0,a.dp(12),0,a.dp(12));
        table.addView(hand,a.F,a.W);
        shieldsArea=EditorPages.column(a);
        shieldsArea.setBackground(a.pill(a.PANEL,16));
        shieldsArea.setPadding(a.dp(10),a.dp(6),a.dp(10),a.dp(12));
        EditorPages.add(table,shieldsArea,8);
        status=a.text("",14,a.SUB,false);
        status.setLineSpacing(a.dp(2),1);status.setGravity(Gravity.CENTER);
        EditorPages.add(table,status,14);
        scroll.addView(table);
        root.addView(scroll,new LinearLayout.LayoutParams(a.F,0,1));
        actions=a.box(false);root.addView(actions,a.F,a.W);
        run("resume");
    }
    void run(String command){
        if(busy||!a.ready)return;
        busy=true;
        a.query("practice",command,0,s->{
            busy=false;
            if(!root.isAttachedToWindow())return;
            if(command.equals("resume")&&s.optJSONArray("hand").length()==0)run("deal");
            else render(s,command);
        },error->{
            busy=false;
            if(root.isAttachedToWindow()){status.setVisibility(View.VISIBLE);status.setText(error);}
        });
    }
    void action(String title,String command){
        View.OnClickListener tap=v->run(command);
        TextView b=command.equals("mulligan")?a.button(title,tap):a.primary(title,tap);
        EditorPages.split(actions,b,8);
    }
    void render(JSONObject state,String command){
        JSONArray cards=state.optJSONArray("hand");
        int left=state.optInt("left"), shields=state.optInt("shields");
        boolean redrawn=state.optBoolean("redrawn");
        title.setText(shields>0?"Turn "+(state.optInt("draws")+1):redrawn?"New hand":"Opening hand");
        counts.setText(cards.length()+" in hand   ·   "+left+" in deck");
        status.setVisibility(shields>0?View.GONE:View.VISIBLE);
        status.setText(redrawn?"Mulligan used. Keep this hand to set your shields.":
            "You can mulligan once. Put these five cards on the bottom and draw five more.");
        actions.removeAllViews();
        // A draw reveals one new card. Keep the earlier rows and their loaded artwork.
        boolean reset=command.equals("deal")||command.equals("mulligan")||command.equals("resume");
        if(reset){
            hand.removeAllViews();
            shown=0;
            fan=a.enabled("showArtwork",true);
            scroll.scrollTo(0,0);
        }
        for(int i=shown;i<cards.length();i++){
            JSONObject c=cards.optJSONObject(i);
            if(fan){
                if(i%PER_ROW==0)hand.addView(new Fan(),a.F,a.W);
                Fan row=(Fan)hand.getChildAt(i/PER_ROW);
                row.addCard(c,i%PER_ROW);
                if(!reset)scroll.post(()->{
                    int top=hand.getTop()+row.getTop();
                    if(a.motion())scroll.smoothScrollTo(0,top);else scroll.scrollTo(0,top);
                });
                continue;
            }
            LinearLayout row=a.box(false);row.setPadding(0,a.dp(4),0,a.dp(4));
            row.addView(back(),a.dp(42),a.dp(59));
            TextView t=a.text(c.optString("name")+"\n"+c.optString("id"),15,a.INK,true);
            t.setPadding(a.dp(12),0,0,0);row.addView(t,a.flex());
            a.interactive(row,12);
            row.setOnClickListener(v->CardInspect.open(a,c,""));
            hand.addView(row,0,new LinearLayout.LayoutParams(a.F,a.W));
        }
        shown=cards.length();
        if(reset||command.equals("keep"))showShields(state.optJSONArray("shieldCards"));
        if(shields==0){
            if(!redrawn)action("Mulligan","mulligan");
            action("Keep hand","keep");
        }else if(left>0)action("Draw card","draw");
        else {
            TextView empty=a.button("Deck empty",null);empty.setTextColor(a.SUB);empty.setEnabled(false);
            EditorPages.split(actions,empty,0);
        }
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
            stack.setOnTouchListener((v,event)->{
                int action=event.getActionMasked();
                if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_UP){
                    boolean lift=action==MotionEvent.ACTION_DOWN;
                    v.setTranslationZ(lift?a.dp(8):0);
                    if(a.motion())v.animate().translationY(lift?-v.getHeight()*.08f:0).setDuration(100).setInterpolator(a.ease);
                }
                return false;
            });
        }
        @Override protected void onMeasure(int w,int h){
            int width=MeasureSpec.getSize(w);
            int card=Math.min(a.dp(170),Math.round(width*.34f));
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
                float step=Math.min(w*.78f,(width-w*1.2f)/Math.max(1,count-1));
                int x=Math.round((width-w)*.5f+step*from);
                int y=Math.round(w*(.15f+.021f*from*from));
                float angle=from*3.5f;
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
        shieldsArea.removeAllViews();
        boolean placed=cards!=null&&cards.length()==6;
        int bursts=0;
        if(placed)for(int i=0;i<6;i++)if(cards.optJSONObject(i).optBoolean("burst"))bursts++;
        int burstCount=bursts;
        LinearLayout header=a.box(false);
        TextView readout=a.heading("Shields   6",16);
        readout.setMinHeight(a.dp(38));header.addView(readout,a.flex());
        TextView toggle=a.button("Reveal",null);toggle.setBackground(null);
        if(placed)header.addView(toggle);
        else header.addView(a.text("Set when you keep",13,a.SUB,false));
        shieldsArea.addView(header,a.F,a.W);
        // Size from this pane during measurement, including split-screen and rotation.
        LinearLayout strip=new LinearLayout(a){
            @Override protected void onMeasure(int w,int h){
                int width=Math.max(1,Math.min(a.dp(76),(MeasureSpec.getSize(w)-a.dp(4)*5)/6));
                for(int i=0;i<getChildCount();i++){
                    ViewGroup.LayoutParams lp=getChildAt(i).getLayoutParams();
                    lp.width=width;lp.height=Math.round(width*88f/63);
                }
                super.onMeasure(w,h);
            }
        };
        strip.setGravity(Gravity.CENTER);
        strip.setPadding(0,a.dp(4),0,0);
        shieldsArea.addView(strip,a.F,a.W);
        for(int i=0;i<6;i++){
            JSONObject card=placed?cards.optJSONObject(i):null;
            FrameLayout stack=new FrameLayout(a);
            ImageView back=back();
            stack.addView(back,a.F,a.F);
            stack.setContentDescription("Shield "+(i+1));
            if(placed)stack.setOnClickListener(v->CardInspect.open(a,card,""));
            stack.setEnabled(false);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,0);
            if(i!=0)lp.setMarginStart(a.dp(4));
            strip.addView(stack,lp);
            if(a.motion())a.arrive(stack,14);
        }
        if(!placed)return;
        toggle.setOnClickListener(v->{
            boolean reveal=!strip.getChildAt(0).isEnabled();
            toggle.setText(reveal?"Hide":"Reveal");
            readout.setText(reveal?"Shields   6   ·   Burst "+burstCount:"Shields   6");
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
        ImageView back=new ImageView(a);
        back.setBackground(a.pill(a.PANEL,6));
        back.setClipToOutline(true);
        back.setScaleType(ImageView.ScaleType.CENTER_CROP);
        back.setImageBitmap(a.cardBack);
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
