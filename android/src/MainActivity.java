package app.lockon.rustlab;

import android.app.*;
import android.animation.ValueAnimator;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.animation.PathInterpolator;
import android.content.Intent;
import android.net.Uri;
import android.util.AtomicFile;
import java.nio.charset.StandardCharsets;
import android.os.*;
import android.view.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.widget.*;
import android.util.LruCache;
import java.util.concurrent.*;
import java.io.*;
import org.json.*;

public final class MainActivity extends Activity {
    static { System.loadLibrary("lockon_mobile"); }
    private static native String request(String op, String arg, int n);
    private static native byte[] savedHistory(int stored);
    private static native byte[] privateArchive(String catalog,String settings);
    private static LibraryJournal journal;
    // Serialize requests across configuration changes so saves finish before a new init.
    static final ExecutorService calls = Executors.newSingleThreadExecutor();
    final ThreadPoolExecutor images = new ThreadPoolExecutor(3,3,0,TimeUnit.SECONDS,new LinkedBlockingQueue<>());
    // Keep one decode per printing. The previous layout's image can draw
    // immediately while a larger version loads, even in a different view.
    private static final class CachedArt {
        final int target;
        final Bitmap image;
        CachedArt(int target,Bitmap image){this.target=target;this.image=image;}
    }
    private final LruCache<String,CachedArt> cache = new LruCache<String,CachedArt>(24*1024*1024) {
        protected int sizeOf(String k,CachedArt b){return b.image.getByteCount();}
    };
    static final int DARK_BG=0xff14171d, DARK_PANEL=0xff1f242d, DARK_INK=0xfff1f4fa;
    static final int LIGHT_BG=0xfff5f7fb, LIGHT_PANEL=0xffffffff, LIGHT_INK=0xff1a2130;
    // Twilight uses bright blue controls with dark labels and a lighter blue for text.
    private static final int DARK_BLUE=0xff99c8ff, LIGHT_BLUE=0xff2257cf;
    private static final int DARK_FILL=0xff65a4ff, DARK_ON_FILL=0xff081b36, DARK_SELECTED=0xff233f6e;
    static int BG=DARK_BG, PANEL=DARK_PANEL, INK=DARK_INK, SUB=0xffb3bccb,
        MINT=DARK_BLUE, FILL=DARK_FILL, ON_FILL=DARK_ON_FILL,
        GOLD=0xffffcf70, GOLD_FILL=GOLD, RAISED=0xff2e3541, SELECTED=DARK_SELECTED, DANGER=0xffffaca5;
    static final int F=-1, W=-2;
    CardGrid list;
    EditorState editorState;
    PhoneShell phone;
    private boolean freshProfile;
    private WelcomeTour tour;
    private Bundle savedTour;
    private EditorState.Position initialView;
    private boolean initialDeck;
    FrameLayout dropZone;
    FilterButton filterButton;
    boolean grid;
    final CatalogTools tools=new CatalogTools(this);
    DeckDrafts drafts;
    AppUpdates updates;
    private volatile JSONObject preferences=new JSONObject();
    private volatile JSONObject cardFile;
    private String catalogPath="";
    static final int PRIVATE_EXPORT=14, CATALOG_IMPORT=15, CATALOG_EXPORT=16;
    JSONObject syncSettings(){return preferences;}
    JSONObject syncCatalog(){return cardFile;}
    String pref(String key,String fallback){return preferences.optString(key,fallback);}
    boolean enabled(String key,boolean fallback){return Boolean.parseBoolean(pref(key,""+fallback));}
    void notice(String text){phone.notices.show("info",text,null,null);}
    void saved(String text){phone.notices.show("check",text,null,null);}
    void problem(String text){phone.notices.show("alert",text,null,null);}
    void deleteDeck(){
        String name=snapshot.optString("name");
        apply("deleteDeck","",0,()->phone.notices.show("trash","Deck deleted",name,
            ()->send("undoDelete","",0)));
    }
    private boolean light;
    void palette() {
        String theme=getPreferences(0).getString("theme","DARK");
        light=theme.equals("LIGHT")||theme.equals("SYSTEM")&&
            (getResources().getConfiguration().uiMode&48)==16;
        if(light)setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        String hex=getPreferences(0).getString("accentHex","");
        boolean system=getPreferences(0).getBoolean("systemColors",false);
        boolean chosen=system||!hex.isEmpty();
        PANEL=light?LIGHT_PANEL:DARK_PANEL;
        if(chosen){
            // Plain neutrals suit any accent. The default ones lean toward its blue.
            BG=light?0xfff8f7f4:0xff19191a; INK=light?0xff252422:0xfff6f4ef;
            SUB=light?0xff5b5853:0xffbebbb5; RAISED=light?0xffeae8e4:0xff343435;
            if(!light)PANEL=0xff262627;
        }else{
            BG=light?LIGHT_BG:DARK_BG; INK=light?LIGHT_INK:DARK_INK;
            SUB=light?0xff515b6d:0xffb3bccb; RAISED=light?0xffe6ebf3:0xff2e3541;
        }
        if(!light&&getPreferences(0).getBoolean("black",false))BG=Color.BLACK;
        // Text needs a darker gold by day. Gauges keep the bright one.
        GOLD=light?0xff895403:0xffffcf70; GOLD_FILL=light?0xffffc34d:GOLD;
        DANGER=light?0xffa62524:0xffffaca5;
        MINT=accentColor(hex,system);
        // Keep the selection neutral when a different accent is in use.
        SELECTED=chosen?RAISED:light?0xffd2e1ff:DARK_SELECTED;
        FILL=chosen||light?MINT:DARK_FILL;
        ON_FILL=chosen?BG:light?Color.WHITE:DARK_ON_FILL;
    }
    private void systemBars(){
        Window window=getWindow();
        // Install the decor first. Recreating it for a theme change can otherwise
        // reapply Android's three-button contrast tint after our color choice.
        View decor=window.getDecorView();
        boolean edge=Build.VERSION.SDK_INT>=35;
        if(edge)window.setDecorFitsSystemWindows(false);
        window.setStatusBarColor(edge?Color.TRANSPARENT:BG);
        window.setNavigationBarColor(edge?Color.TRANSPARENT:PANEL);
        if(Build.VERSION.SDK_INT>=28)window.setNavigationBarDividerColor(Color.TRANSPARENT);
        if(Build.VERSION.SDK_INT>=29)window.setNavigationBarContrastEnforced(false);
        if(Build.VERSION.SDK_INT>=30){
            int bars=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            window.getInsetsController().setSystemBarsAppearance(light?bars:0,bars);
        }else if(light){
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }
    int accentColor(String hex,boolean system){
        int result=light?LIGHT_BLUE:DARK_BLUE;
        if(system||hex.matches("[a-fA-F0-9]{6}")){
            int rgb=result;
            if(system){
                android.util.TypedValue color=new android.util.TypedValue();
                if(android.os.Build.VERSION.SDK_INT>=31)
                    rgb=getColor(light?android.R.color.system_accent1_700:android.R.color.system_accent1_200);
                else if(getTheme().resolveAttribute(android.R.attr.colorAccent,color,true))rgb=color.data;
            }else rgb=Color.parseColor("#"+hex);
            // Raised controls have the lowest contrast with a custom accent.
            result=rgb;
            for(int step=1;step<=10;step++){
                double ratio=(Color.luminance(result)+.05)/(Color.luminance(RAISED)+.05);
                if((light?1/ratio:ratio)>=4.5)break;
                result=(int)new android.animation.ArgbEvaluator().evaluate(step/10f,rgb,light?Color.BLACK:Color.WHITE);
            }
        }
        return result;
    }
    private Typeface headings;
    Bitmap cardBack;
    final PathInterpolator ease=new PathInterpolator(.2f,0,0,1);
    float fontScale=1;
    boolean motion(){
        return ValueAnimator.areAnimatorsEnabled()&&!"REDUCED".equals(pref("settings.motion","SYSTEM"));
    }
    private final java.util.Map<String,Integer> iconIds=new java.util.HashMap<>();
    Drawable icon(String name,int tint){
        int id=iconIds.computeIfAbsent(name,k->getResources().getIdentifier("ui_"+k,"drawable",getPackageName()));
        Drawable icon=getDrawable(id).mutate();
        icon.setTint(tint);
        return icon;
    }
    // Inline marks sit alongside 15–17sp labels. Standalone actions use the full 24dp vector.
    Drawable inlineIcon(String name,int tint){
        Drawable d=icon(name,tint);
        d.setBounds(0,0,dp(20),dp(20));
        return d;
    }
    Spinner picker(String label){
        Spinner spinner=new Spinner(this);
        spinner.setContentDescription(label);
        spinner.setMinimumHeight(dp(48));
        LayerDrawable arrow=new LayerDrawable(new Drawable[]{icon("chevd",SUB)});
        arrow.setLayerSize(0,dp(20),dp(20));
        arrow.setLayerGravity(0,Gravity.END|Gravity.CENTER_VERTICAL);
        arrow.setLayerInsetRelative(0,0,0,dp(8),0);
        spinner.setBackground(arrow);
        spinner.setPaddingRelative(0,0,dp(36),0);
        interactive(spinner,12);
        return spinner;
    }
    void searchHint(EditText field,String full,String compact){
        field.setCompoundDrawablesRelative(inlineIcon("search",SUB),null,null,null);
        field.setCompoundDrawablePadding(dp(8));
        field.setContentDescription(full);
        field.addOnLayoutChangeListener((view,l,t,r,b,ol,ot,or,ob)->{
            int space=r-l-field.getCompoundPaddingLeft()-field.getCompoundPaddingRight();
            String hint=field.getPaint().measureText(full)<=space?full:compact;
            if(!TextUtils.equals(field.getHint(),hint))field.setHint(hint);
        });
    }
    ImageButton closeButton(Dialog dialog,boolean overArt){
        ImageButton close=new ImageButton(this);
        // The detail sheet's own close mark sits directly beneath the inspector.
        close.setBackground(overArt?pill(DARK_PANEL,24):null);
        close.setPadding(0,0,0,0);
        close.setScaleType(ImageView.ScaleType.CENTER);
        close.setImageDrawable(icon("x",overArt?Color.WHITE:INK));
        close.setContentDescription("Close");
        close.setOnClickListener(v->dialog.cancel());
        interactive(close,24);
        return close;
    }
    // Press, hover and focus stay within the control. Scaling whole rows used to
    // move their text and fight the page animation during fast navigation.
    private StateListDrawable wash(View view){
        StateListDrawable state=new StateListDrawable(){
            @Override protected boolean onStateChange(int[] states){
                boolean changed=super.onStateChange(states);
                // A press can outlast its window. Never zero the duration of
                // a running DrawableContainer fade when the view detaches.
                if(changed&&(!view.isLaidOut()||!view.isShown()||!motion()))jumpToCurrentState();
                return changed;
            }
        };
        state.setEnterFadeDuration(65);
        state.setExitFadeDuration(105);
        return state;
    }
    void interactive(View view,int radius){
        StateListDrawable wash=wash(view);
        wash.addState(new int[]{-android.R.attr.state_enabled},pill(Color.TRANSPARENT,radius));
        GradientDrawable focus=pill(Color.TRANSPARENT,radius);focus.setStroke(dp(2),MINT);
        wash.addState(new int[]{android.R.attr.state_focused},focus);
        wash.addState(new int[]{android.R.attr.state_pressed},pill((INK&0xffffff)|0x16000000,radius));
        wash.addState(new int[]{android.R.attr.state_hovered},pill((INK&0xffffff)|0x0c000000,radius));
        wash.addState(new int[0],pill(Color.TRANSPARENT,radius));
        view.setForeground(wash);
    }
    // Fade only the accent layer. Keep the solid base, label and any icons still.
    void selectionSurface(View view,int base,int radius,boolean outlined){
        GradientDrawable selected=pill(SELECTED,radius);
        if(outlined)selected.setStroke(dp(1),MINT);
        stateSurface(view,pill(base,radius),selected,android.R.attr.state_selected);
    }
    void stateSurface(View view,Drawable base,Drawable accent,int attribute){
        StateListDrawable state=wash(view);
        state.addState(new int[]{attribute},accent);
        state.addState(new int[0],new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        view.setBackground(new LayerDrawable(new Drawable[]{base,state}));
    }
    void searchSurface(ViewGroup bar,EditText input){
        GradientDrawable edge=pill(Color.TRANSPARENT,14);
        edge.setStroke(dp(2),MINT);
        stateSurface(bar,pill(PANEL,14),edge,android.R.attr.state_activated);
        input.setOnFocusChangeListener((v,focused)->bar.setActivated(focused));
    }
    void arrive(View v){arrive(v,0);}
    private void arrive(View v,int delay){
        v.animate().cancel();
        v.setTranslationX(0);v.setTranslationY(0);
        v.setScaleX(1);v.setScaleY(1);v.setAlpha(1);
        if(!motion())return;
        // Local changes share the shell's easing, without a second sideways slide.
        v.setAlpha(.62f);v.setScaleX(.987f);v.setScaleY(.987f);
        v.animate().setStartDelay(delay).alpha(1).scaleX(1).scaleY(1).setDuration(165).setInterpolator(ease);
    }
    // Navigate between siblings in their visual order, with a bounded
    // distance even on a tablet. Only the body moves, never the dock.
    void enterSection(View body,int direction){
        body.animate().cancel();
        body.setScaleX(1);body.setScaleY(1);body.setTranslationY(0);
        if(!motion()||direction==0){
            body.setTranslationX(0);body.setAlpha(1);return;
        }
        int sign=body.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL?-1:1;
        body.setTranslationX(sign*Integer.signum(direction)*dp(12));
        body.setAlpha(.36f);
        body.animate().setStartDelay(0).translationX(0).alpha(1).setDuration(175).setInterpolator(ease);
    }
    // Wait for GridView to bind the new cards. Leave copy controls and
    // their hit areas untouched, including when a deck tab switches layouts.
    final class CardGrid extends MobileScroll.Grid {
        private int reveal=-1;
        private boolean scrolling;
        private final TextPaint identifier=new TextPaint(Paint.ANTI_ALIAS_FLAG);
        CardGrid(){
            super(MainActivity.this);
            identifier.setColor(SUB);identifier.setTextAlign(Paint.Align.CENTER);
            identifier.setTextSize(dp(11));
            // A clipped row needs a label at rest. During a drag or fling each
            // passing row would flash its number for only a few frames.
            setOnScrollListener(new OnScrollListener(){
                @Override public void onScrollStateChanged(AbsListView view,int state){
                    scrolling=state!=SCROLL_STATE_IDLE;
                    invalidate();
                }
                @Override public void onScroll(AbsListView view,int first,int visible,int total){}
            });
        }
        @Override protected void dispatchDraw(Canvas canvas){
            super.dispatchDraw(canvas);
            // A row can stop with just its quantity strip above a different
            // card. Identify those controls without moving any tap targets.
            if(scrolling||!phone.editor()||getChildCount()==0)return;
            for(int i=0;i<getChildCount();i++){
                Row row=(Row)getChildAt(i);
                if(!row.tile||row.getTop()>=getPaddingTop())break;
                if(row.info==null||row.info.getVisibility()!=VISIBLE||row.card==null)continue;
                int bottom=row.getBottom();
                int visible=bottom-getPaddingTop();
                if(visible>row.info.getHeight()||visible<dp(14))continue;
                CharSequence text=TextUtils.ellipsize(row.card.optString("id"),identifier,
                    row.getWidth()-dp(6),TextUtils.TruncateAt.MIDDLE);
                canvas.drawText(text,0,text.length(),(row.getLeft()+row.getRight())*.5f,bottom-dp(2),identifier);
            }
        }
        void revealCards(){reveal=motion()&&isShown()?generation:-1;}
        @Override protected void onDetachedFromWindow(){
            reveal=-1;
            scrolling=false;
            super.onDetachedFromWindow();
        }
        @Override protected void onVisibilityChanged(View view,int visibility){
            super.onVisibilityChanged(view,visibility);
            if(visibility!=VISIBLE)reveal=-1;
        }
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
            super.onSizeChanged(w,h,oldW,oldH);
            // The keyboard or split divider can resize the grid without rebinding its rows.
            for(int i=0;i<getChildCount();i++)
                ((Row)getChildAt(i)).fitFace(h);
        }
        @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
            super.onLayout(changed,l,t,r,b);
            int request=reveal;reveal=-1;
            if(request!=generation||!isShown()||!motion())return;
            for(int i=0;i<getChildCount();i++){
                Row row=(Row)getChildAt(i);
                View face=row.art.isShown()?row.art:row.name;
                // Only stagger the first three rows of a deliberate reveal.
                // Flinging and recycling never schedule an entrance.
                if(face!=null)arrive(face,18*Math.min(2,i/Math.max(1,getNumColumns())));
            }
        }
    }
    void roll(TextView v,int direction){
        v.animate().cancel();
        v.setRotationX(0);v.setScaleX(1);v.setScaleY(1);
        if(!motion()||!v.isShown()){
            v.setTranslationY(0);v.setAlpha(1);return;
        }
        v.setTranslationY(dp(direction>0?5:-5));
        if(direction>0){v.setScaleX(1.04f);v.setScaleY(1.04f);}
        v.setAlpha(.45f);
        v.animate().setStartDelay(0).translationY(0).scaleX(1).scaleY(1).alpha(1).setDuration(140).setInterpolator(ease);
    }
    final class PressButton extends TextView {
        private Drawable symbol;
        PressButton(){super(MainActivity.this);}
        @Override public CharSequence getAccessibilityClassName(){return Button.class.getName();}
        void symbol(Drawable icon){symbol=icon;invalidate();}
        @Override protected void onDraw(Canvas canvas){
            if(symbol==null){super.onDraw(canvas);return;}
            int size=symbol.getIntrinsicWidth(),l=(getWidth()-size)/2,t=(getHeight()-size)/2;
            symbol.setBounds(l,t,l+size,t+size);symbol.draw(canvas);
        }
    }
    TextView count, label, empty;
    EditText search;
    JSONArray cards=new JSONArray(), issues=new JSONArray();
    boolean inDeck, ready, editable;
    boolean storageReady; // Accessed only on the serial executor
    TextView title;
    JSONObject snapshot;
    int active;
    static final int IMPORT=10, EXPORT=11, ARCHIVE=12, ORIGINAL=13;
    String selectedArchive;
    int generation;
    final Runnable filter=this::refreshResults;
    void refreshResults(){
        search.removeCallbacks(filter);
        EditorState.Position p=new EditorState.Position(editorState.key,tools.currentFilters());
        p.query=search.getText().toString();
        int before=phone.browser.size();
        apply("view",p.view(),inDeck?1:0,()->phone.browser.resultsChanged(before));
    }

