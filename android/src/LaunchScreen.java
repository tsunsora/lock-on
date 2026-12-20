package app.lockon.rustlab;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.*;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;

/** The mark stays still. Only the light behind it and the opacity of the whole
 * launch surface change as the first populated page becomes available. */
final class LaunchScreen extends View {
    // One alpha step below opaque lets the compositor render the page underneath.
    private static final float START_ALPHA=254f/255f;
    private final MainActivity owner;
    private final Paint light=new Paint();
    private final Matrix matrix=new Matrix();
    private final RadialGradient gradient;
    private View surface;
    private Runnable remove;
    private ValueAnimator fade;
    private boolean loaded,finished,showTour;
    private final Runnable fallback=this::finish;
    private float progress;

    LaunchScreen(MainActivity a){
        super(a);
        owner=a;
        gradient=new RadialGradient(0,0,1,(a.MINT&0xffffff)|0x29000000,
            a.MINT&0xffffff,Shader.TileMode.CLAMP);
        light.setShader(gradient);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        if(Build.VERSION.SDK_INT>=31)SystemSplash.install(this);
        else {
            setBackgroundColor(a.BG);
            setForeground(a.getDrawable(getResources().getIdentifier("launch_icon","drawable",a.getPackageName())));
            a.addContentView(this,new ViewGroup.LayoutParams(a.F,a.F));
            attach(this,()->{if(getParent() instanceof ViewGroup)((ViewGroup)getParent()).removeView(this);});
        }
    }
    // Keep references to the platform splash APIs out of the pre-31 class.
    @android.annotation.TargetApi(31)
    private static final class SystemSplash {
        static void install(LaunchScreen screen){
            screen.owner.getSplashScreen().setOnExitAnimationListener(splash->{
                // A slow system transfer may arrive after a tap or the tour
                // fallback. Always accept it so Android can release its overlay.
                clear(screen.owner);
                if(screen.finished){splash.remove();return;}
                splash.setClickable(false);
                splash.setBackgroundColor(screen.owner.BG);
                splash.addView(screen,0,new ViewGroup.LayoutParams(-1,-1));
                screen.attach(splash,splash::remove);
            });
        }
        static void clear(MainActivity owner){owner.getSplashScreen().clearOnExitAnimationListener();}
    }
    private void attach(View view,Runnable cleanup){
        surface=view;
        remove=cleanup;
        owner.phone.root.removeCallbacks(fallback);
        if(loaded)reveal();
    }
    void ready(boolean tour){
        loaded=true;
        showTour=tour;
        if(surface!=null)reveal();
        // The framework sometimes transfers the splash after the first
        // layout. A warm start without a splash must still allow the tour.
        else if(tour)owner.phone.root.postDelayed(fallback,600);
    }
    private void reveal(){
        if(!owner.motion()){finish();return;}
        // Do not strand the overlay if the renderer drops the frame callback.
        owner.phone.root.postDelayed(fallback,1200);
        // Render the populated page under the surface once before starting
        // the clock. Otherwise its first draw can consume most of the fade.
        if(Build.VERSION.SDK_INT>=29&&isHardwareAccelerated()){
            surface.setAlpha(START_ALPHA);
            getViewTreeObserver().registerFrameCommitCallback(this::startFade);
            invalidate();
        }else post(this::startFade);
    }
    private void startFade(){
        if(finished)return;
        if(!isAttachedToWindow()){finish();return;}
        owner.phone.root.removeCallbacks(fallback);
        fade=ValueAnimator.ofFloat(0,1);
        fade.setDuration(320);
        fade.setInterpolator(new PathInterpolator(.4f,0,.2f,1));
        fade.addUpdateListener(v->{
            progress=v.getAnimatedFraction();
            surface.setAlpha((1-progress)*START_ALPHA);
            invalidate();
        });
        fade.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator animation){finish();}
        });
        fade.start();
    }
    @Override protected void onDraw(Canvas canvas){
        if(!loaded)return;
        float radius=owner.dp(120)+owner.dp(104)*progress;
        matrix.setScale(radius,radius);
        matrix.postTranslate(getWidth()*.5f,getHeight()*.5f);
        gradient.setLocalMatrix(matrix);
        canvas.drawPaint(light);
    }
    static void close(MainActivity owner){
        if(Build.VERSION.SDK_INT>=31)SystemSplash.clear(owner);
        if(owner.launch!=null){
            owner.launch.showTour=false;
            owner.launch.finish();
        }
    }
    void finish(){
        if(finished)return;
        finished=true;
        owner.phone.root.removeCallbacks(fallback);
        if(fade!=null)fade.cancel();
        if(remove!=null)remove.run();
        owner.launch=null;
        if(showTour)owner.showTour();
    }
}
