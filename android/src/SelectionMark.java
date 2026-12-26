package app.lockon.rustlab;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;

/** Each destination owns its highlight. No travelling thumb crosses other labels. */
final class SelectionMark extends Drawable {
    private final MainActivity a;
    private final View view;
    private final boolean dock,labels;
    private int inset;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private int alpha=255;
    private float amount;
    private ValueAnimator animation;

    static void tab(MainActivity a,View view){
        new SelectionMark(a,view,false,false);
    }
    static void segment(MainActivity a,View view){
        SelectionMark mark=new SelectionMark(a,view,false,false);
        mark.inset=a.dp(3);
    }
    SelectionMark(MainActivity a,View view,boolean dock,boolean labels){
        this.a=a;this.view=view;this.dock=dock;this.labels=labels;
        view.setForeground(null);
        view.setBackground(this);
    }
    @Override public boolean isStateful(){return true;}
    @Override protected boolean onStateChange(int[] states){
        boolean selected=false,pressed=false,hover=false,focus=false;
        for(int state:states){
            if(state==android.R.attr.state_selected)selected=true;
            if(state==android.R.attr.state_pressed)pressed=true;
            if(state==android.R.attr.state_hovered)hover=true;
            if(state==android.R.attr.state_focused)focus=true;
        }
        // Re-tapping an active destination scrolls to the top. Give that
        // press feedback too, without moving the icon or text.
        float target=pressed?.66f:selected?1f:focus?.58f:hover?.38f:0f;
        if(animation!=null)animation.cancel();
        if(!view.isLaidOut()||!view.isShown()||!a.motion()||target==amount){
            amount=target;invalidateSelf();return true;
        }
        animation=ValueAnimator.ofFloat(amount,target);
        animation.setDuration(pressed?65:selected?140:90);
        animation.setInterpolator(a.ease);
        animation.addUpdateListener(v->{amount=(float)v.getAnimatedValue();invalidateSelf();});
        animation.start();
        return true;
    }
    @Override public void jumpToCurrentState(){if(animation!=null)animation.end();}
    @Override public void draw(Canvas c){
        if(amount==0&&!view.isFocused())return;
        Rect b=getBounds();
        float cx=b.exactCenterX(),cy=dock&&labels?view.getPaddingTop()+a.dp(12):b.exactCenterY();
        float halfW=dock?Math.min(a.dp(27),b.width()/2f-a.dp(2)):b.width()/2f;
        float halfH=dock?a.dp(labels?15:18):b.height()/2f-inset;
        float radius=dock?halfH:a.dp(14)-inset;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(a.SELECTED);paint.setAlpha(Math.round(amount*alpha));
        c.drawRoundRect(cx-halfW,cy-halfH,cx+halfW,cy+halfH,radius,radius,paint);
        if(view.isFocused()){
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(a.dp(2));paint.setColor(a.MINT);paint.setAlpha(alpha);
            int p=a.dp(1);
            c.drawRoundRect(cx-halfW+p,cy-halfH+p,cx+halfW-p,cy+halfH-p,radius,radius,paint);
        }
    }
    @Override public void setAlpha(int alpha){this.alpha=alpha;invalidateSelf();}
    @Override public int getAlpha(){return alpha;}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
