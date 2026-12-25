package app.lockon.rustlab;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.LinearLayout;
import java.util.*;
import org.json.JSONArray;

/** The same color key on the library, editor and catalog. The letter is part of the symbol. */
final class CardColor extends Drawable {
    static final List<String> NAMES=Collections.unmodifiableList(Arrays.asList("BLUE","GREEN","RED","WHITE","PURPLE"));
    private static final int[] FILLS={0xff488af1,0xff42b579,0xffef6459,0xffe6e8f2,0xffaa88f1};
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String letter;
    private final int fill,outline,accent,radius,stroke,ringGap;
    private final float dx,dy;
    private final Drawable check;
    private int alpha=255;

    static void bindFilter(MainActivity a,View swatch,String key){
        // Fade just the ring and check. The colour and letter stay fully opaque.
        a.stateSurface(swatch,new CardColor(a,key,true,false),new CardColor(a,key,true,true),
            android.R.attr.state_selected);
    }

    private CardColor(MainActivity a,String key,boolean filter,boolean marker){
        int i=NAMES.indexOf(key);
        fill=i<0?0xffb5c2d2:FILLS[i];
        outline=(a.INK&0xffffff)|0x32000000;
        accent=a.MINT;
        radius=a.dp(filter?13:9);stroke=Math.max(1,a.dp(1));ringGap=a.dp(3);
        letter=key.isEmpty()?"?":key.substring(0,key.offsetByCodePoints(0,1));
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(a.dp(filter?14:11));
        // Align the visible ink, including the P, independently of font leading.
        Rect ink=new Rect();
        paint.getTextBounds(letter,0,letter.length(),ink);
        dx=-ink.exactCenterX();dy=-ink.exactCenterY();
        check=marker?a.icon("check",a.BG):null;
        if(check!=null){
            int offset=a.dp(11),half=a.dp(6);
            check.setBounds(offset-half,offset-half,offset+half,offset+half);
        }
    }
    @Override public void draw(Canvas c){
        Rect b=getBounds();
        int save=alpha==255?c.save():c.saveLayerAlpha(b.left,b.top,b.right,b.bottom,alpha);
        c.translate(b.exactCenterX(),b.exactCenterY());
        if(check!=null){
            paint.setColor(accent);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2*stroke);
            c.drawCircle(0,0,radius+ringGap,paint);
            paint.setStyle(Paint.Style.FILL);
            c.drawCircle(check.getBounds().centerX(),check.getBounds().centerY(),check.getBounds().width()/2f+stroke,paint);
            check.draw(c);
        }else{
            paint.setColor(fill);c.drawCircle(0,0,radius,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(stroke);paint.setColor(outline);
            c.drawCircle(0,0,radius-.5f*stroke,paint);
            paint.setStyle(Paint.Style.FILL);paint.setColor(Color.BLACK);c.drawText(letter,dx,dy,paint);
        }
        c.restoreToCount(save);
    }
    @Override public void setAlpha(int alpha){if(this.alpha!=alpha){this.alpha=alpha;invalidateSelf();}}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}

    static void bind(MainActivity a,LinearLayout row,JSONArray colors){
        int count=colors==null?0:colors.length();
        while(row.getChildCount()<count){
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(18),a.dp(18));
            if(row.getChildCount()>0)lp.setMarginStart(a.dp(4));
            row.addView(new View(a),lp);
        }
        for(int i=0;i<row.getChildCount();i++){
            View pip=row.getChildAt(i);
            pip.setVisibility(i<count?View.VISIBLE:View.GONE);
            if(i>=count)continue;
            String key=colors.optString(i).toUpperCase(Locale.ROOT);
            if(!key.equals(pip.getTag())){
                pip.setTag(key);pip.setContentDescription(CatalogTools.optionName(0,key));
                pip.setBackground(new CardColor(a,key,false,false));
            }
        }
    }
}
