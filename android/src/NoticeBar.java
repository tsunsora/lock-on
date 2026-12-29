package app.lockon.rustlab;

import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.*;
import android.view.accessibility.AccessibilityManager;
import android.widget.*;

/** One transient message in the page area, outside the scrolling content and the dock. */
final class NoticeBar extends LinearLayout {
    private final MainActivity a;
    private final FrameLayout host;
    private final ImageView mark;
    private final LinearLayout copy;
    private final TextView title,detail,undo;
    private final Runnable expire=this::dismiss;
    private Runnable action;
    private int timeout;

    NoticeBar(MainActivity owner,FrameLayout host){
        super(owner);
        a=owner;this.host=host;
        setGravity(Gravity.CENTER_VERTICAL);
        setBaselineAligned(false);
        setPaddingRelative(a.dp(16),a.dp(8),a.dp(4),a.dp(8));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        GradientDrawable surface=a.pill(a.PANEL,18);
        surface.setStroke(a.dp(1),(a.INK&0xffffff)|0x28000000);
        setBackground(surface);setElevation(a.dp(8));

        mark=new ImageView(a);
        mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int pad=a.dp(8);
        mark.setPadding(pad,pad,pad,pad);
        LayoutParams badge=new LayoutParams(a.dp(36),a.dp(36));
        badge.setMarginEnd(a.dp(12));addView(mark,badge);

        copy=a.box(true);
        copy.setMinimumHeight(a.dp(48));
        a.interactive(copy,8);
        copy.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        title=a.text("",15,a.INK,true);
        title.setMaxLines(3);title.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(title,a.F,a.W);
        detail=a.text("",13,a.SUB,false);
        detail.setSingleLine();detail.setEllipsize(TextUtils.TruncateAt.END);
        detail.setPadding(0,a.dp(2),0,0);
        copy.addView(detail,a.F,a.W);
        addView(copy,a.flex());
        // Keep long errors and deck names readable without expanding over the page.
        copy.setOnClickListener(v->{
            String message=title.getText().toString();
            if(detail.getVisibility()==VISIBLE)message+="\n"+detail.getText();
            a.show("Notification",message);
        });

        undo=a.button("Undo",v->{
            if(action==null||!a.ready)return;
            Runnable run=action;
            clear();
            run.run();
        });
        undo.setTextColor(a.ON_FILL);
        undo.setBackground(new InsetDrawable(a.pill(a.FILL,12),0,a.dp(4),0,a.dp(4)));
        undo.setPadding(a.dp(14),0,a.dp(14),0);
        LayoutParams button=new LayoutParams(a.W,a.W);
        button.setMarginStart(a.dp(8));button.setMarginEnd(a.dp(8));
        addView(undo,button);
        MainActivity.PressButton close=a.iconButton("x","Dismiss notification",v->dismiss());
        close.symbol(a.icon("x",a.SUB));
        addView(close,a.dp(48),a.dp(48));
    }

    @Override protected void onMeasure(int w,int h){
        int width=Math.min(a.dp(480),MeasureSpec.getSize(w));
        // Give the message the icon's space on narrow phones with enlarged text.
        boolean compact=width<a.dp(312)||getResources().getConfiguration().fontScale*a.fontScale>1.2f;
        mark.setVisibility(compact&&action!=null?GONE:VISIBLE);
        super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),h);
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        super.onLayout(changed,l,t,r,b);
        boolean clipped=truncated(title)||truncated(detail);
        copy.setClickable(clipped);copy.setFocusable(clipped);
    }
    private static boolean truncated(TextView text){
        android.text.Layout layout=text.getLayout();
        return text.getVisibility()==VISIBLE&&layout!=null&&layout.getLineCount()>0
            &&layout.getEllipsisCount(layout.getLineCount()-1)>0;
    }

    void show(String icon,String message,String subtitle,Runnable onUndo){
        if(a.isDestroyed()||a.isFinishing())return;
        boolean entering=getParent()==null;
        animate().cancel();
        action=onUndo;
        boolean error=icon.equals("alert");
        int tint=error?a.DANGER:a.MINT;
        mark.setImageDrawable(a.icon(icon,tint));
        mark.setBackground(a.pill((tint&0xffffff)|0x20000000,18));
        title.setText(TextUtils.isEmpty(message)?"Something went wrong":message);
        detail.setText(subtitle);
        detail.setVisibility(TextUtils.isEmpty(subtitle)?GONE:VISIBLE);
        undo.setVisibility(action==null?GONE:VISIBLE);
        if(entering)host.addView(this,placement());
        boolean reveal=entering&&a.motion();
        setAlpha(reveal?0:1);setTranslationY(reveal?a.dp(10):0);
        if(reveal)animate().alpha(1).translationY(0).setDuration(180).setInterpolator(a.ease);

        timeout=action!=null?8000:error?6000:3500;
        AccessibilityManager manager=a.getSystemService(AccessibilityManager.class);
        if(Build.VERSION.SDK_INT>=29){
            timeout=manager.getRecommendedTimeoutMillis(timeout,AccessibilityManager.FLAG_CONTENT_TEXT
                |AccessibilityManager.FLAG_CONTENT_ICONS|AccessibilityManager.FLAG_CONTENT_CONTROLS);
        }else if(manager.isTouchExplorationEnabled())timeout=0;
        restartTimer();
    }

    private FrameLayout.LayoutParams placement(){
        // An empty library keeps New deck and Import at the bottom.
        boolean top=a.phone.noticeAtTop();
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(a.F,a.W,
            Gravity.CENTER_HORIZONTAL|(top?Gravity.TOP:Gravity.BOTTOM));
        int gap=a.dp(12);
        // Leave the first lines of the editable list and the footer accessible.
        int bottom=a.phone.editor()?ExchangeTools.noticeInset(a,host):0;
        lp.setMargins(gap,top?a.dp(68):gap,gap,gap+bottom);
        return lp;
    }
    void reposition(){
        if(getParent()!=null)setLayoutParams(placement());
    }
    boolean containsTouch(MotionEvent event){
        if(!isShown())return false;
        android.graphics.Rect bounds=new android.graphics.Rect();
        return getGlobalVisibleRect(bounds)&&bounds.contains((int)event.getRawX(),(int)event.getRawY());
    }
    private void restartTimer(){
        removeCallbacks(expire);
        if(timeout>0&&hasWindowFocus()&&!hasFocus())postDelayed(expire,timeout);
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        // Dialogs, including the full message, can cover the notice.
        if(focused)restartTimer();else removeCallbacks(expire);
    }
    @Override public void requestChildFocus(View child,View focused){
        super.requestChildFocus(child,focused);
        removeCallbacks(expire);
    }
    @Override public void clearChildFocus(View child){
        super.clearChildFocus(child);
        restartTimer();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        int type=event.getActionMasked();
        if(type==MotionEvent.ACTION_DOWN)removeCallbacks(expire);
        if(type==MotionEvent.ACTION_UP||type==MotionEvent.ACTION_CANCEL)restartTimer();
        // Don't pass taps on the surface through to the card underneath.
        super.dispatchTouchEvent(event);
        return true;
    }
    private void dismiss(){
        removeCallbacks(expire);
        if(!a.motion()){clear();return;}
        animate().cancel();
        animate().alpha(0).translationY(a.dp(8)).setDuration(120).withEndAction(this::clear);
    }
    void clear(){
        if(getParent()==null)return;
        action=null;
        animate().cancel();
        host.removeView(this);
        removeCallbacks(expire);
    }
}
