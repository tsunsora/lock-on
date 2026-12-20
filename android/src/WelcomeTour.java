package app.lockon.rustlab;

import android.app.Dialog;
import android.content.res.Configuration;
import android.graphics.*;
import android.os.Bundle;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.json.*;
import static android.view.ViewGroup.LayoutParams.*;

/** A replayable tour. The example deck and theme preview stay local to the dialog. */
final class WelcomeTour {
    private static final String[] TITLES={"Lock On","Your card library","Build a deck","Find a card","Sync your devices","Choose a theme"};
    private static final String[] THEMES={"SYSTEM","LIGHT","DARK"};
    private static final int F=MATCH_PARENT,W=WRAP_CONTENT;
    private final MainActivity a;
    private final Dialog dialog;
    private final ScrollView scroll;
    private final LinearLayout page,steps,visual;
    private final TextView title,body,skip,back,next;
    private final String[] art={"","",""};
    private final int width,height,picture,artWidth;
    private int current=-1, copies=1, theme;
    private float startX,startY;
    private boolean swipe;
    private TextView demoCount,quantity,remove,add;
    private View gauge;
    private LinearLayout options;
    private FrameLayout scene;

    Bundle save(){
        Bundle state=new Bundle();
        state.putInt("step",current);
        state.putInt("copies",copies);
        state.putInt("theme",theme);
        return state;
    }
    void close(){dialog.dismiss();}
    private int dp(int n){return a.dp(n);}

    WelcomeTour(MainActivity activity,Bundle state,Runnable onDismiss){
        a=activity;
        Configuration config=a.getResources().getConfiguration();
        boolean split=config.screenHeightDp<480&&config.screenWidthDp>=600;
        int panelWidth=Math.max(232,Math.min(split?672:560,config.screenWidthDp-32));
        // Edge-to-edge Android reports the full display, including the gesture bar.
        // Leave room for the theme controls when instructions wrap at large text sizes.
        int extra=Math.round(Math.max(0,config.fontScale*a.fontScale-1)*300);
        height=Math.min(524+Math.min(112,extra),config.screenHeightDp-(split?72:48));
        artWidth=split?288:panelWidth;
        width=split?panelWidth-artWidth:panelWidth;
        picture=split?Math.min(204,Math.max(144,height-60)):height<440?152:height<496?180:204;
        theme=Math.max(0,Arrays.asList(THEMES).indexOf(a.pref("settings.theme","DARK")));
        if(state!=null){
            theme=state.getInt("theme",theme);
            copies=state.getInt("copies",1);
        }
        showcase();
        dialog=new Dialog(a){
            @Override public boolean dispatchTouchEvent(MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        startX=e.getX();startY=e.getY();swipe=true;break;
                    case MotionEvent.ACTION_POINTER_DOWN:
                    case MotionEvent.ACTION_CANCEL:swipe=false;break;
                    case MotionEvent.ACTION_MOVE:
                        if(Math.abs(e.getY()-startY)>dp(36))swipe=false;
                        break;
                    case MotionEvent.ACTION_UP:
                        float dx=e.getX()-startX;
                        if(!swipe||Math.abs(dx)<dp(64)||Math.abs(e.getY()-startY)>dp(36))break;
                        MotionEvent cancel=MotionEvent.obtain(e);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.dispatchTouchEvent(cancel);cancel.recycle();
                        go(current+(dx<0?1:-1));return true;
                }
                return super.dispatchTouchEvent(e);
            }
        };
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnDismissListener(d->onDismiss.run());
        dialog.setOnKeyListener((d,key,event)->{
            if(key!=KeyEvent.KEYCODE_DPAD_LEFT&&key!=KeyEvent.KEYCODE_DPAD_RIGHT)return false;
            if(event.getAction()==KeyEvent.ACTION_UP)go(current+(key==KeyEvent.KEYCODE_DPAD_RIGHT?1:-1));
            return true;
        });
        LinearLayout panel=a.box(!split);panel.setGravity(Gravity.TOP);
        GradientDrawable surface=a.pill(a.PANEL,22);surface.setStroke(1,(a.SUB&0xffffff)|0x40000000);
        panel.setBackground(surface);panel.setClipToOutline(true);
        // In landscape, keep the illustration and step selector in view while the
        // instructions scroll independently. The practice controls stay reachable.
        LinearLayout content=panel,progress=panel;
        if(split){
            progress=a.box(true);panel.addView(progress,dp(artWidth),F);
            content=a.box(true);panel.addView(content,new LinearLayout.LayoutParams(0,F,1));
        }
        scroll=new MobileScroll.Panel(a);
        content.addView(scroll,new LinearLayout.LayoutParams(F,0,1));
        page=a.box(true);page.setGravity(Gravity.CENTER_HORIZONTAL|(split?Gravity.CENTER_VERTICAL:Gravity.TOP));
        scroll.setFillViewport(split);scroll.addView(page,F,W);
        if(split){
            visual=a.box(true);visual.setBackgroundColor(a.BLUE);
            progress.addView(visual,new LinearLayout.LayoutParams(F,0,1));
        }else visual=page;
        title=a.heading("",width<340?23:26);title.setGravity(Gravity.CENTER);
        title.setPadding(dp(16),dp(16),dp(16),dp(8));
        title.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body=a.text("",16,a.SUB,false);body.setGravity(Gravity.CENTER);
        body.setPadding(dp(20),0,dp(20),dp(10));body.setLineSpacing(0,1.12f);