    int dp(int i) {return Math.round(i*getResources().getDisplayMetrics().density);}
    LinearLayout box(boolean vertical) {
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setBaselineAligned(false);
        return l;
    }
    GradientDrawable pill(int color,int radius) {
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(dp(radius)); d.setColor(color); return d;
    }
    TextView text(String value,int size,int color,boolean bold) {
        TextView t=new TextView(this);
        t.setText(value); t.setTextSize(size*fontScale); t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    // A configuration change can replace the activity while a dialog is open.
    // Keep existing dismiss listeners and avoid retaining closed dialogs.
    private final java.util.Set<Dialog> popups=java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    void trackPopup(Dialog dialog){popups.add(dialog);}
    void preparePopup(Dialog dialog){
        trackPopup(dialog);
        dialog.getWindow().setWindowAnimations(motion()?getResources().getIdentifier("LockOnPopupMotion","style",getPackageName()):0);
    }
    // AlertDialog scrolls its own button row when actions stack at large text sizes.
    // Keep these forms in one scroll area with a separately measured action bar.
    final class InputDialog extends Dialog {
        final LinearLayout body=box(true),footer=box(false);
        final TextView accept;
        View secondary;
        void styleField(EditText field,int accent){
            styleInput(field,accent);
            field.setMinHeight(dp(48));
            field.setPadding(dp(12),dp(6),dp(12),dp(6));
            field.setImeOptions(field.getImeOptions()|android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        }
        InputDialog(String title,String action,boolean danger){
            super(MainActivity.this);
            requestWindowFeature(Window.FEATURE_NO_TITLE);
            setTitle(title);
            TextView heading=heading(title,20);
            heading.setPadding(dp(4),dp(4),dp(4),dp(12));
            if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
            body.addView(heading,F,W);
            ScrollView scroll=new MobileScroll.Panel(MainActivity.this){
                @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect){
                    // The IME requests just the cursor rectangle. In a single
                    // row keep the whole field visible, including its outline.
                    View field=findFocus();
                    if(getHeight()<dp(120)&&field instanceof EditText&&field.getHeight()<=getHeight()){
                        Rect bounds=new Rect();
                        field.getDrawingRect(bounds);
                        offsetDescendantRectToMyCoords(field,bounds);
                        return bounds.top-getScrollY();
                    }
                    return super.computeScrollDeltaToGetChildRectOnScreen(rect);
                }
            };
            scroll.setFadingEdgeLength(0);
            scroll.setSmoothScrollingEnabled(false);
            scroll.addView(body,F,W);
            // On a landscape phone the keyboard can leave just one row.
            // Keep the focused input beside Cancel without reparenting it
            // (which would break the keyboard connection and Next action).
            LinearLayout panel=new LinearLayout(MainActivity.this){
                @Override protected void onMeasure(int width,int height){
                    int room=MeasureSpec.getSize(height);
                    boolean inline=room<dp(120)&&MeasureSpec.getSize(width)>=dp(400);
                    setOrientation(inline?HORIZONTAL:VERTICAL);
                    int inset=inline?0:dp(8);
                    setPadding(dp(12),inset,dp(12),inset);
                    heading.setVisibility(room<dp(220)?GONE:VISIBLE);
                    if(secondary!=null)secondary.setVisibility(inline?GONE:VISIBLE);
                    LayoutParams content=(LayoutParams)scroll.getLayoutParams();
                    content.width=inline?0:F;
                    content.height=inline?F:W;
                    content.setMarginEnd(inline?0:-dp(12));
                    footer.setPaddingRelative(inline?dp(12):0,0,0,0);
                    footer.getLayoutParams().width=inline?W:F;
                    super.onMeasure(width,height);
                }
            };
            panel.setPadding(dp(12),dp(8),dp(12),dp(8));
            panel.setGravity(Gravity.CENTER_VERTICAL);
            // ScrollView restores the field's old position as the keyboard
            // resizes it. Recalculate after the heading and fields have moved.
            scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                if(b-t==ob-ot)return;
                scroll.post(()->{
                    View focus=scroll.findFocus();
                    if(!(focus instanceof EditText))return;
                    Rect bounds=new Rect();
                    focus.getDrawingRect(bounds);
                    scroll.offsetDescendantRectToMyCoords(focus,bounds);
                    if(bounds.top<scroll.getScrollY()||bounds.bottom>scroll.getScrollY()+scroll.getHeight())
                        scroll.scrollTo(0,bounds.top);
                });
            });
            MobileScroll.addInGutter(panel,scroll,W);
            footer.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            TextView cancel=button("Cancel",v->dismiss());
            accept=button(action,null);
            accept.setBackground(pill(danger?(DANGER&0xffffff)|0x22000000:SELECTED,16));
            if(danger)accept.setTextColor(DANGER);
            footer.addView(cancel,W,W);
            footer.addView(accept,W,W);
            panel.addView(footer,F,W);
            setContentView(panel);
            Window w=getWindow();
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            w.setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(pill(PANEL,24),dp(8)));
            w.setLayout(Math.min(dp(600),getResources().getDisplayMetrics().widthPixels),W);
            preparePopup(this);
        }
    }
    void styleInput(EditText field,int accent){
        field.setSingleLine();field.setTextSize(16*fontScale);
        field.setMinHeight(dp(54));field.setPadding(dp(16),dp(12),dp(16),dp(12));
        field.setTextColor(INK);field.setHintTextColor(SUB);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        GradientDrawable line=pill(BG,14);
        line.setStroke(dp(1),accent);field.setBackground(line);
    }
    final class InputPanel extends LinearLayout {
        final EditText field;
        final TextView error;
        InputPanel(EditText input){
            super(MainActivity.this);
            setOrientation(VERTICAL);setPadding(dp(22),dp(2),dp(22),dp(8));
            field=input;styleInput(field,MINT);
            field.setHighlightColor((MINT&0xffffff)|0x55000000);
            addView(field,F,W);
            error=text("",14,DANGER,false);
            error.setPadding(dp(6),dp(8),dp(6),0);
            error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            error.setVisibility(GONE);
            addView(error,F,W);
            field.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence value,int start,int count,int after){}
                public void onTextChanged(CharSequence value,int start,int before,int count){}
                public void afterTextChanged(Editable value){
                    if(error.getVisibility()==VISIBLE){
                        error.setVisibility(GONE);outline(MINT);
                    }
                }
            });
        }
        private void outline(int color){
            ((GradientDrawable)field.getBackground()).setStroke(dp(1),color);
        }
        void invalid(String message){
            outline(DANGER);error.setText(message);error.setVisibility(VISIBLE);
            field.requestFocus();
        }
    }
    // Leave native dialog actions and list semantics intact, including keyboard handling.
    AlertDialog.Builder alert(String title){return alert(title,MINT);}
    AlertDialog.Builder alert(String title,int positiveColor){
        TextView heading=heading(title,22);
        heading.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        heading.setMinHeight(dp(56));
        heading.setMaxLines(3);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        heading.setPadding(dp(24),dp(22),dp(24),dp(16));
        if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        return new AlertDialog.Builder(this){
            @Override public AlertDialog create(){
                AlertDialog dialog=super.create();
                Window window=dialog.getWindow();
                window.setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(pill(PANEL,28),dp(12)));
                window.setDimAmount(.44f);
                dialog.create();
                preparePopup(dialog);
                dialog.setOnShowListener(ignored->{
                    TextView body=dialog.findViewById(android.R.id.message);
                    if(body!=null){body.setTextColor(SUB);body.setTextSize(15*fontScale);body.setLineSpacing(0,1.12f);}
                    ListView choices=dialog.getListView();
                    if(choices!=null){
                        MobileScroll.style(MainActivity.this,choices);
                        choices.setDivider(null);
                        choices.setPadding(dp(8),0,dp(8),dp(4));
                        choices.setSelector(pill(SELECTED,14));
                    }
                    for(int which:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){
                        Button b=dialog.getButton(which);
                        if(b!=null){
                            // Move 4 dp of each side's padding outside the tap target.
                            int inset=0;
                            if(b.getParent() instanceof LinearLayout){
                                inset=dp(4);
                                ((LinearLayout)b.getParent()).setPadding(dp(8),dp(4),dp(10),dp(12));
                                LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)b.getLayoutParams();
                                lp.setMarginStart(inset);lp.setMarginEnd(inset);
                                b.setLayoutParams(lp);
                            }
                            b.setAllCaps(false);b.setMinHeight(dp(48));
                            b.setTextSize(14*fontScale);b.setPadding(dp(16)-inset,0,dp(16)-inset,0);
                            b.setBackground(which==AlertDialog.BUTTON_POSITIVE?
                                pill(positiveColor==DANGER?(DANGER&0xffffff)|0x22000000:SELECTED,24):null);
                            interactive(b,24);
                            b.setTextColor(which==AlertDialog.BUTTON_POSITIVE?positiveColor:MINT);
                            b.setGravity(Gravity.CENTER);
                        }
                    }
                });
                return dialog;
            }
        }.setCustomTitle(heading);
    }
    PressButton button(String title,View.OnClickListener action) {
        PressButton b=new PressButton();
        b.setText(title);b.setTextSize(14*fontScale);b.setTextColor(MINT);
        b.setIncludeFontPadding(false);b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setGravity(Gravity.CENTER); b.setMinHeight(dp(48)); b.setMinWidth(dp(48));
        b.setPadding(dp(8),0,dp(8),0);
        b.setOnClickListener(action); b.setBackground(pill(PANEL,14));
        interactive(b,14);
        return b;
    }
    PressButton stepButton(boolean add,View.OnClickListener action){
        PressButton b=button("",v->{
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            action.onClick(v);
        });
        b.setContentDescription(add?"Add":"Remove");
        b.setBackground(null);
        b.setPadding(0,0,0,0);
        b.symbol(icon(add?"plus":"minus",MINT));
        if(add){
            b.setMaxLines(1);b.setTextColor(SUB);
            b.setAutoSizeTextTypeUniformWithConfiguration(10,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        return b;
    }
    void copyAvailable(PressButton plus,boolean available){
        if(plus.isEnabled()==available)return;
        plus.setEnabled(available);
        plus.symbol(available?icon("plus",MINT):null);
        plus.setText(available?"":"Max");
    }
    LinearLayout.LayoutParams flex(){return new LinearLayout.LayoutParams(0,W,1);}
    LaunchScreen launch;
    public void onCreate(Bundle state) {
        palette();
        headings=Typeface.createFromAsset(getAssets(),"quicksand-bold.ttf");
        super.onCreate(state);
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(BG));
        systemBars();
        updates=AppUpdates.get(this);
        grid=getPreferences(0).getBoolean("grid",!shortLandscape());
        fontScale=getPreferences(0).getFloat("scale",1f);
        if(state!=null){
            selectedArchive=state.getString("selectedArchive");
            tools.restorePanel(state);
            savedTour=state.getBundle("tour");
        }
        phone=new PhoneShell(this,state);
        EditorState.Saved prior=(EditorState.Saved)getLastNonConfigurationInstance();
        drafts=prior==null?new DeckDrafts():prior.drafts;
        editorState.retain(prior);
        setContentView(phone.root);
        if(state==null)launch=new LaunchScreen(this);
        if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::onBackPressed);
        send("init","",0);
    }
    @Override public void onBackPressed(){
        if(!phone.back())moveTaskToBack(true);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(launch!=null&&ready&&event.getActionMasked()==MotionEvent.ACTION_DOWN){
            launch.finish();
            if(tour!=null)return true;
        }
        if(phone!=null&&phone.swipe(event)){
            MotionEvent cancel=MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);cancel.recycle();
            return true;
        }
        return super.dispatchTouchEvent(event);
    }
    boolean shortLandscape(){
        android.content.res.Configuration c=getResources().getConfiguration();
        return c.screenHeightDp<480&&c.screenWidthDp>=520;
    }
    String currentPage(){return phone==null?"":phone.page();}
    void showPage(String page){phone.show(page,true);}
    void openSection(String section){phone.showEditor(section,true);}
    void navigationChanged(){phone.navigationChanged();}
    void filtersChanged(){if(phone!=null)phone.browser.filtersChanged();}
    void showTour(){
        if(isFinishing()||isDestroyed()||!ready||tour!=null)return;
        tour=new WelcomeTour(this,savedTour,()->tour=null);
        savedTour=null;
        getPreferences(0).edit().putBoolean("tourSeen",true).apply();
    }
    TextView heading(String value,int size){
        TextView title=text(value,size,INK,true);
        title.setTypeface(headings);return title;
    }
    TextView primary(String title,View.OnClickListener action){
        TextView b=button(title,action);
        b.setBackground(pill(FILL,15));b.setTextColor(ON_FILL);return b;
    }
    PressButton iconButton(String icon,String label,View.OnClickListener action){
        PressButton b=button("",action);
        b.symbol(icon(icon,INK));b.setBackground(null);b.setContentDescription(label);
        b.setMinWidth(dp(48));b.setMinHeight(dp(48));b.setPadding(0,0,0,0);
        return b;
    }
    public boolean onKeyShortcut(int key,KeyEvent e){
        if(!ready||!e.isCtrlPressed())return super.onKeyShortcut(key,e);
        switch(key){
            case KeyEvent.KEYCODE_F:phone.focusSearch();return true;
            case KeyEvent.KEYCODE_E:if(phone.editor())DeckTools.menu(this);return true;
            case KeyEvent.KEYCODE_L:showPage("DECKS");return true;
            default:return super.onKeyShortcut(key,e);
        }
    }
    void backups(){
        String[] items={"Import deck backup","Back up all decks","Import private archive","Save private archive","Save an original archive","Current deck details"};
        ChoiceMenu.actions(this,"Backups & migration",null,items,
            new String[]{"download","export","folder","versions","copy","info"},i->{
            switch(i){
                case 0:pick(IMPORT);break;
                case 1:pick(EXPORT);break;
                case 2:pick(ARCHIVE);break;
                case 3:alert("Save private archive?")
                    .setMessage("Includes deleted decks, earlier versions, settings and your card list. Keep the file private.")
                    .setPositiveButton("Choose file",(d,w)->pick(PRIVATE_EXPORT)).setNegativeButton("Cancel",null).show();break;
                case 4:originals();break;
                default:deckDetails();
            }
        });
    }
    // Keep the page under Settings across palette, text size and orientation changes.
    // Queries and filters stay in memory instead of inflating Android’s saved-state bundle.
    @Override public Object onRetainNonConfigurationInstance(){
        return editorState.save();
    }
    protected void onSaveInstanceState(Bundle state){
        state.putString("selectedArchive",selectedArchive);
        phone.save(state);tools.savePanel(state);
        // A configuration change can happen again before the catalog has loaded.
        if(tour!=null||savedTour!=null)state.putBundle("tour",tour!=null?tour.save():savedTour);
        super.onSaveInstanceState(state);
    }
    void pick(int code){
        boolean load=code==IMPORT||code==ARCHIVE||code==CATALOG_IMPORT;
        Intent file=new Intent(load?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(load?"*/*":"application/json");
        if(!load)file.putExtra(Intent.EXTRA_TITLE,code==ORIGINAL?selectedArchive:(code==PRIVATE_EXPORT?"Private-Lock-On-":code==CATALOG_EXPORT?"Catalog-":"Lock-On-")+System.currentTimeMillis()+".json");
        try{startActivityForResult(file,code);}
        catch(android.content.ActivityNotFoundException ex){
            show("File picker unavailable","Enable a system document picker to transfer backups.");
        }
    }
    void originals(){
        String[] files=getFilesDir().list((dir,name)->name.startsWith("Private-")&&name.endsWith(".json"));
        if(files==null||files.length==0){show("No archives","Import a private archive first.");return;}
        java.util.Arrays.sort(files,java.util.Collections.reverseOrder());
        ChoiceMenu.actions(this,"Save a private original",null,files,null,i->{
            selectedArchive=files[i];
            pick(ORIGINAL);
        });
    }
    void retain(String text)throws IOException{
        String time=new java.text.SimpleDateFormat("yyyy-MM-dd-HHmmss",java.util.Locale.ROOT).format(new java.util.Date());
        File temp=File.createTempFile("Private-"+time+"-", ".pending",getFilesDir());
        try(FileOutputStream out=new FileOutputStream(temp)){
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        File target=new File(getFilesDir(),temp.getName().replace(".pending",".json"));
        if(target.exists()||!temp.renameTo(target))throw new IOException("Unable to retain original archive");
    }
    void deckDetails(){
        StringBuilder body=new StringBuilder(snapshot.optString("notes"));
        if(!snapshot.isNull("folder"))body.append("\nFolder · ").append(snapshot.optString("folder"));
        JSONArray tags=snapshot.optJSONArray("tags");
        if(tags.length()>0)body.append("\nTags · ").append(lines(tags).replace("\n\n",", "));
        body.append("\nMatches · ").append(snapshot.optJSONArray("matches").length());
        JSONArray entries=snapshot.optJSONArray("entries");
        for(String group:new String[]{"MAIN","RESOURCE","CONSIDERING"}){
            boolean first=true;
            for(int i=0;i<entries.length();i++){
                JSONObject e=entries.optJSONObject(i);
                if(!group.equals(e.optString("section")))continue;
                if(first)body.append("\n\n").append(group.equals("MAIN")?"Main":group.equals("RESOURCE")?"Resources":"Side deck");
                first=false;
                body.append("\n").append(e.optInt("quantity")).append(" × ").append(e.optString("cardNumber"));
                if(!e.isNull("printingId"))body.append(" (").append(e.optString("printingId")).append(")");
            }
        }
        show(snapshot.optString("name"),body.toString().trim());
    }
    protected void onActivityResult(int code,int status,Intent result){
        super.onActivityResult(code,status,result);
        if(SyncTools.result(this,code,status,result))return;
        if(code>=70&&code<=79){ExchangeTools.result(this,code,status,result);return;}
        if(status!=RESULT_OK||result==null||result.getData()==null)return;
        Uri uri=result.getData();
        if(!"content".equals(uri.getScheme())){show("Unsupported file","Choose a document provider.");return;}
        if(code==IMPORT)send("importFile",uri.toString(),0);
        if(code==CATALOG_IMPORT)tools.openFile(uri,false);
        if(code==CATALOG_EXPORT||code==PRIVATE_EXPORT)saveDocument(uri,code);
        if(code==EXPORT)send("export",uri.toString(),0);
        if(code==ARCHIVE)tools.openFile(uri,true);
        if(code==ORIGINAL&&selectedArchive!=null){
            final File source=new File(getFilesDir(),selectedArchive);
            calls.execute(()->{
                try(InputStream in=new FileInputStream(source);
                    OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("Could not open archive destination");
                    byte[] buf=new byte[16384]; int n;
                    while((n=in.read(buf))!=-1)out.write(buf,0,n);
                }catch(Exception error){
                    runOnUiThread(()->{if(!isDestroyed())show("Could not save archive",error.getMessage());});
                    return;
                }
                runOnUiThread(()->saved("Original archive saved"));
            });
        }
    }
    static String read(InputStream stream) throws IOException {
        return read(stream,32*1024*1024);
    }
    static String read(InputStream stream,int max) throws IOException {
        if(stream==null)throw new IOException("Could not open file");
        try(InputStream in=stream; ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            byte[] buf=new byte[16384]; int n;
            while((n=in.read(buf))!=-1){
                if(bytes.size()+n>max)throw new IOException("File exceeds the size limit");
                bytes.write(buf,0,n);
            }
            return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes.toByteArray())).toString();
        }
    }
    private final CatalogPages pages=new CatalogPages(MainActivity::request);
    JSONObject call(String op,String arg,int n)throws Exception{
        JSONArray all=cardFile==null?null:cardFile.optJSONArray("cards");
        return pages.call(op,arg,n,all==null?0:all.length());
    }
    void saveDocument(Uri uri,int code){
        calls.execute(()->{
            try{
                if(!storageReady)throw new IOException("Reopen the app to load your decks");
                String catalog=cardFile.toString();
                byte[] data=code==PRIVATE_EXPORT?privateArchive(catalog,preferences.toString()):catalog.getBytes(StandardCharsets.UTF_8);
                if(data==null||data.length>32*1024*1024)throw new IOException("Could not prepare file. The import limit is 32 MiB.");
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("Cannot open destination");
                    out.write(data);
                }
                runOnUiThread(()->saved("File saved"));
            }catch(Exception e){runOnUiThread(()->problem("Save failed: "+e.getMessage()));}
        });
    }
    // The old AtomicFiles stay intact after migration.
    boolean exists(AtomicFile f){return f.getBaseFile().exists()||new File(f.getBaseFile()+".bak").exists();}
    JSONObject initialize()throws Exception{
        storageReady=false;
        if(journal==null)journal=new LibraryJournal(new File(getFilesDir(),"library-v3.sqlite"));
        LibraryJournal.Profile profile=journal.load();
        int index=0;
        String saved=null;
        preferences=new JSONObject();catalogPath="";
        boolean resume;
        if(profile!=null){
            index=profile.selected;
            preferences=new JSONObject(profile.settings);
            catalogPath=profile.catalog;
            saved=profile.history;
            resume=getPreferences(0).getLong("resumeGeneration",0)==journal.generation();
        }else{
            AtomicFile file=new AtomicFile(new File(getFilesDir(),"library-v2"));
            resume=exists(file);
            if(!resume)file=new AtomicFile(new File(getFilesDir(),"library-v1"));
            if(exists(file)){
                try(DataInputStream input=new DataInputStream(file.openRead())){
                    index=input.readInt();
                    if(resume){
                        preferences=new JSONObject(input.readUTF());catalogPath=input.readUTF();
                    }
                    saved=read(input,64*1024*1024);
                }
            }
        }
        if(!catalogPath.isEmpty()&&!catalogPath.matches("catalog-[0-9a-f-]+[.]json"))throw new IOException("Invalid catalog reference");
        String raw=read(catalogPath.isEmpty()?getAssets().open("catalog.json"):openFileInput(catalogPath));
        cardFile=new JSONObject(raw);
        String old=saved==null?getPreferences(0).getString("deck",""):"";
        freshProfile=saved==null&&old.isEmpty();
        call("prepare",tools.configured(cardFile,preferences,raw),0);
        if(cardBack==null){
            int id=getResources().getIdentifier("gundam_card_back","drawable",getPackageName());
            Bitmap stack=BitmapFactory.decodeResource(getResources(),id);
            // Crop the top card from the play guide stack once, off the UI thread.
            cardBack=Bitmap.createBitmap(stack,0,0,stack.getWidth(),424);
            cardBack.prepareToDraw();
        }
        if(saved!=null)call(profile==null?"loadProfile":"loadJournal",saved,index);
        else if(!old.isEmpty())call("restoreProfile",old,0);
        // A v1 migration or missing selection uses the original library index.
        String selected=resume?getPreferences(0).getString("resumeDeck",""):"";
        String launch=phone.launchPage();
        initialDeck=!launch.equals("CARDS")&&!(launch.equals("EDITOR")&&phone.startsInAdd());
        initialView=editorState.initial(selected,initialDeck,launch.equals("CARDS"));
        JSONObject result=call("startView",initialView.view(),initialDeck?1:0);
        if(profile==null)save(result.getInt("active"));
        storageReady=true;
        return result;
    }
    void save(int selected)throws Exception{
        journal.save(selected,preferences.toString(),catalogPath,savedHistory(journal.count()));
        // The generation also invalidates a previous selection if the process
        // stops after the commit but before the preference cleanup completes.
        if(getPreferences(0).contains("resumeDeck"))getPreferences(0).edit().remove("resumeDeck").remove("resumeGeneration").apply();
    }
    void query(String op,String arg,int n,java.util.function.Consumer<JSONObject> callback){
        query(op,arg,n,callback,this::problem);
    }
    void query(String op,String arg,int n,java.util.function.Consumer<JSONObject> callback,java.util.function.Consumer<String> failed){
        calls.execute(()->{
            try{
                if(!storageReady)throw new IOException("Reopen the app to load your decks");
                JSONObject reply=call(op,arg,n);
                runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())callback.accept(reply);});
            }catch(Exception ex){runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())failed.accept(ex.getMessage());});}
        });
    }
    private String printingKey(String number,boolean side){
        return editorState.key+":"+(side?"side:":"main:")+number;
    }
    String preferredPrinting(String number,boolean side){
        return editorState.printings.getOrDefault(printingKey(number,side),"");
    }
    void choosePrinting(String number,boolean side,String id){
        String key=printingKey(number,side);
        if(id.isEmpty())editorState.printings.remove(key);
        else editorState.printings.put(key,id);
    }
    void send(String op,String arg,int n){
        boolean side=op.equals("side");
        if(n==1&&(side||op.equals("step")||op.equals("adjust"))){
            String printing=preferredPrinting(arg,side);
            if(!printing.isEmpty()){
                String key=printingKey(arg,side);
                String value=DeckTools.obj("id",arg,"printing",printing).toString();
                apply("addPrinting",value,side?1:0,()->{
                    editorState.printings.remove(key);
                    copyFeedback(arg,1);
                });
                return;
            }
        }
        apply(op,arg,n,null);
    }
    void apply(String op,String arg,int n,Runnable success){
        execute(op,arg,n,success,null,null);
    }
    void configure(JSONObject prefs,JSONObject catalog,Runnable success){
        execute("configure","",0,success,prefs,catalog);
    }
    void execute(String op,String arg,int n,Runnable success,JSONObject prefs,JSONObject file){
        execute(op,arg,n,success,prefs,file,null);
    }
    void execute(String op,String arg,int n,Runnable success,JSONObject prefs,JSONObject file,Runnable incomplete){
        // A catalog side edit may return only counts. Keep earlier queued
        // search results and main-deck edits in order so it patches the right rows.
        boolean step=op.equals("step") || (op.equals("side") && !inDeck);
        boolean init=op.equals("init"), searchOnly=op.equals("view");
        boolean change=!init&&!step&&!searchOnly&&!op.equals("export");
        boolean switching=op.equals("switch");
        boolean focus=switching||op.equals("new")||op.equals("duplicate")||op.equals("importFile")
            ||op.equals("paste")||op.equals("receiveCopies")||op.equals("archive")||op.equals("undoDelete");
        if(change){editorState.remember();ready=false;search.removeCallbacks(filter);search.setEnabled(false);}
        EditorState.Position target=switching?editorState.destination(arg):null;
        final int selected=active;
        final int id=(searchOnly||change)?++generation:generation;
        calls.execute(()->{
            boolean mutated=false;
            try {
                if(!init&&!storageReady)throw new IOException("Reopen the app to load your decks");
                String value=op.equals("importFile")?read(getContentResolver().openInputStream(Uri.parse(arg))):arg;
                if(file!=null||prefs!=null){
                    JSONObject settings=tools.clean(prefs==null?preferences:prefs);
                    boolean localSettings=op.equals("configure")&&file==null;
                    boolean rulesChanged=!settings.optString("ruleset").equals(preferences.optString("ruleset"));
                    // Cosmetic preferences leave the active deck and catalog untouched.
                    // Persist them normally without rebuilding a hidden results grid.
                    if(localSettings&&!rulesChanged){
                        mutated=true;preferences=settings;save(selected);
                        runOnUiThread(()->{
                            if(isDestroyed()||isFinishing())return;
                            ready=true;search.setEnabled(true);
                            // This change superseded any search still in flight.
                            if(phone.browser.waiting())filter.run();
                            if(success!=null)success.run();
                        });
                        return;
                    }
                    if(localSettings){
                        // Apply only the chosen rules. Existing catalogs may predate install checks.
                        call("catalogRules",tools.selectedRules(cardFile,settings).toString(),0);
                    }else if(file!=null||rulesChanged){
                        call("catalogApply",tools.configured(file==null?cardFile:file,settings),0);
                    }
                    mutated=true;
                    String path=catalogPath;
                    if(file!=null){
                        path="catalog-"+java.util.UUID.randomUUID()+".json";
                        byte[] bytes=file.toString().getBytes(StandardCharsets.UTF_8);
                        if(bytes.length>32*1024*1024)throw new IOException("Catalog too large");
                        try(FileOutputStream out=openFileOutput(path,MODE_PRIVATE)){out.write(bytes);out.getFD().sync();}
                    }
                    preferences=settings;catalogPath=path;if(file!=null)cardFile=file;
                }
                JSONObject reply;
                if(init)reply=initialize();
                else if(switching)reply=call("switch",target.view(),n);
                else if(op.equals("configure"))reply=call("filters",tools.filterText(),0);
                else reply=call(op.equals("importFile")?"import":op,value,n);
                if(op.equals("export")){
                    try(OutputStream out=getContentResolver().openOutputStream(Uri.parse(arg),"wt")){
                        if(out==null)throw new IOException("Could not open backup destination");
                        out.write(reply.getString("backup").getBytes(StandardCharsets.UTF_8));
                    }
                    runOnUiThread(()->saved("Backup saved"));return;
                }
                if(switching){
                    getPreferences(0).edit().putString("resumeDeck",target.id).putLong("resumeGeneration",journal.generation()).apply();
                }else if(step||change){
                    mutated=true;
                    if(op.equals("archive"))retain(value);
                    save(reply.getInt("active"));
                }
                final JSONObject page=reply;
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    if(init||change){ready=true;search.setEnabled(true);}
                    if(id!=generation&&searchOnly)return;
                    if(id==generation){
                        int previousTotal=snapshot==null?0:total;
                        boolean legal=snapshot!=null&&issues.length()==0;
                        Runnable restore=switching?editorState.bind(target,true):null;
                        if(init){
                            restore=editorState.bind(initialView,initialDeck);
                            initialView=null;
                        }
                        render(page,searchOnly||focus);
                        if(change&&!focus&&phone.browser.waiting())filter.run();
                        if(init){
                            phone.start();
                            boolean welcome=savedTour!=null||(freshProfile&&!getPreferences(0).getBoolean("tourSeen",false));
                            if(launch!=null)launch.ready(welcome);
                            else if(welcome)showTour();
                        }
                        else if(switching&&success==null)phone.showEditor("DECK",false);
                        else if(!switching&&focus){phone.showEditor("DECK",false);if(!phone.wide())editorState.restore(true);}
                        else if(change&&!switching)phone.changed(op);
                        if(restore!=null)restore.run();
                        if(step&&phone.editor()&&phone.wide())phone.browser.refreshSection();
                        if(step||op.equals("adjust")||op.equals("side")||op.equals("addPrinting")){
                            if(total!=previousTotal)roll(count,total-previousTotal);
                            if(!legal&&issues.length()==0)legalPulse();
                            if(!op.equals("addPrinting"))copyFeedback(arg,n);
                        }
                    }
                    if(init){
                        tools.start();
                        SyncTools.ready(this);
                    }
                    if(op.equals("mirror"))tools.cachePalette();
                    if(op.equals("importFile")||op.equals("archive"))saved("Imported decks saved");
                    if(op.equals("undoDelete"))saved("Deck restored");
                    if(success!=null)success.run();
                });
            } catch(Exception ex){
                JSONObject recovered=null;
                if(mutated){
                    try{recovered=initialize();}catch(Exception unavailable){storageReady=false;}
                }
                final JSONObject previous=recovered;
                boolean available=storageReady;
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    if(searchOnly&&id!=generation)return;
                    ready=available; search.setEnabled(available);
                    if(init&&launch!=null)launch.finish();
                    if(!available){
                        label.setText("Library unavailable");
                        show("Could not open or save library",ex.getMessage()+"\nReopen Lock On to recover the last saved library.");
                    }else{
                        if(previous!=null){render(previous,true);editorState.restore(inDeck);}
                        else if(change)filter.run();
                        else if(searchOnly){
                            phone.browser.loadFailed(ex.getMessage());
                            tools.resultsChanged();
                        }
                        if(!searchOnly)problem(ex.getMessage());
                    }
                    if(incomplete!=null)incomplete.run();
                });
            }
        });
    }
    private void copyFeedback(String number,int delta){
        if(!motion()||!list.isShown())return;
        int request=generation;
        list.post(()->{
            if(request!=generation||!list.isShown()||!motion())return;
            for(int j=0;j<list.getChildCount();j++){
                Row row=(Row)list.getChildAt(j);
                if(number.equals(row.card.optString("id"))){row.feedback(delta);break;}
            }
        });
    }
    int total;
    void legalPulse(){
        count.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if(!motion())return;
        count.setRotationX(70);
        count.animate().rotationX(0).setDuration(190).setInterpolator(ease);
        // The count has no internal padding. An outline on it crosses digits.
        View rules=phone.browser.rules;
        GradientDrawable rim=pill(Color.TRANSPARENT,12);
        rim.setStroke(dp(2),GOLD);
        flash(rules,rim,360);
    }
    void flash(View v,GradientDrawable effect,long duration){
        v.getOverlay().add(effect);
        ValueAnimator fade=ValueAnimator.ofInt(255,255,0);
        fade.setDuration(duration);
        // On the first add, the stepper may still be waiting for layout.
        fade.addUpdateListener(anim->{
            effect.setBounds(0,0,v.getWidth(),v.getHeight());
            effect.setAlpha((int)anim.getAnimatedValue());
        });
        fade.addListener(new android.animation.AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(android.animation.Animator animator){v.getOverlay().remove(effect);}
        });
        fade.start();
    }
    void render(JSONObject reply,boolean top){
        boolean full=reply.has("cards");
        if(full){
            active=reply.optInt("active");
            editorState.update(reply);
            editable=reply.optBoolean("editable");cards=reply.optJSONArray("cards");
        }else for(int i=0;i<cards.length();i++){
            JSONObject c=cards.optJSONObject(i);
            if(c.optString("id").equals(reply.optString("id"))){
                try{
                    c.put("qty",reply.getInt("qty"));
                    c.put("side",reply.getInt("side"));
                }catch(JSONException e){filter.run();}
                // The compact Rust response only changes counts. Offscreen
                // rows read the new value when rebound by GridView.
                for(int j=0;j<list.getChildCount();j++){
                    Row row=(Row)list.getChildAt(j);
                    if(row.card==c)row.quantity();
                }
                break;
            }
        }
        snapshot=reply.optJSONObject("deck");
        issues=reply.optJSONArray("issues");
        total=reply.optInt("total");
        count.setText(total+"/"+reply.optInt("size",50));
        title.setText(snapshot.optString("name"));
        phone.browser.render(reply,full,top);
        tools.resultsChanged();
    }
    String lines(JSONArray a){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<a.length();i++)out.append(i==0?"":"\n\n").append(a.optString(i));
        return out.toString();
    }
    void show(String title,String body){
        alert(title).setMessage(body).setPositiveButton("Done",null).show();
    }
    void check(){
        if(ready)show("Deck check",issues.length()==0?"This deck meets the rules.":
            lines(issues)+"\n\nResources don’t count toward the main deck size.");
    }
    private static final java.util.regex.Pattern ART_KEY=java.util.regex.Pattern.compile("[0-9a-f]{64}");
    InputStream artStream(String key)throws IOException{
        if(!ART_KEY.matcher(key).matches())throw new IOException("Missing artwork");
        File local=new File(getFilesDir(),key);
        return local.isFile()?new FileInputStream(local):getAssets().open(key);
    }
    void load(ImageView view,String key,boolean large){load(view,key,large,false);}
    void load(ImageView view,String key,boolean large,boolean fade){
        // Choose a source at least as large as the physical pixels on screen.
        // Bundled cards are 600 px across. A fixed half-sized bitmap blurs dense displays.
        ViewGroup.LayoutParams lp=view.getLayoutParams();
        int target=lp!=null&&lp.width>0?lp.width:
            grid?Math.max(dp(104),list.getColumnWidth()):dp(86);
        load(view,key,large?600:target,null,fade,null);
    }
    void load(ImageView view,String key,int target,Bitmap placeholder,Runnable missing){
        load(view,key,target,placeholder,placeholder!=null,missing);
    }
    private void load(ImageView view,String key,int target,Bitmap placeholder,boolean fade,Runnable missing){
        // Quantize upward so nearby tablet widths share cache entries. Leave
        // full-size previews and the native 1/2 and 1/4 decodes unscaled.
        int width=target<=150?150:target>=600?600:Math.min(target<=300?300:600,(target+31)/32*32);
        String tag=enabled("showArtwork",true)&&!key.isEmpty()?width+":"+key:null;
        Object previous=view.getTag();
        if(tag!=null&&tag.equals(previous))return;
        if(previous instanceof ArtRequest){
            ArtRequest pending=(ArtRequest)previous;
            if(pending.tag.equals(tag))return;
            images.remove(pending);
        }
        view.setTag(null);
        CachedArt hit=tag==null?null:cache.get(key);
        if(hit!=null||placeholder!=null)view.setImageBitmap(hit!=null?hit.image:placeholder);
        else view.setImageDrawable(null);
        if(hit!=null&&hit.target>=width){view.setTag(tag);return;}
        if(tag==null||isDestroyed())return;
        ArtRequest request=new ArtRequest(view,tag,key,width,placeholder,fade&&hit==null,hit==null?missing:null);
        view.setTag(request);
        images.execute(request);
    }
    // Recycled rows drop queued work. A running decode may populate the cache,
    // but only the view's current request can display its result.
    @android.annotation.TargetApi(28)
    private static final class Thumbnails {
        static Bitmap decode(MainActivity a,String key,int width)throws IOException{
            if(!ART_KEY.matcher(key).matches())return null;
            File file=new File(a.getFilesDir(),key);
            ImageDecoder.Source asset=file.isFile()?ImageDecoder.createSource(file):ImageDecoder.createSource(a.getAssets(),key);
            return ImageDecoder.decodeBitmap(asset,(decoder,info,source)->{
                // Software pixels also work on Android's drag shadow canvas.
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                if(w>width)decoder.setTargetSize(width,Math.round((float)h*width/w));
            });
        }
    }
    final class ArtRequest implements Runnable {
        final ImageView view;
        final String tag,key;
        final int width;
        final Bitmap back;
        final boolean fade;
        final Runnable missing;
        ArtRequest(ImageView view,String tag,String key,int width,Bitmap back,boolean fade,Runnable missing){
            this.view=view;this.tag=tag;this.key=key;this.width=width;
            this.back=back;this.fade=fade;this.missing=missing;
        }
        Bitmap decode(){
            CachedArt hit=cache.get(key);
            if(hit!=null&&hit.target>=width)return hit.image;
            try{
                Bitmap b;
                if(Build.VERSION.SDK_INT>=28&&width<600)b=Thumbnails.decode(MainActivity.this,key,width);
                else try(InputStream in=artStream(key)){
                    BitmapFactory.Options o=new BitmapFactory.Options();
                    o.inSampleSize=width<=150?4:width<=300?2:1;
                    o.inScaled=false;
                    b=BitmapFactory.decodeStream(in,null,o);
                }
                if(b!=null){
                    b.prepareToDraw();
                    synchronized(cache){
                        // A larger request for the same printing may have won.
                        CachedArt latest=cache.get(key);
                        if(latest!=null&&latest.target>=width)return latest.image;
                        cache.put(key,new CachedArt(width,b));
                    }
                }
                return b;
            }catch(IOException missing){return null;}
        }
        public void run(){
            Bitmap result=decode();
            runOnUiThread(()->{
                if(view.getTag()!=this||isDestroyed())return;
                if(result!=null){
                    view.setTag(tag);
                    if(fade&&motion())view.setImageDrawable(new ArtFade(back,result));
                    else view.setImageBitmap(result);
                }
                else {
                    // Allow a rebind to retry after Download artwork completes.
                    view.setTag(null);
                    if(missing!=null)missing.run();
                }
            });
        }
    }
    private final ViewOutlineProvider cardOutline=new ViewOutlineProvider(){
        @Override public void getOutline(View v,Outline outline){
            outline.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(7));
        }
    };
    final class Row extends LinearLayout {
        final boolean tile,companion;
        final FrameLayout face;
        private boolean side(){return companion?phone.browser.companionSide():phone.browser.side;}
        ImageView art=new ImageView(MainActivity.this){
            // Neither layout uses the bitmap's intrinsic size. Replacing a
            // placeholder needs a redraw but never a new layout of the grid.
            private boolean swapping;
            @Override public void setImageBitmap(Bitmap bitmap){
                swapping=true;
                try{super.setImageBitmap(bitmap);}finally{swapping=false;}
            }
            @Override public void setImageDrawable(Drawable image){
                boolean before=swapping;swapping=true;
                try{super.setImageDrawable(image);}finally{swapping=before;}
            }
            @Override public void requestLayout(){if(!swapping)super.requestLayout();}
        };
        // A gallery cell needs only its artwork. Text and editing controls are
        // created on demand and retained when GridView recycles a row.
        TextView name,meta,qty,minus,add,cost;
        PressButton plus;
        LinearLayout info,step,caption;
        ValueAnimator controlChange;
        JSONObject card;
        Row(boolean asTile,boolean inPane){
            super(MainActivity.this);
            tile=asTile;companion=inPane;
            setOrientation(tile?VERTICAL:HORIZONTAL);setGravity(Gravity.CENTER_VERTICAL);
            if(!tile){
                // In list view the card face is already a strong boundary.
                // Let spacing separate rows and reserve the fill for actions.
                setPadding(dp(4),dp(4),dp(4),dp(4));
                setMinimumHeight(dp(48));
            }
            interactive(this,tile?8:12);
            art.setOutlineProvider(cardOutline);art.setClipToOutline(true);
            art.setScaleType(ImageView.ScaleType.FIT_XY);
            if(tile){
                // A missing card's caption belongs inside the card back.
                // Extra height here would move the next row and its controls.
                face=new FrameLayout(MainActivity.this){
                    @Override protected void onMeasure(int w,int h){
                        if(art.getVisibility()==VISIBLE)
                            h=MeasureSpec.makeMeasureSpec(Math.round(MeasureSpec.getSize(w)*88f/63),MeasureSpec.EXACTLY);
                        super.onMeasure(w,h);
                    }
                };
                face.addView(art,F,F);
                LinearLayout.LayoutParams frame=new LinearLayout.LayoutParams(F,W);
                frame.gravity=Gravity.CENTER_HORIZONTAL;
                addView(face,frame);
            }else{
                face=null;addView(art,dp(56),dp(78));
            }
            setOnClickListener(v->{if(ready)DeckTools.detail(MainActivity.this,card,side());});
            setOnLongClickListener(v->{
                if(!phone.editor()||!editable||companion)return false;
                editorState.drag(v,card);return true;
            });
        }
        void fitFace(int height){
            if(!tile||companion)return;
            int width=F;
            if(height>0&&art.getVisibility()==VISIBLE&&info!=null&&info.getVisibility()==VISIBLE){
                // Keep the 8 dp gap and full 48 dp action below a proportional face.
                int room=height-list.getPaddingTop()-list.getPaddingBottom()-dp(56);
                int limit=Math.max(dp(64),room*63/88);
                if(limit<list.getColumnWidth())width=limit;
            }
            ViewGroup.LayoutParams params=face.getLayoutParams();
            if(params.width!=width){params.width=width;face.setLayoutParams(params);}
        }
        private void details(){
            if(info!=null)return;
            info=box(true);
            if(tile)addView(info,F,W);
            else addView(info,flex());
        }
        private void labels(){
            if(name!=null)return;
            name=text("",15,INK,true);meta=text("",12,SUB,false);
            name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
            meta.setMaxLines(2);meta.setEllipsize(TextUtils.TruncateAt.END);
            meta.setPadding(0,dp(4),0,0);
            if(tile){
                name.setTextSize(13*fontScale);name.setGravity(Gravity.CENTER);
                meta.setGravity(Gravity.CENTER);meta.setMaxLines(1);meta.setTextSize(11*fontScale);
                caption=box(true);caption.setGravity(Gravity.TOP);
                caption.addView(name,F,W);caption.addView(meta,F,W);
                face.addView(caption,new FrameLayout.LayoutParams(F,W,Gravity.BOTTOM));
                return;
            }
            details();
            info.addView(name,0,new LinearLayout.LayoutParams(F,W));
            info.addView(meta,1,new LinearLayout.LayoutParams(F,W));
            // A fixed column makes costs easy to compare down the catalog.
            cost=text("",13,SUB,false);
            cost.setGravity(Gravity.CENTER);
            cost.setFontFeatureSettings("tnum");
            cost.setMaxLines(2);
            cost.setAutoSizeTextTypeUniformWithConfiguration(10,Math.round(13*fontScale),1,android.util.TypedValue.COMPLEX_UNIT_SP);
            LinearLayout.LayoutParams value=new LinearLayout.LayoutParams(dp(44),W);
            value.setMarginStart(dp(8));addView(cost,value);
        }
        private void describe(){
            labels();
            name.setText(card.optString("name"));
            int price=card.optInt("cost",-1);
            boolean column=!tile&&!phone.editor()&&price>=0&&list.getColumnWidth()>=dp(272);
            if(!tile){
                cost.setVisibility(column?VISIBLE:GONE);
                if(column)cost.setText("Cost\n"+price);
            }
            meta.setText(card.optString("id")+(tile?"":"    "+CatalogTools.optionName(1,card.optString("kind")))
                +(price<0||column?"":"    Cost "+price));
            if(tile){
                boolean back=art.getVisibility()==VISIBLE;
                if(caption.getTag()!=Boolean.valueOf(back)){
                    caption.setTag(back);
                    caption.setBackground(back?pill(PANEL,7):null);
                    int inset=back?dp(4):0;
                    caption.setPadding(inset,inset,inset,inset);
                    name.setMaxLines(back?1:2);
                    // In text-only mode reserve three lines to align buttons.
                    caption.setMinimumHeight(back?0:2*name.getLineHeight()+meta.getLineHeight()+dp(9));
                }
                caption.setVisibility(VISIBLE);
            }
        }
        private void controls(){
            if(step!=null)return;
            details();
            qty=text("",16,INK,true);step=box(false);
            qty.setFontFeatureSettings("tnum");
            minus=stepButton(false,v->change(-1));plus=stepButton(true,v->change(1));
            add=button("Add",v->{
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                change(1);
            });
            qty.setGravity(Gravity.CENTER);qty.setMaxLines(1);
            qty.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            qty.setAutoSizeTextTypeUniformWithConfiguration(10,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            step.setBackground(pill(PANEL,10));
            // Tapping the count or a disabled + should never open the artwork.
            step.setClickable(true);step.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            // Split the available width evenly on either side of the count.
            // List rows cap the stepper so the buttons stay near their value.
            step.addView(minus,new LinearLayout.LayoutParams(0,F,1));
            qty.setMinWidth(dp(tile?12:16));
            qty.setMaxWidth(dp(32));
            step.addView(qty,W,F);
            step.addView(plus,new LinearLayout.LayoutParams(0,F,1));
            add.setBackground(pill(BG,10));
            add.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            add.setPadding(dp(4),0,dp(4),0);
            add.setMinHeight(0);add.setMaxLines(1);
            for(View control:new View[]{step,add}){
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(tile?F:dp(126),dp(48));
                lp.topMargin=dp(8);
                info.addView(control,lp);
            }
        }
        void feedback(int delta){
            if(qty==null||!phone.editor()||!info.isShown())return;
            // Keep the feedback with the quantity, away from the illustration.
            View active=step.getVisibility()==VISIBLE?step:add;
            GradientDrawable rim=pill(Color.TRANSPARENT,10);
            rim.setStroke(dp(2),delta>0?MINT:DANGER);
            flash(active,rim,230);
            boolean copies=step.getVisibility()==VISIBLE;
            if(copies)roll(qty,delta);
            // The first and last copy exchange Add and the stepper. Blend
            // their surfaces without translating or fading either button.
            if(!copies||(delta>0&&"1".contentEquals(qty.getText()))){
                int start=copies?BG:PANEL;
                if(controlChange!=null&&controlChange.isRunning()){
                    start=(int)controlChange.getAnimatedValue();
                    controlChange.end();
                }
                GradientDrawable surface=(GradientDrawable)(copies?step:add).getBackground();
                controlChange=ValueAnimator.ofArgb(start,copies?PANEL:BG);
                controlChange.setDuration(140);controlChange.setInterpolator(ease);
                controlChange.addUpdateListener(v->surface.setColor((int)v.getAnimatedValue()));
                controlChange.start();
            }
        }
        void change(int delta){
            if(!ready||!phone.editor()||!editable)return;
            send(side()?"side":"step",card.optString("id"),delta);
        }
        private void resetFace(View face){
            if(face.getAlpha()==1&&face.getScaleX()==1)return;
            face.animate().cancel();face.setAlpha(1);face.setScaleX(1);face.setScaleY(1);
        }
        void bind(JSONObject item,int columnWidth){
            if(card!=null&&!card.optString("id").equals(item.optString("id"))){
                resetFace(art);
                if(name!=null)resetFace(name);
                if(qty!=null){
                    if(controlChange!=null){controlChange.end();controlChange=null;}
                    step.getOverlay().clear();add.getOverlay().clear();
                    qty.animate().cancel();qty.setAlpha(1);qty.setTranslationY(0);
                    qty.setScaleX(1);qty.setScaleY(1);
                }
            }
            card=item;
            boolean artwork=enabled("showArtwork",true);
            String title=item.optString("name"),number=item.optString("id");
            String key=phone.editor()&&side()?item.optString("sideArt",item.optString("art")):item.optString("art");
            setContentDescription(title+", "+number);
            art.setVisibility(artwork?VISIBLE:GONE);
            if(!tile||!artwork||key.isEmpty())describe();
            else if(caption!=null)caption.setVisibility(GONE);
            boolean buttons=phone.editor()&&editable&&card.optBoolean("playable");
            if(!tile){
                info.setPadding(artwork?dp(12):0,0,0,0);
                // Match the height of a name and metadata, plus the stepper when editing.
                ViewGroup.LayoutParams lp=art.getLayoutParams();
                int width=dp(buttons?72:56);
                if(lp.width!=width){lp.width=width;lp.height=Math.round(width*88f/63);art.setLayoutParams(lp);}
            }
            if(artwork)load(art,key,tile?Math.max(columnWidth,dp(104)):art.getLayoutParams().width,cardBack,tile?this::describe:null);
            else if(art.getTag()!=null)load(art,"",0,null,null);
            if(buttons){
                controls();
                // Keep the count from stealing space from either 48 dp button.
                if(tile){
                    int max=Math.max(dp(12),Math.min(dp(32),columnWidth-2*dp(48)));
                    if(qty.getMaxWidth()!=max)qty.setMaxWidth(max);
                }
                quantity();
            }else if(step!=null){
                step.setVisibility(GONE);add.setVisibility(GONE);
            }
            if(info!=null)info.setVisibility(!tile||buttons?VISIBLE:GONE);
            fitFace(list.getHeight());
        }
        void quantity(){
            if(step==null||!phone.editor()||!editable||!card.optBoolean("playable"))return;
            boolean side=side();
            int q=card.optInt(side?"side":"qty");
            step.setVisibility(q>0?VISIBLE:GONE);
            add.setVisibility(q==0?VISIBLE:GONE);
            boolean canAdd=q<card.optInt(side?"side_limit":"limit");
            String value=Integer.toString(q);
            if(!TextUtils.equals(qty.getText(),value))qty.setText(value);
            copyAvailable(plus,canAdd);
            add.setEnabled(canAdd);add.setAlpha(canAdd?1f:.38f);
            boolean outside=!side&&q==0&&phone.browser.offColor(card.optJSONArray("colors"));
            String action=!canAdd?"Limit":outside?"Add off-color":"Add";
            if(!action.contentEquals(add.getText()))add.setText(action);
            add.setTextColor(outside?GOLD:MINT);
            String deck=side?"side deck":"main deck",name=card.optString("name");
            String count=q+" in "+deck;
            String limit="Copy limit reached for "+name+", "+count;
            if(q==0){
                add.setContentDescription(canAdd?"Add "+name+" to "+deck+(outside?", off-color":""):limit);
            }else{
                minus.setContentDescription("Remove one "+name+", "+count);
                plus.setContentDescription(canAdd?"Add one "+name+", "+count:limit);
            }
        }
    }
    final BaseAdapter adapter=new BaseAdapter(){
        public int getViewTypeCount(){return 2;}
        public int getItemViewType(int i){return grid?0:1;}
        public int getCount(){return phone==null?0:phone.browser.size();}
        public JSONObject getItem(int i){return phone.browser.item(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View old,ViewGroup parent){
            Row r=old==null?new Row(grid,false):(Row)old;r.bind(getItem(i),list.getColumnWidth());return r;
        }
    };
    protected void onResume(){super.onResume();SyncTools.resume(this);updates.resume(this);}
    protected void onPause(){updates.pause(this);super.onPause();}
    protected void onStop(){SyncTools.background(this);super.onStop();}
    protected void onDestroy(){
        LaunchScreen.close(this);
        if(tour!=null)tour.close();
        phone.detach();tools.closePanel();updates.detach(this);search.removeCallbacks(filter);
        for(Dialog dialog:popups)if(dialog.isShowing())dialog.dismiss();
        SyncTools.close(this);images.shutdownNow();super.onDestroy();
    }
}
