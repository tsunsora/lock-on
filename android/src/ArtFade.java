package app.lockon.rustlab;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.animation.AnimationUtils;
import android.view.animation.PathInterpolator;

/** Dissolves decoded artwork over a card back or whatever is behind the view, then draws only the artwork. */
final class ArtFade extends Drawable {
    private static final int DURATION=190;
    private static final PathInterpolator CURVE=new PathInterpolator(.4f,0,.2f,1);
    final Bitmap art;
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
    private Bitmap back;
    private long start=-1;
    private boolean done;
    ArtFade(Bitmap back,Bitmap art){this.back=back;this.art=art;}
    @Override public void draw(Canvas canvas){
        Rect bounds=getBounds();
        int alpha=advance();
        if(back!=null){paint.setAlpha(255);canvas.drawBitmap(back,null,bounds,paint);}
        paint.setAlpha(alpha);
        canvas.drawBitmap(art,null,bounds,paint);
    }
    /** Current opacity. Requests another frame until the artwork is solid. */
    int advance(){
        if(done)return 255;
        long now=AnimationUtils.currentAnimationTimeMillis();
        if(start<0)start=now;
        float progress=(now-start)/(float)DURATION;
        if(progress>=1){done=true;back=null;return 255;}
        invalidateSelf();
        return Math.round(255*CURVE.getInterpolation(progress));
    }
    // Views that crop use the artwork's proportions.
    @Override public int getIntrinsicWidth(){return art.getWidth();}
    @Override public int getIntrinsicHeight(){return art.getHeight();}
    @Override public void setAlpha(int alpha){}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
