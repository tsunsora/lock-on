package app.lockon.rustlab;

import android.widget.*;
import android.view.*;
import android.animation.ValueAnimator;
import org.json.*;

final class Practice {
    private static final int PER_ROW=5;
    final MainActivity a;
    final boolean compact;
    int visibleHeight;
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
            ScrollView scroll=new MobileScroll.Panel(a);scroll.setFillViewport(true);
            scroll.addView(empty,a.F,a.W);return scroll;
        }
        return new Practice(a).root;
    }
    private Practice(MainActivity owner){
        a=owner;
        compact=a.shortLandscape();
        root=a.box(!compact);
        int pad=a.dp(compact?8:16);root.setPadding(pad,a.dp(8),pad,a.dp(compact?8:24));
        LinearLayout header=a.box(false);
        title=a.heading("Opening hand",compact?16:20);
        counts=a.text("",13,a.SUB,false);
        counts.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        TextView restart=a.button("Restart",v->run("deal"));
        restart.setCompoundDrawablesRelative(a.inlineIcon("undo",a.MINT),null,null,null);
        restart.setCompoundDrawablePadding(a.dp(6));
        actions=a.box(compact);
        LinearLayout play=compact?EditorPages.column(a):root;
        if(compact){
            root.addView(play,new LinearLayout.LayoutParams(0,a.F,1));
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.addView(title,a.flex());
            EditorPages.addSpaced(header,counts);
            LinearLayout controls=EditorPages.column(a);
            EditorPages.add(controls,actions,0);EditorPages.add(controls,restart,6);
            ScrollView rail=new MobileScroll.Panel(a);
            rail.addView(controls);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(140),a.F);
            lp.setMarginStart(a.dp(8));root.addView(rail,lp);
        }else{
            LinearLayout state=EditorPages.column(a);
            state.addView(title,a.F,a.W);
            EditorPages.add(state,counts,3);
            header.addView(state,a.flex());
            EditorPages.addSpaced(header,restart);
        }
        play.addView(header,a.F,a.W);
        scroll=new MobileScroll.Panel(a){
            @Override protected void onMeasure(int w,int h){
                visibleHeight=MeasureSpec.getSize(h);
                super.onMeasure(w,h);
            }
        };
        LinearLayout table=EditorPages.column(a);hand=EditorPages.column(a);
        table.setPadding(0,a.dp(compact?0:12),0,0);
        table.addView(hand,a.F,a.W);
        shieldsArea=EditorPages.column(a);
        shieldsArea.setPadding(0,a.dp(6),0,a.dp(12));
        EditorPages.add(table,shieldsArea,8);
        status=a.text("",14,a.SUB,false);
        status.setLineSpacing(a.dp(2),1);status.setGravity(Gravity.CENTER);
        EditorPages.add(table,status,14);
        scroll.addView(table);
        MobileScroll.addInGutter(play,scroll,0);
        if(!compact)EditorPages.add(root,actions,12);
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
        if(compact)EditorPages.add(actions,b,6);else EditorPages.split(actions,b,8);
    }
    void render(JSONObject state,String command){
        JSONArray cards=state.optJSONArray("hand");
        int left=state.optInt("left"), shields=state.optInt("shields");
        boolean redrawn=state.optBoolean("redrawn");
        boolean animate=!command.equals("resume")&&a.motion();
        String heading=shields>0?"Turn "+(state.optInt("draws")+1):redrawn?"New hand":"Opening hand";
        if(animate&&shown>0&&!heading.contentEquals(title.getText()))a.roll(title,1);
        title.setText(heading);
        counts.setText(cards.length()+" in hand   ·   "+left+" in deck");
        status.setVisibility(shields>0?View.GONE:View.VISIBLE);
        status.setText(redrawn?"Mulligan used. Keep this hand to set your shields.":
            "Mulligan once to put this hand on the bottom and draw five more.");
        // A draw reveals one new card. Keep the earlier rows and their loaded artwork.
        boolean reset=command.equals("deal")||command.equals("mulligan")||command.equals("resume");
        if(reset){
            // Let the outgoing hand slip under the new deal before its first face turns up.
            if(animate&&command.equals("mulligan")&&fan){
                View old=hand.getChildAt(0);
                hand.startViewTransition(old);
                old.animate().translationY(a.dp(12)).alpha(0).setDuration(90).setInterpolator(a.ease)
                    .withEndAction(()->hand.endViewTransition(old));
            }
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
                row.addCard(c,animate,reset?i:0);
                row.revealDraw=!reset;
                continue;
            }
            LinearLayout row=a.box(false);
            row.addView(back(),a.dp(42),a.dp(59));
            TextView t=a.text(c.optString("name")+"\n"+c.optString("id"),15,a.INK,true);
            t.setPadding(a.dp(12),0,0,0);row.addView(t,a.flex());
            a.interactive(row,12);
            row.setOnClickListener(v->CardInspect.open(a,c,""));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.F,a.W);
            if(hand.getChildCount()>0)lp.bottomMargin=a.dp(8);
            hand.addView(row,0,lp);
            if(animate)settle(row,reset?cards.length()-1-i:0);
            if(!reset&&scroll.getScrollY()!=0){
                if(animate)scroll.smoothScrollTo(0,0);else scroll.scrollTo(0,0);
            }
        }
        shown=cards.length();
        if(reset||command.equals("keep"))showShields(state.optJSONArray("shieldCards"),animate&&command.equals("keep"));
        // Keep the same focused Draw button while cards remain.
        if(command.equals("draw")&&left>0)return;
        actions.removeAllViews();
        if(shields==0){
            if(!redrawn)action("Mulligan","mulligan");
            action("Keep hand","keep");
        }else if(left>0)action("Draw card","draw");
        else {
            TextView empty=a.button("Deck empty",null);empty.setTextColor(a.SUB);empty.setEnabled(false);
            if(compact)EditorPages.add(actions,empty,0);else EditorPages.split(actions,empty,0);
        }
    }
    // Only newly placed shields and newly dealt text rows settle into their slots.
    private void settle(View view,int index){
        view.setAlpha(.35f);view.setTranslationY(-a.dp(8));
        view.animate().alpha(1).translationY(0).setStartDelay(index*18L).setDuration(140).setInterpolator(a.ease);
    }
    // Overlap the faces, keeping a full-width hit area on the last card and
    // an exposed strip on every other one. Start a second row before the strips get too narrow.
    final class Fan extends FrameLayout {
        boolean revealDraw;
        Fan(){super(Practice.this.a);}
        void addCard(JSONObject card,boolean animate,int slot){
            FrameLayout stack=new FrameLayout(a);
            stack.setContentDescription(card.optString("name"));
            stack.setOnClickListener(v->CardInspect.open(a,card,""));
            stack.setFocusable(true);
            a.interactive(stack,7);
            ImageView face=picture(card);
            stack.addView(face,a.F,a.F);
            if(card.optString("art").isEmpty())stack.addView(label(card),a.F,a.F);
            addView(stack);
            if(animate)turn(stack,face,back(),slot*18);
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
            // Budget the full rotated fan, including the raised middle card and both ends.
            if(visibleHeight>0)card=Math.min(card,Math.max(a.dp(64),(int)(visibleHeight/(88f/63+.41f))));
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
            if(revealDraw){
                revealDraw=false;
                // Scroll only far enough to expose the draw. A second row
                // often fits without moving the cards already in view.
                int top=hand.getTop()+t,bottom=hand.getTop()+b;
                int y=Math.min(top,Math.max(scroll.getScrollY(),bottom-scroll.getHeight()));
                if(y!=scroll.getScrollY()){
                    if(a.motion())scroll.smoothScrollTo(0,y);else scroll.scrollTo(0,y);
                }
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
    void showShields(JSONArray cards,boolean placing){
        shieldsArea.removeAllViews();
        boolean placed=cards!=null&&cards.length()==6;
        int bursts=0;
        if(placed)for(int i=0;i<6;i++)if(cards.optJSONObject(i).optBoolean("burst"))bursts++;
        int burstCount=bursts;
        LinearLayout header=a.box(false);
        TextView readout=a.heading("Shields   6",16);
        readout.setMinHeight(a.dp(38));header.addView(readout,a.flex());
        TextView toggle=a.button("Reveal",null);toggle.setBackground(a.pill(a.PANEL,12));
        EditorPages.addSpaced(header,placed?toggle:a.text("Set when you keep",13,a.SUB,false));
        shieldsArea.addView(header,a.F,a.W);
        // Wrap to two rows when the pane cannot fit six tappable shields.
        // Keep the same six children in draw order across resizes and flips.
        FrameLayout strip=new FrameLayout(a){
            @Override protected void onMeasure(int w,int h){
                int pane=MeasureSpec.getSize(w),gap=a.dp(8);
                // Before Keep these are non-interactive placeholders. Keep the
                // mulligan explanation in view until there are cards to inspect.
                int columns=(!placed||pane>=6*a.dp(48)+5*gap)?6:3;
                int width=Math.max(1,Math.min(a.dp(columns==6?76:50),(pane-(columns-1)*gap)/columns));
                int height=Math.round(width*88f/63);
                int start=(pane-columns*width-(columns-1)*gap)/2;
                for(int i=0;i<getChildCount();i++){
                    FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)getChildAt(i).getLayoutParams();
                    lp.width=width;lp.height=height;
                    lp.leftMargin=start+(i%columns)*(width+gap);
                    lp.topMargin=(i/columns)*(height+gap);
                }
                super.onMeasure(w,h);
            }
        };
        EditorPages.add(shieldsArea,strip,8);
        for(int i=0;i<6;i++){
            JSONObject card=placed?cards.optJSONObject(i):null;
            FrameLayout stack=new FrameLayout(a);
            ImageView back=back();
            stack.addView(back,a.F,a.F);
            stack.setContentDescription("Shield "+(i+1));
            if(placed)stack.setOnClickListener(v->CardInspect.open(a,card,""));
            stack.setEnabled(false);
            strip.addView(stack);
            if(placing)settle(stack,i);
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
                // A second tap before halfway still shows the requested side.
                // Settle it in place instead of turning a back into another back.
                stack.animate().cancel();
                stack.setAlpha(1);stack.setTranslationY(0);
                if(stack.getTag() instanceof ValueAnimator)((ValueAnimator)stack.getTag()).cancel();
                if(stack.getChildCount()==2){
                    stack.removeViewAt(0);
                    if(a.motion())stack.animate().rotationY(0).setStartDelay(0).setDuration(90).setInterpolator(a.ease);
                    else stack.setRotationY(0);
                    continue;
                }
                View showing=reveal?(fan&&!card.optString("art").isEmpty()?picture(card):label(card)):back();
                View previous=stack.getChildAt(0);
                stack.removeAllViews();
                stack.addView(showing,a.F,a.F);
                if(a.motion())turn(stack,showing,previous,i*18);
                else stack.setRotationY(0);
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
    void turn(FrameLayout stack,View face,View back,int delay){
        back.setVisibility(View.VISIBLE);
        stack.addView(back,a.F,a.F);
        face.setVisibility(View.INVISIBLE);
        stack.setCameraDistance(a.dp(800));
        float from=stack.getRotationY(),to=from<0?-180:180;
        ValueAnimator turn=ValueAnimator.ofFloat(from,to);
        turn.setStartDelay(from==0?delay:0);
        turn.setDuration(Math.round(190*Math.abs(to-from)/180));
        turn.addUpdateListener(anim->{
            float angle=(float)anim.getAnimatedValue();
            boolean flipped=Math.abs(angle)>=90;
            if(flipped&&back.getParent()!=null){
                stack.removeView(back);face.setVisibility(View.VISIBLE);
            }
            stack.setRotationY(flipped?angle-to:angle);
        });
        turn.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator animation){stack.setTag(null);}
        });
        stack.setTag(turn);
        turn.start();
    }
}