        steps=a.box(false);steps.setGravity(Gravity.CENTER);
        int gap=Math.min(dp(8),Math.max(0,(dp(artWidth)-TITLES.length*dp(48))/(TITLES.length-1)));
        int strip=TITLES.length*dp(48)+(TITLES.length-1)*gap;
        LinearLayout.LayoutParams row=new LinearLayout.LayoutParams(Math.min(strip,dp(artWidth)),dp(48));
        row.gravity=Gravity.CENTER_HORIZONTAL;
        if(!split)row.topMargin=dp(8);
        progress.addView(steps,row);
        for(int i=0;i<TITLES.length;i++){
            int index=i;
            FrameLayout dot=new FrameLayout(a);
            dot.setContentDescription("Step "+(i+1)+" of "+TITLES.length+", "+TITLES[i]);
            dot.setOnClickListener(v->go(index));dot.setFocusable(true);a.interactive(dot,16);
            dot.addView(new View(a),new FrameLayout.LayoutParams(dp(8),dp(8),Gravity.CENTER));
            LinearLayout.LayoutParams slot=new LinearLayout.LayoutParams(0,F,1);
            if(i>0)slot.setMarginStart(gap);
            steps.addView(dot,slot);
        }
        LinearLayout footer=a.box(false);footer.setPadding(dp(12),dp(8),dp(12),dp(14));
        skip=a.button("Skip",v->dialog.dismiss());skip.setContentDescription("Skip tour");
        back=a.iconButton("back","Previous step",v->go(current-1));back.setBackground(null);
        next=a.primary("Next",v->{if(current==TITLES.length-1)finish();else go(current+1);});
        next.setMaxWidth(dp(width-96));next.setMinWidth(dp(Math.min(110,width-160)));
        footer.addView(skip,W,W);
        footer.addView(new Space(a),a.flex());
        footer.addView(back,dp(48),dp(48));
        EditorPages.addSpaced(footer,next);content.addView(footer,F,W);
        dialog.setContentView(panel);
        Window window=dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));window.setDimAmount(.58f);
        if(!a.motion())window.setWindowAnimations(0);
        go(state==null?0:state.getInt("step"));
        dialog.show();
        window.setLayout(dp(panelWidth),dp(height));
    }

    private void finish(){
        if(!a.ready){a.notice("Please wait for the current change to finish.");return;}
        dialog.dismiss();
        if(!THEMES[theme].equals(a.pref("settings.theme","DARK")))a.tools.change("settings.theme",THEMES[theme],true);
    }
    private void go(int step){
        if(step<0||step>=TITLES.length||step==current)return;
        boolean transitioning=current>=0&&step!=current;
        current=step;
        boolean last=current==TITLES.length-1;
        skip.setVisibility(last?View.GONE:View.VISIBLE);
        back.setVisibility(step>0?View.VISIBLE:View.INVISIBLE);
        next.setText(last?"Start building":"Next");
        next.setCompoundDrawablesRelative(null,null,last?null:a.inlineIcon("chev",next.getCurrentTextColor()),null);
        next.setCompoundDrawablePadding(dp(6));
        for(int i=0;i<steps.getChildCount();i++){
            FrameLayout touch=(FrameLayout)steps.getChildAt(i);
            boolean active=i==current;touch.setSelected(active);
            View mark=touch.getChildAt(0);
            mark.setBackground(a.pill(active?a.MINT:(a.SUB&0xffffff)|0x66000000,4));
            ViewGroup.LayoutParams lp=mark.getLayoutParams();lp.width=dp(active?24:8);mark.setLayoutParams(lp);
            if(active&&transitioning&&a.motion()){
                mark.setScaleX(.45f);mark.animate().scaleX(1).setDuration(170).setInterpolator(a.ease);
            }else{mark.animate().cancel();mark.setScaleX(1);}
        }
        page.removeAllViews();
        if(visual!=page)visual.removeAllViews();
        scene=new FrameLayout(a);
        scene.setBackgroundColor(a.BLUE);
        for(int i=0;i<3;i++){
            View ring=new View(a);GradientDrawable circle=a.pill(Color.TRANSPARENT,256);
            circle.setShape(GradientDrawable.OVAL);
            circle.setStroke(dp(1),(a.MINT&0xffffff)|((42-i*10)<<24));
            ring.setBackground(circle);center(scene,ring,picture+12+i*76,picture+12+i*76,0,0);
        }
        visual.addView(scene,F,visual==page?dp(picture):F);title.setText(TITLES[current]);
        page.addView(title,F,W);page.addView(body,F,W);
        switch(step){
            case 0:
                ImageView brand=new ImageView(a);
                // Render the vector directly at tour size, without a launcher-sized bitmap.
                brand.setImageResource(a.getResources().getIdentifier("lock_on_mark","drawable",a.getPackageName()));
                brand.setScaleType(ImageView.ScaleType.MATRIX);
                brand.setBackground(a.pill(Color.WHITE,32));brand.setClipToOutline(true);
                int logo=Math.min(picture-36,144);
                int side=dp(logo);
                float scale=side*1.4f/brand.getDrawable().getIntrinsicWidth();
                android.graphics.Matrix fit=new android.graphics.Matrix();
                fit.setScale(scale,scale);fit.postTranslate(-side*.2f,-side*.2f);
                brand.setImageMatrix(fit);
                center(scene,brand,logo,logo,0,0);
                body.setText("A deck builder for the Gundam Card Game. Browse cards, build decks and test your opening hand.");
                break;
            case 1:database();break;
            case 2:sampleDeck();break;
            case 3:search();break;
            case 4:devices();break;
            case 5:appearance();break;
        }
        scroll.scrollTo(0,0);
        if(transitioning){
            a.arrive(page);
            if(visual!=page)a.arrive(scene);
        }
    }

    // Resolve just three local printing keys. No network access or saved deck is needed.
    private void showcase(){
        if(!a.enabled("showArtwork",true))return;
        JSONArray list=a.syncCatalog().optJSONArray("printings");
        if(list==null)return;
        try{
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            List<String> highlights=Arrays.asList("ST02-001","ST01-001","ST03-001");
            String[] urls=new String[art.length];
            List<String> fallback=new ArrayList<>();
            for(int i=0;i<list.length();i++){
                JSONObject printing=list.optJSONObject(i);
                if(printing==null||printing.optBoolean("isAlternateArt")||printing.isNull("artworkUrl"))continue;
                int pos=highlights.indexOf(printing.optString("cardNumber"));
                String url=printing.optString("artworkUrl");
                if(url.isEmpty())continue;
                if(pos>=0)urls[pos]=url;
                else if(fallback.size()<3)fallback.add(url);
            }
            for(int pos=0;pos<urls.length;pos++){
                if(urls[pos]==null&&!fallback.isEmpty())urls[pos]=fallback.remove(0);
                if(urls[pos]==null)continue;
                byte[] bytes=hash.digest(urls[pos].getBytes(StandardCharsets.UTF_8));
                StringBuilder key=new StringBuilder(64);
                for(byte b:bytes)key.append(Integer.toHexString((b&255)|256).substring(1));
                art[pos]=key.toString();
            }
        }catch(NoSuchAlgorithmException ignored){/* Bundled backs remain visible. */}
    }
    private void center(FrameLayout parent,View v,int w,int h,int dx,int dy){
        parent.addView(v,new FrameLayout.LayoutParams(dp(w),dp(h),Gravity.CENTER));
        v.setTranslationX(dp(dx));v.setTranslationY(dp(dy));
    }
    private void card(FrameLayout parent,int index,int w,int dx,int dy,int angle){
        FrameLayout plate=new FrameLayout(a);
        plate.setBackground(a.pill(a.PANEL,6));plate.setClipToOutline(true);
        plate.setRotation(angle);plate.setElevation(dp(4));
        center(parent,plate,w,w*88/63,dx,dy);
        int id=a.getResources().getIdentifier("gundam_card_back","drawable",a.getPackageName());
        ImageView image=new ImageView(a);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if(id!=0)image.setBackgroundResource(id);
        plate.addView(image,F,F);
        a.load(image,art[index],false);
    }
    private void database(){
        int w=Math.min((artWidth-54)/3,(picture-42)*63/88);
        for(int i=0;i<3;i++){
            int x=(i-1)*(w+10);
            for(int n=2;n>0;n--){
                View edge=new View(a);
                edge.setBackground(a.pill((a.MINT&0xffffff)|((n==2?54:100)<<24),6));
                center(scene,edge,w-8*n,w*88/63,x,6-5*n);
            }
            card(scene,i,w,x,6,0);
        }
        JSONArray cards=a.syncCatalog().optJSONArray("cards");
        int count=cards==null?0:cards.length();
        body.setText(String.format(Locale.getDefault(),"%,d %s available offline. Check for updates in Card database.",count,count==1?"card is":"cards are"));
        TextView manage=a.button("Card database",v->{if(a.ready)a.tools.database();});
        manage.setCompoundDrawablesRelative(a.inlineIcon("database",a.MINT),null,null,null);
        manage.setCompoundDrawablePadding(dp(8));manage.setPadding(dp(16),0,dp(16),0);
        manage.setBackground(a.pill(a.BLUE,12));page.addView(manage,W,W);
        TextView credit=a.text("Card data from gcg-api (ODbL 1.0). Not affiliated with Bandai. Card names, text and images © Bandai.",12,a.SUB,false);
        credit.setGravity(Gravity.CENTER);credit.setPadding(dp(20),dp(10),dp(20),dp(6));
        page.addView(credit,F,W);
    }
    private void sampleDeck(){
        int w=Math.min((artWidth-186),(picture-38)*63/88);
        card(scene,1,w,-76,0,-5);
        LinearLayout controls=a.box(true);controls.setGravity(Gravity.CENTER);
        controls.setPadding(dp(8),dp(10),dp(8),dp(10));controls.setBackground(a.pill(a.PANEL,14));
        demoCount=a.heading("",18);demoCount.setGravity(Gravity.CENTER);
        controls.addView(demoCount,F,W);
        FrameLayout track=new FrameLayout(a);track.setBackground(a.pill(a.BLUE,3));
        gauge=new View(a);track.addView(gauge,F,F);
        LinearLayout.LayoutParams bar=new LinearLayout.LayoutParams(F,dp(6));bar.setMargins(dp(6),dp(8),dp(6),dp(8));
        controls.addView(track,bar);
        LinearLayout adjust=a.box(false);adjust.setBackground(a.pill(a.BLUE,10));
        quantity=a.text("",16,a.INK,true);quantity.setGravity(Gravity.CENTER);
        quantity.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        remove=a.iconButton("minus","Remove practice copy",v->{if(copies>0){copies--;demo();}});
        add=a.iconButton("plus","Add practice copy",v->{if(copies<4){copies++;demo();}});
        remove.setBackground(null);add.setBackground(null);
        adjust.addView(remove,dp(48),dp(48));adjust.addView(quantity,a.flex());adjust.addView(add,dp(48),dp(48));
        controls.addView(adjust,F,W);center(scene,controls,146,124,w/2+5,0);
        demo();
    }
    private void demo(){
        int count=46+copies;
        demoCount.setText(count+" / 50");quantity.setText(""+copies);
        remove.setEnabled(copies>0);remove.setAlpha(copies>0?1:.4f);
        add.setEnabled(copies<4);add.setAlpha(copies<4?1:.4f);
        int color=count==50?a.GOLD:a.MINT;
        demoCount.setTextColor(color);gauge.setBackground(a.pill(color,3));gauge.setPivotX(0);
        if(a.motion()&&gauge.isAttachedToWindow())gauge.animate().scaleX(count/50f).setDuration(150);
        else gauge.setScaleX(count/50f);
        String test=a.phone.testDestination();
        if(copies<4)body.setText("Tap + to reach 50 in this practice deck. Your saved decks stay unchanged.");
        else body.setText("The gold bar marks 50 cards. "+(test.isEmpty()?
            "Tap a card in your deck to inspect it or choose its artwork.":
            "In your own deck, open "+test+" to try an opening hand."));
    }
    private void search(){
        int w=Math.min(264,artWidth-48);
        TextView field=a.text("Search cards",15,a.SUB,false);
        field.setCompoundDrawablesRelative(a.inlineIcon("search",a.SUB),null,a.inlineIcon("sliders",a.MINT),null);
        field.setPadding(dp(12),0,dp(12),0);field.setCompoundDrawablePadding(dp(8));
        field.setBackground(a.pill(a.PANEL,12));field.setSingleLine();
        center(scene,field,w,44,0,picture/2-36);
        int thumb=Math.min((w-14)/3,(picture-78)*63/88);
        for(int i=0;i<3;i++)card(scene,i,thumb,(i-1)*(thumb+8),-28,0);
        body.setText("Search by name or number in Cards. Narrow the results by color or type, or open Filters to select a level or cost.");
    }
    private void devices(){
        int space=Math.min(84,(artWidth-100)/2);
        for(int i=0;i<3;i++){
            ImageView device=new ImageView(a);int size=i==1?44:76;
            device.setImageDrawable(a.icon(i==0?"phone":i==1?"wifi":"desktop",a.MINT));
            int pad=dp(i==1?6:16);device.setPadding(pad,pad,pad,pad);
            if(i!=1){device.setBackground(a.pill(a.PANEL,18));device.setElevation(dp(3));}
            center(scene,device,size,size,(i-1)*space,0);
        }
        body.setText("Connect your phone and PC to the same Wi-Fi. Pair them in Sync to share decks without an account.");
    }
    private void appearance(){
        String section=a.phone.wide()?"Appearance":"Theme";
        body.setText("System follows your phone’s theme. Adjust colors, text size and motion in Settings → "+section+".");
        options=a.box(false);options.setPadding(dp(4),dp(4),dp(4),dp(4));options.setBackground(a.pill(a.BLUE,14));
        String[] labels={"System","Sky","Twilight"};
        for(int i=0;i<labels.length;i++){
            int index=i;
            TextView option=a.button(labels[i],v->{theme=index;preview();});
            option.setPadding(dp(4),0,dp(4),0);option.setSingleLine();option.setMinHeight(dp(48));
            option.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            EditorPages.split(options,option,8);
        }
        page.addView(options,dp(Math.min(338,width-32)),W);
        int w=Math.min(248,artWidth-48);
        LinearLayout sample=a.box(true);sample.setPadding(dp(14),dp(8),dp(14),dp(10));
        TextView name=a.heading("My decks",17);sample.addView(name,F,W);
        FrameLayout covers=new FrameLayout(a);sample.addView(covers,F,dp(86));
        for(int i=0;i<3;i++)card(covers,i,52,(i-1)*60,0,0);
        center(scene,sample,w,128,0,0);preview();
    }
    private void preview(){
        boolean dark=theme==2||theme==0&&(a.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        LinearLayout sample=(LinearLayout)scene.getChildAt(scene.getChildCount()-1);
        sample.setBackground(a.pill(dark?0xff1d222b:0xfff9fbff,14));
        ((TextView)sample.getChildAt(0)).setTextColor(dark?0xffeef3ff:0xff16243b);
        scene.setBackgroundColor(dark?0xff10141d:0xffd9e6f8);
        for(int i=0;i<options.getChildCount();i++){
            TextView b=(TextView)options.getChildAt(i);b.setSelected(i==theme);
            b.setBackground(i==theme?a.pill(a.PANEL,10):null);b.setTextColor(i==theme?a.MINT:a.SUB);
        }
    }
}
