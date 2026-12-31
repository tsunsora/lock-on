package app.lockon.rustlab;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.view.animation.AnimationUtils;
import android.view.animation.Interpolator;
import android.widget.*;
import java.util.Locale;
import org.json.JSONObject;

/** The hit target stays flat while the image and its rim turn together. */
final class CardInspect extends FrameLayout {
    private static final float MAX_TILT=14f, CAMERA_DISTANCE=14f;
    private static final float OMEGA=26f;
    private static final float REST_SCALE=.965f;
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
        FrameLayout stage=new FrameLayout(a);
        CardInspect cardView=new CardInspect(a,card,color);
        Dialog dialog=new Dialog(a,android.R.style.Theme_Material_NoActionBar){
            private boolean closing;
            // Back, Close and the backdrop cancel. Activity teardown dismisses immediately.
            @Override public void cancel(){
                if(!isShowing()||closing)return;
                if(!a.motion()){super.cancel();return;}
                closing=true;
                Interpolator exit=AnimationUtils.loadInterpolator(a,android.R.interpolator.fast_out_linear_in);
                cardView.face.animate().scaleX(REST_SCALE).scaleY(REST_SCALE)
                    .setDuration(135).setInterpolator(exit);
                stage.animate().alpha(0).setDuration(135).setInterpolator(exit)
                    .withEndAction(super::cancel);
            }
        };
        Window window=dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(0);
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);
        int tint=edge(color);
        int glow=Color.rgb(Color.red(tint)/5,Color.green(tint)/5,Color.blue(tint)/5);
        stage.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xff0b0d10,glow,0xff070809}));
        stage.setOnClickListener(v->dialog.cancel());
        LinearLayout column=a.box(true);
        column.setGravity(Gravity.CENTER);
        column.setClipChildren(false);column.setClipToPadding(false);
        // Reserve the top row in portrait. Short windows need all their height for art.
        boolean shortScreen=a.getResources().getConfiguration().screenHeightDp<440;
        if(!shortScreen){
            LinearLayout header=EditorPages.column(a);
            header.setPadding(a.dp(20),a.dp(12),a.dp(72),0);
            TextView number=a.text(card.optString("id"),13,tint,true);
            TextView title=a.heading(name,19);
            title.setTextColor(Color.WHITE);
            title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);
            header.addView(number,a.F,a.W);
            EditorPages.add(header,title,4);
            column.addView(header,a.F,a.W);
        }
        column.addView(cardView,new LinearLayout.LayoutParams(a.F,0,1));
        stage.addView(column,a.F,a.F);
        ImageButton close=a.closeButton(dialog,true);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(a.dp(48),a.dp(48),Gravity.TOP|Gravity.END);
        lp.topMargin=a.dp(12);lp.setMarginEnd(a.dp(12));stage.addView(close,lp);
        stage.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        dialog.setContentView(stage);
        // Keep the full-screen background fixed while the card comes forward.
        dialog.create();
        a.trackPopup(dialog);
        window.setWindowAnimations(0);
        window.setLayout(a.F,a.F);
        dialog.show();
        if(a.motion()){
            stage.setAlpha(0);stage.animate().alpha(1).setDuration(140).setInterpolator(a.ease);
            cardView.face.setScaleX(REST_SCALE);cardView.face.setScaleY(REST_SCALE);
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
        // Keep enough room around all four edges for the shadow and tilt.
        int w=Math.round(Math.min(width*.92f,Math.max(0,height-owner.dp(32))*63f/88));
        face.measure(MeasureSpec.makeMeasureSpec(w,MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(Math.round(w*88f/63),MeasureSpec.EXACTLY));
        setMeasuredDimension(width,height);
    }

    static int edge(String color){
        switch(color.toUpperCase(Locale.ROOT)){
            case "BLUE":return 0xff8dbafa;
            case "GREEN":return 0xff89d8a5;
            case "RED":return 0xffffa29a;
            case "PURPLE":return 0xffc0a5f5;
            case "WHITE":return 0xfff5f6fd;
            default:return 0xffb1c7ed;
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
