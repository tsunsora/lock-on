package app.lockon.rustlab;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.RectShape;
import android.widget.TextView;

final class FilterButton {
    final TextView view;
    private final MainActivity a;
    private final GradientDrawable surface;
    private final ShapeDrawable sliders;
    private final ArgbEvaluator colors=new ArgbEvaluator();
    private final ValueAnimator transition=ValueAnimator.ofFloat(0,1);
    private float tint,offset,startTint,startOffset,endTint,endOffset;
    private boolean open;

    FilterButton(MainActivity owner){
        a=owner;
        view=a.button("Filters",v->{if(a.ready)a.tools.filters();});
        surface=(GradientDrawable)view.getBackground();
        // Keep the label and hit area fixed as the two slider handles travel.
        sliders=new ShapeDrawable(new RectShape(){
            @Override public void draw(Canvas canvas,Paint paint){
                float scale=getWidth()/24;
                canvas.scale(scale,scale);
                track(canvas,paint,12+offset,7);
                track(canvas,paint,12-offset,17);
            }
        });
        Paint p=sliders.getPaint();
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.9f);p.setStrokeCap(Paint.Cap.ROUND);
        sliders.setBounds(0,0,a.dp(20),a.dp(20));
        view.setCompoundDrawablesRelative(sliders,null,null,null);
        view.setCompoundDrawablePadding(a.dp(4));
        transition.setInterpolator(a.ease);
        transition.setDuration(190);
        transition.addUpdateListener(v->{
            float t=v.getAnimatedFraction();
            paint(startTint+(endTint-startTint)*t,startOffset+(endOffset-startOffset)*t);
        });
        paint(0,3);
    }
    private static void track(Canvas c,Paint p,float x,float y){
        c.drawLine(4,y,x-2,y,p);
        c.drawLine(x+2,y,20,y,p);
        c.drawCircle(x,y,2,p);
    }
    void setActive(boolean active){
        if(view.isSelected()==active)return;
        view.setSelected(active);
        sliders.getPaint().setStyle(active?Paint.Style.FILL_AND_STROKE:Paint.Style.STROKE);
        update();
    }
    void setOpen(boolean value){
        open=value;
        update();
    }
    private void update(){
        transition.cancel();
        startTint=tint;startOffset=offset;
        endTint=view.isSelected()?1:0;
        // Opening swaps the handles. Only applied criteria change the tint.
        endOffset=open?-3:3;
        if(a.motion()&&view.isShown())transition.start();
        else paint(endTint,endOffset);
    }
    private void paint(float amount,float position){
        tint=amount;offset=position;
        int ink=(int)colors.evaluate(tint,MainActivity.INK,MainActivity.MINT);
        surface.setColor((int)colors.evaluate(tint,MainActivity.PANEL,MainActivity.BLUE));
        view.setTextColor(ink);
        sliders.getPaint().setColor(ink);
        sliders.invalidateSelf();
    }
}
