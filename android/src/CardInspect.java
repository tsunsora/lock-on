package app.lockon.rustlab;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.Locale;
import org.json.JSONObject;

/** The hit target stays flat while the image and its rim turn together. */
final class CardInspect extends FrameLayout {
    private static final float MAX_TILT=14f, CAMERA_DISTANCE=14f;
    private static final float OMEGA=26f;
    private final MainActivity owner;
    private final ImageView face;
    private final Axis xAxis=new Axis(), yAxis=new Axis();
    private long previous;
    private boolean ticking;

    static void open(MainActivity a,JSONObject card,String color){
        if(a.isFinishing()||a.isDestroyed())return;
        String name=card.optString("name");
        if(card.optString("art").isEmpty()||!a.enabled("showArtwork",true)){
            a.show(name,card.optString("id"));
            return;
        }
        Dialog dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar);
        Window window=dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setWindowAnimations(0);
        window.setDimAmount(0);
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);
        FrameLayout stage=new FrameLayout(a);
        stage.setBackgroundColor(0xd6000000);
        stage.setOnClickListener(v->dialog.dismiss());
        LinearLayout column=a.box(true);
        column.setGravity(Gravity.CENTER);
        column.setClipChildren(false);column.setClipToPadding(false);
        CardInspect cardView=new CardInspect(a,card,color);
        column.addView(cardView,a.F,a.W);
        TextView caption=a.text(name,17,0xe6ffffff,true);
        caption.setMaxLines(2);caption.setEllipsize(TextUtils.TruncateAt.END);
        caption.setPadding(a.dp(24),a.dp(4),a.dp(24),0);
        caption.setGravity(Gravity.CENTER_HORIZONTAL|Gravity.TOP);
        column.addView(caption,a.F,a.dp(56));
        column.setPadding(0,a.dp(12),0,a.dp(12));
        stage.addView(column,a.F,a.F);
        ImageButton close=new ImageButton(a);
        close.setContentDescription("Close");
        close.setImageDrawable(a.icon("x",Color.WHITE));
        close.setBackground(a.pill(0x94000000,24));
        a.interactive(close,24);
        close.setOnClickListener(v->dialog.dismiss());
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(a.dp(48),a.dp(48),Gravity.TOP|Gravity.END);
        lp.topMargin=a.dp(12);lp.setMarginEnd(a.dp(12));stage.addView(close,lp);
        stage.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        dialog.setContentView(stage);
        dialog.show();
        window.setLayout(a.F,a.F);
        if(a.motion()){
            stage.setAlpha(0);stage.animate().alpha(1).setDuration(190).setInterpolator(a.ease);
            cardView.face.setScaleX(.94f);cardView.face.setScaleY(.94f);
            cardView.face.animate().scaleX(1).scaleY(1).setDuration(190).setInterpolator(a.ease);
        }
    }

    private CardInspect(MainActivity a,JSONObject card,String color){
        super(a);owner=a;
        setClipChildren(false);
        face=new ImageView(a);
        face.setContentDescription(card.optString("name"));
        face.setScaleType(ImageView.ScaleType.FIT_CENTER);
        face.setBackground(a.pill(a.PANEL,12));face.setClipToOutline(true);
        GradientDrawable rim=a.pill(Color.TRANSPARENT,12);
        rim.setStroke(a.dp(2),edge(color));face.setForeground(rim);
        face.setElevation(a.dp(16));
        android.util.DisplayMetrics metrics=getResources().getDisplayMetrics();
        face.setCameraDistance(CAMERA_DISTANCE*metrics.density*metrics.densityDpi);
        addView(face,new FrameLayout.LayoutParams(a.F,a.F,Gravity.CENTER));
        a.load(face,card.optString("art"),true);
    }

    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int width=MeasureSpec.getSize(widthSpec),height=MeasureSpec.getSize(heightSpec);
        // Reserve 56 dp for the caption and 16 dp on both sides of the card for its shadow.
        int w=Math.round(Math.min(width*.9f,Math.max(0,height-owner.dp(88))*63f/88));
        face.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(Math.round(w*88f/63),MeasureSpec.EXACTLY));
        setMeasuredDimension(width,Math.min(height,face.getMeasuredHeight()+owner.dp(32)));
    }

    private static int edge(String color){
        switch(color.toUpperCase(Locale.ROOT)){
            case "BLUE":return 0xff8dbafa;
            case "GREEN":return 0xff89d8a5;
            case "RED":return 0xffffa29a;
            case "PURPLE":return 0xffc0a5f5;
            case "WHITE":return 0xfff5f6fd;
            default:return MainActivity.MINT;
        }
    }

    private boolean inside(MotionEvent e){
        return e.getX()>=face.getLeft()&&e.getX()<=face.getRight()
            &&e.getY()>=face.getTop()&&e.getY()<=face.getBottom();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        int type=event.getActionMasked();
        if(type==MotionEvent.ACTION_DOWN&&!inside(event))return false;
        if(type==MotionEvent.ACTION_UP||type==MotionEvent.ACTION_CANCEL)aim(0,0);
        else point(event);
        return true;
    }
    @Override public boolean dispatchHoverEvent(MotionEvent event){
        if(event.getActionMasked()==MotionEvent.ACTION_HOVER_EXIT||!inside(event))aim(0,0);
        else point(event);
        return super.dispatchHoverEvent(event)||inside(event);
    }
    private void point(MotionEvent e){
        if(face.getWidth()>0&&face.getHeight()>0)aim(
            2*(e.getX()-face.getLeft())/face.getWidth()-1,
            2*(e.getY()-face.getTop())/face.getHeight()-1);
    }
    private void aim(float x,float y){
        if(!ticking&&!owner.motion())return;
        xAxis.goal=Math.max(-1,Math.min(1,x));
        yAxis.goal=Math.max(-1,Math.min(1,y));
        if(!ticking){
            ticking=true;previous=System.nanoTime();
            postOnAnimation(frame);
        }
    }
    // Same critically damped response as desktop. Stop at subpixel movement.
    private static final class Axis {
        float position,velocity,goal;
        boolean advance(float dt,float decay){
            float d=position-goal, v=velocity+OMEGA*d;
            position=goal+(d+v*dt)*decay;
            velocity=(velocity-OMEGA*v*dt)*decay;
            if(Math.abs(position-goal)<.001f&&Math.abs(velocity)<.025f){
                position=goal;velocity=0;return false;
            }
            return true;
        }
    }
    private final Runnable frame=new Runnable(){
        public void run(){
            if(!owner.motion()){
                ticking=false;face.setRotationX(0);face.setRotationY(0);
                return;
            }
            long now=System.nanoTime();
            float dt=(now-previous)*1e-9f;previous=now;
            float decay=(float)Math.exp(-OMEGA*dt);
            ticking=xAxis.advance(dt,decay)|yAxis.advance(dt,decay);
            face.setRotationX(yAxis.position*MAX_TILT);
            face.setRotationY(-xAxis.position*MAX_TILT);
            if(ticking)postOnAnimation(this);
        }
    };
    @Override protected void onDetachedFromWindow(){
        removeCallbacks(frame);ticking=false;
        super.onDetachedFromWindow();
    }
}
