package app.lockon.rustlab;

import android.graphics.Color;
import android.text.TextUtils;
import android.transition.ChangeBounds;
import android.transition.TransitionManager;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.IntConsumer;
import org.json.*;

import static app.lockon.rustlab.MainActivity.*;

/** Phone deck pages. The activity owns the header, navigation and the active deck. */
final class EditorPages {
    private final MainActivity a;
    private final LinearLayout body;
    private EditorPages(MainActivity owner) {
        a=owner;
        body=column(a);
        body.setPadding(a.dp(16),a.dp(8),a.dp(16),a.dp(16));
    }
    static View page(MainActivity a,String section) {
        if ("TEST".equals(section)) return Practice.page(a);
        EditorPages pages=new EditorPages(a);
        ScrollView scroll=new MobileScroll.Panel(a);
        // Keep the bottom row inside the clip while a short panel folds up.
        scroll.setFillViewport(true);
        scroll.addView(pages.body,F,W);
        switch(section) {
            case "ANALYSIS":
                a.query("analysis","",0,data->{
                    if(pages.body.isAttachedToWindow())pages.analysis(data);
                },error->{
                    if(pages.body.isAttachedToWindow())add(pages.body,empty(a,"Analysis unavailable",error),0);
                });
                break;
            case "MATCHES":
                return pages.matches(scroll);
            case "VERSIONS":
                return pages.history(scroll);
            default: throw new IllegalArgumentException(section);
        }
        return scroll;
    }
    static LinearLayout column(MainActivity a) {
        LinearLayout col=a.box(true);
        col.setGravity(Gravity.TOP);
        return col;
    }
    static LinearLayout tile(MainActivity a) {
        LinearLayout box=column(a);
        box.setBackground(a.pill(PANEL,14));
        int pad=a.dp(14);
        box.setPadding(pad,pad,pad,pad);
        return box;
    }
    static void add(LinearLayout parent,View child,int gap) {
        MainActivity a=(MainActivity)parent.getContext();
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(F,W);
        if(parent.getChildCount()>0)lp.topMargin=a.dp(gap);
        parent.addView(child,lp);
    }
    static void split(LinearLayout row,View child,int gap) {
        MainActivity a=(MainActivity)row.getContext();
        LinearLayout.LayoutParams lp=a.flex();
        if(row.getChildCount()>0)lp.setMarginStart(a.dp(gap));
        row.addView(child,lp);
    }
    static void addSpaced(LinearLayout row,View control) {
        MainActivity a=(MainActivity)row.getContext();
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(W,W);
        lp.setMarginStart(a.dp(8));
        row.addView(control,lp);
    }
    static TextView title(MainActivity a,String text) {
        TextView t=a.heading(text,17);
        t.setMinHeight(a.dp(32));
        return t;
    }
    static LinearLayout tabs(MainActivity a,String[] labels,String[] symbols,int index,IntConsumer select) {
        LinearLayout row=a.box(false);
        int p=a.dp(4);
        row.setPadding(p,p,p,p);
        row.setBackground(a.pill(BG,14));
        for(int i=0;i<labels.length;i++) {
            final int which=i;
            TextView b=a.button(labels[i],v->{
                if(v.isSelected())return;
                styleTabs(a,row,symbols,which);
                select.accept(which);
            });
            b.setMaxLines(2);
            b.setTextSize(14*a.fontScale);
            b.setMinHeight(a.dp(48));
            SelectionMark.tab(a,b);
            b.setPadding(p,0,p,0);
            b.setCompoundDrawablePadding(a.dp(6));
            split(row,b,8);
        }
        styleTabs(a,row,symbols,index);
        return row;
    }
    private static void styleTabs(MainActivity a,LinearLayout row,String[] symbols,int selected) {
        for(int i=0;i<row.getChildCount();i++){
            TextView b=(TextView)row.getChildAt(i);
            boolean active=i==selected;
            int ink=active?MINT:SUB;
            b.setSelected(active);
            b.setTextColor(ink);
            if(symbols!=null)b.setCompoundDrawablesRelative(a.inlineIcon(symbols[i],ink),null,null,null);
        }
    }
    static View empty(MainActivity a,String title,String hint) {
        LinearLayout group=column(a);
        group.setGravity(Gravity.CENTER);
        int pad=a.dp(24);
        group.setPadding(pad,pad,pad,pad);
        TextView heading=a.heading(title,18);
        heading.setGravity(Gravity.CENTER);
        TextView desc=a.text(hint,14,SUB,false);
        desc.setGravity(Gravity.CENTER);
        add(group,heading,0);
        add(group,desc,6);
        return group;
    }
    // Only the expanding panel and its neighbours need new bounds. Avoid
    // walking through the contents of a long match log or version history.
    private void unfold(View panel,View... inside){
        if(!a.motion()||!panel.isLaidOut()||!panel.isShown())return;
        ChangeBounds change=new ChangeBounds();
        change.setDuration(180).setInterpolator(a.ease);
        for(View child:inside)change.addTarget(child);
        int height=0;
        int target=body.indexOfChild(panel),start=target;
        if(expanded!=null)start=Math.min(start,body.indexOfChild(expanded));
        if(start<0)return;
        int screen=body.getRootView().getHeight();
        int top=((View)body.getParent()).getScrollY();
        for(int i=start;i<body.getChildCount();i++){
            View child=body.getChildAt(i);
            if(child!=panel&&child!=expanded&&child.getBottom()<top)continue;
            change.addTarget(child);
            if(child!=panel&&child!=expanded)height+=child.getHeight();
            if(height>screen&&i>=target)break;
        }
        TransitionManager.beginDelayedTransition(body,change);
    }
    private void pilots(String condition){
        String deck=a.editorState.key;
        a.query("matchingPilots",condition,0,data->{
            if(!body.isAttachedToWindow()||!deck.equals(a.editorState.key))return;
            JSONArray choices=data.optJSONArray("pilots");
            if(choices.length()==0){
                a.show("No matching pilots","The current card list has no pilot for "+condition+".");
                return;
            }
            String[] labels=new String[choices.length()];
            for(int i=0;i<labels.length;i++){
                JSONObject p=choices.optJSONObject(i);
                labels[i]=p.optString("name")+"  ·  "+p.optString("id");
            }
            a.alert("Matching pilots").setItems(labels,(d,i)->{
                if(deck.equals(a.editorState.key))DeckTools.detail(a,choices.optJSONObject(i),false);
            }).setNegativeButton("Close",null).show();
        });
    }
    private void pilotGroup(LinearLayout list,String title,String detail,JSONArray rows,boolean stack,boolean lookup){
        if(rows.length()==0)return;
        add(list,a.heading(title,16),20);
        if(!stack){
            LinearLayout labels=a.box(false);
            split(labels,a.text("Unit",13,SUB,true),12);
            split(labels,a.text(detail,13,SUB,true),12);
            add(list,labels,10);
        }
        for(int i=0;i<rows.length();i++){
            JSONObject entry=rows.optJSONObject(i);
            String unit=entry.optString("unit"),pilot=entry.optString("detail");
            LinearLayout pair=a.box(stack);
            pair.setGravity(Gravity.TOP);
            pair.setContentDescription("Unit "+unit+". "+detail+" "+pilot);
            TextView name=a.text(unit,14,INK,stack),match=a.text(pilot,14,stack?SUB:INK,false);
            if(lookup){
                pair.setMinimumHeight(a.dp(48));pair.setGravity(Gravity.CENTER_VERTICAL);
                pair.setContentDescription("Find pilots for "+unit+". "+pilot);
                match.setTextColor(MINT);
                match.setCompoundDrawablesRelative(null,null,a.inlineIcon("chev",MINT),null);
                match.setCompoundDrawablePadding(a.dp(6));
                a.interactive(pair,10);
                pair.setOnClickListener(v->pilots(pilot));
            }
            if(stack){
                add(pair,name,0);
                add(pair,match,3);
            }else{
                split(pair,name,12);
                split(pair,match,12);
            }
            add(list,pair,stack?12:8);
        }
    }
    private void deckIssues(JSONObject data){
        JSONArray errors=data.optJSONArray("errors"),warnings=data.optJSONArray("warnings");
        int e=errors.length(),w=warnings.length(),issues=e+w;
        // The persistent deck header already shows draft status and progress.
        if(issues==0||data.optBoolean("underfilledOnly"))return;
        String first=e>0?errors.optString(0):warnings.optString(0);
        int tint=e>0?DANGER:SUB;
        if(issues==1){
            TextView message=a.text(first,14,tint,false);
            message.setCompoundDrawablePadding(a.dp(8));
            message.setCompoundDrawablesRelative(a.inlineIcon("alert",tint),null,null,null);
            add(body,message,0);
            return;
        }
        String count=(e==0?"":e+(e==1?" error":" errors"))+(e>0&&w>0?" and ":"")
            +(w==0?"":w+(w==1?" warning":" warnings"));
        LinearLayout check=column(a),header=column(a),extra=column(a);
        TextView summary=a.text(count,14,tint,true);
        summary.setCompoundDrawablePadding(a.dp(8));
        summary.setCompoundDrawablesRelative(a.inlineIcon("alert",tint),null,a.inlineIcon("chevd",MINT),null);
        add(header,summary,0);
        add(header,a.text(first,14,INK,false),6);
        header.setMinimumHeight(a.dp(48));
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setFocusable(true);
        header.setContentDescription(count+". "+first+" Show all issues");
        a.interactive(header,12);
        add(check,header,0);
        for(int i=1;i<issues;i++){
            String message=i<e?errors.optString(i):warnings.optString(i-e);
            add(extra,a.text(message,14,i<e?INK:SUB,false),8);
        }
        extra.setVisibility(View.GONE);
        add(check,extra,8);
        header.setOnClickListener(v->{
            boolean show=extra.getVisibility()!=View.VISIBLE;
            unfold(check);
            extra.setVisibility(show?View.VISIBLE:View.GONE);
            summary.setCompoundDrawablesRelative(a.inlineIcon("alert",tint),null,a.inlineIcon(show?"chevu":"chevd",MINT),null);
            v.setContentDescription(count+". "+first+(show?" Collapse issues":" Show all issues"));
        });
        add(body,check,0);
    }
    private void analysis(JSONObject data) {
        deckIssues(data);
        JSONArray links=data.optJSONArray("pilotMatches"),unlinked=data.optJSONArray("pilotRequirements");
        android.content.res.Configuration config=a.getResources().getConfiguration();
        float width=(body.getWidth()>0?body.getWidth()/a.getResources().getDisplayMetrics().density:config.screenWidthDp)-32;
        float textWidth=width/(config.fontScale*a.fontScale);
        boolean large=textWidth<226;
        LinearLayout overview=column(a),stats=a.box(large);
        add(overview,stats,0);
        int[] counts={data.optInt("burst"),data.optInt("blocker"),links.length()};
        String[] labels={"Burst","Blockers","Links"};
        for(int i=0;i<3;i++){
            LinearLayout cell=a.box(!large);
            TextView value=a.heading(""+counts[i],24),label=a.text(labels[i],13,SUB,true);
            value.setGravity(Gravity.CENTER);
            if(!large)label.setGravity(Gravity.CENTER);
            if(i==2&&(links.length()>0||unlinked.length()>0)){
                value.setTextColor(MINT);label.setTextColor(MINT);
                label.setCompoundDrawablesRelative(null,null,a.inlineIcon("chevd",MINT),null);
                cell.setFocusable(true);
                String description=counts[i]+(counts[i]==1?" link. ":" links. ")+unlinked.length()
                    +(unlinked.length()==1?" unit":" units")+" without a matching pilot. ";
                cell.setContentDescription(description+"Show details");
                LinearLayout list=column(a);
                pilotGroup(list,"Missing pilots","Requirement",unlinked,textWidth<280,true);
                pilotGroup(list,"Matched pilots","Pilot",links,textWidth<280,false);
                list.setVisibility(View.GONE);
                add(overview,list,12);
                a.interactive(cell,12);
                cell.setOnClickListener(v->{
                    boolean show=list.getVisibility()!=View.VISIBLE;
                    unfold(overview);
                    list.setVisibility(show?View.VISIBLE:View.GONE);
                    label.setCompoundDrawablesRelative(null,null,a.inlineIcon(show?"chevu":"chevd",MINT),null);
                    v.setContentDescription(description+(show?"Hide":"Show")+" details");
                });
            }
            cell.setPadding(0,a.dp(6),0,a.dp(6));
            if(large){
                cell.addView(label,a.flex());addSpaced(cell,value);
                add(stats,cell,0);
            }else{
                label.setMinHeight(a.dp(20));
                add(cell,value,0);add(cell,label,2);
                split(stats,cell,6);
            }
            if(i==2&&unlinked.length()>0){
                TextView missing=a.text(unlinked.length()+" missing",13,MINT,true);
                missing.setGravity(Gravity.CENTER);
                if(large)addSpaced(cell,missing);else add(cell,missing,2);
            }
        }
        add(body,overview,12);
        JSONObject cost=data.optJSONObject("costs"),level=data.optJSONObject("levels");
        if(cost.length()+level.length()>0){
            LinearLayout panel=column(a),header=a.box(false),summary=column(a),bars=a.box(false);
            // Let a wide level range scroll at large text sizes instead of shrinking the labels.
            HorizontalScrollView curve=new HorizontalScrollView(a);
            curve.setFillViewport(true);
            curve.addView(bars,W,W);
            TextView label=a.text("",13,SUB,true),avg=a.heading("",24);
            add(summary,label,0);add(summary,avg,3);
            boolean stack=textWidth<268||config.fontScale*a.fontScale>1.1f;
            if(stack){
                header.setOrientation(LinearLayout.VERTICAL);
                add(header,summary,0);
            }else header.addView(summary,a.flex());
            IntConsumer update=i->{
                boolean byLevel=i==1;
                label.setText(byLevel?"Average level":"Average cost");
                drawCurve(bars,avg,byLevel?level:cost,byLevel);
                curve.scrollTo(0,0);
            };
            if(cost.length()>0&&level.length()>0){
                View choices=tabs(a,new String[]{"Cost","Level"},null,0,update);
                if(stack)add(header,choices,8);
                else {
                    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(140),W);
                    lp.setMarginStart(a.dp(8));
                    header.addView(choices,lp);
                }
            }
            bars.setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
            add(panel,header,0);add(panel,curve,14);
            add(body,panel,20);
            update.accept(cost.length()==0?1:0);
        }
        LinearLayout legend=column(a);
        distribution(legend,"Card types",data.optJSONObject("types"),large);
        distribution(legend,"Colors",data.optJSONObject("colors"),large);
        if(legend.getChildCount()>0)add(body,legend,24);
    }
    private void drawCurve(LinearLayout row,TextView average,JSONObject data,boolean level) {
        row.removeAllViews();
        int total=0,high=0;
        double sum=0;
        TreeMap<Integer,Integer> values=new TreeMap<>();
        for(Iterator<String> it=data.keys();it.hasNext();) {
            String key=it.next();
            int n=data.optInt(key),v=Integer.parseInt(key),bucket=level?v:Math.min(5,v);
            values.put(bucket,n+values.getOrDefault(bucket,0));
            total+=n;sum+=(double)n*v;
            high=Math.max(high,values.get(bucket));
        }
        average.setText(String.format(Locale.getDefault(),"%.1f",sum/Math.max(1,total)));
        if(values.isEmpty())return;
        int lo=values.firstKey(),hi=values.lastKey();
        if((long)hi-lo<=11)for(long i=lo;i<=hi;i++)values.putIfAbsent((int)i,0);
        // Reserve equal space for the widest count or tick in each column.
        TextView sample=a.text("",12,INK,true);
        int min=a.dp(22);
        for(Map.Entry<Integer,Integer> e:values.entrySet()){
            String key=!level&&e.getKey()==5?"5+":e.getKey().toString();
            min=Math.max(min,(int)Math.ceil(Math.max(sample.getPaint().measureText(key),
                sample.getPaint().measureText(e.getValue().toString())))+a.dp(4));
        }
        // Keep a single value a bar instead of stretching it across the entire chart.
        row.setWeightSum(Math.max(6,values.size()));
        for(Map.Entry<Integer,Integer> e:values.entrySet()){
            int n=e.getValue(),key=e.getKey();
            LinearLayout cell=column(a);
            cell.setGravity(Gravity.BOTTOM);
            TextView count=a.text(n==0?"":""+n,12,n==high?MINT:INK,true);
            count.setGravity(Gravity.CENTER);
            count.setPadding(0,a.dp(4),0,a.dp(4));
            cell.addView(count,F,W);
            View bar=new View(a);bar.setBackgroundColor(n==0?RAISED:MINT);
            if(n>0&&n<high)bar.setAlpha(.62f);
            int h=a.dp(3+Math.round(76f*n/Math.max(1,high)));
            LinearLayout.LayoutParams span=new LinearLayout.LayoutParams(F,h);
            span.setMarginStart(min/4);span.setMarginEnd(min/4);
            cell.addView(bar,span);
            if(a.motion()&&n>0){
                bar.setPivotY(h);bar.setScaleY(.05f);
                bar.animate().scaleY(1).setDuration(180).setInterpolator(a.ease);
            }
            TextView tick=a.text((!level&&key==5)?"5+":""+key,12,SUB,false);
            tick.setGravity(Gravity.CENTER);
            tick.setPadding(0,a.dp(4),0,a.dp(4));
            cell.addView(tick,F,W);
            cell.setContentDescription((level?"Level ":"Cost ")+tick.getText()+", "+n+(n==1?" card":" cards"));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(min,W,1);
            row.addView(cell,lp);
        }
    }
    private void distribution(LinearLayout legend,String caption,JSONObject data,boolean large) {
        Map<String,Integer> items=new TreeMap<>();
        for(Iterator<String> it=data.keys();it.hasNext();){
            String key=it.next();
            if(!key.isEmpty()&&!"RESOURCE".equals(key)&&data.optInt(key)>0)items.put(key,data.optInt(key));
        }
        if(items.isEmpty())return;
        if(items.size()==1){
            Map.Entry<String,Integer> item=items.entrySet().iterator().next();
            String name=item.getKey().substring(0,1)+item.getKey().substring(1).toLowerCase(Locale.ROOT);
            LinearLayout summary=a.box(false);
            summary.addView(a.text(caption,15,INK,true),a.flex());
            addSpaced(summary,a.text(name+"  "+item.getValue(),14,INK,false));
            add(legend,summary,16);
            return;
        }
        add(legend,a.heading(caption,16),24);
        LinearLayout bar=a.box(false);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(F,a.dp(10));lp.topMargin=a.dp(8);
        legend.addView(bar,lp);
        int index=0;
        LinearLayout line=null;
        for(Map.Entry<String,Integer> e:items.entrySet()) {
            int color;
            switch(e.getKey()) {
                case "RED":case "COMMAND":color=0xffdf7070;break;
                case "BLUE":case "UNIT":color=0xff658fe2;break;
                case "GREEN":case "PILOT":color=0xff46ad84;break;
                case "PURPLE":case "BASE":color=0xffa17bd9;break;
                case "WHITE":color=0xffc4cbd4;break;
                default:color=GOLD;
            }
            View part=new View(a);part.setBackgroundColor(color);
            LinearLayout.LayoutParams span=new LinearLayout.LayoutParams(0,F,e.getValue());
            if(index>0)span.setMarginStart(a.dp(2));
            bar.addView(part,span);
            if(large||index%2==0){line=a.box(false);add(legend,line,8);}
            index++;
            String name=e.getKey().substring(0,1)+e.getKey().substring(1).toLowerCase(Locale.ROOT);
            LinearLayout item=a.box(false);
            TextView key=a.text(name,13,INK,false);
            android.graphics.drawable.Drawable dot=a.pill(color,6);dot.setBounds(0,0,a.dp(10),a.dp(10));
            key.setCompoundDrawablesRelative(dot,null,null,null);key.setCompoundDrawablePadding(a.dp(6));
            item.addView(key,a.flex());
            addSpaced(item,a.text(e.getValue().toString(),13,INK,true));
            item.setContentDescription(name+" "+e.getValue());
            split(line,item,24);
        }
        if(!large&&index%2!=0)split(line,new Space(a),24);
        if(a.motion()){
            bar.setPivotX(0);bar.setScaleX(0);
            bar.animate().scaleX(1).setDuration(185).setInterpolator(a.ease);
        }
    }
    private View matches(ScrollView scroll) {
        JSONArray games=a.snapshot.optJSONArray("matches");
        int wins=0,losses=0;
        Map<String,int[]> opponents=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for(int i=0;i<games.length();i++){
            JSONObject g=games.optJSONObject(i);
            int result="WIN".equals(g.optString("result"))?0:"LOSS".equals(g.optString("result"))?1:2;
            if(result==0)wins++;
            if(result==1)losses++;
            String who=g.optString("opponent").trim();
            if(!who.isEmpty())opponents.computeIfAbsent(who,key->new int[3])[result]++;
        }
        if(games.length()==0) {
            add(body,empty(a,"No games yet","Log a result to track your win rate."),0);
        }else{
            LinearLayout record=tile(a),score=a.box(false);
            score.addView(a.heading(Math.round(wins*100f/games.length())+"% wins",21),a.flex());
            addSpaced(score,a.text(wins+"W   "+losses+"L   "+(games.length()-wins-losses)+"D",14,SUB,true));
            add(record,score,0);
            LinearLayout strip=a.box(false);
            for(int i=Math.max(0,games.length()-10);i<games.length();i++){
                String result=games.optJSONObject(i).optString("result");
                TextView item=a.text(result.substring(0,1),12,result.equals("WIN")?MINT:result.equals("LOSS")?DANGER:SUB,true);
                item.setContentDescription(result);
                item.setBackground(a.pill((item.getCurrentTextColor()&0xffffff)|0x19000000,7));item.setGravity(Gravity.CENTER);
                item.setMinHeight(a.dp(30));split(strip,item,4);
            }
            add(record,strip,10);add(body,record,0);
            if(!opponents.isEmpty()){
                LinearLayout by=tile(a);
                TextView heading=a.text("By opponent  ·  "+opponents.size(),14,INK,true);
                heading.setCompoundDrawablesRelative(null,null,a.inlineIcon("chevd",MINT),null);
                heading.setMinHeight(a.dp(24));
                add(by,heading,0);
                LinearLayout names=column(a);
                names.setVisibility(View.GONE);
                add(by,names,8);
                a.interactive(by,14);
                by.setOnClickListener(v->{
                    boolean show=names.getVisibility()==View.GONE;
                    if(show&&names.getChildCount()==0)for(Map.Entry<String,int[]> e:opponents.entrySet()){
                        LinearLayout line=a.box(false);
                        int[] n=e.getValue();
                        line.addView(a.text(e.getKey(),14,INK,false),a.flex());
                        addSpaced(line,a.text(n[0]+"W   "+n[1]+"L   "+n[2]+"D",13,SUB,true));
                        add(names,line,8);
                    }
                    heading.setCompoundDrawablesRelative(null,null,a.inlineIcon(show?"chevu":"chevd",MINT),null);
                    unfold(by);
                    names.setVisibility(show?View.VISIBLE:View.GONE);
                });
                add(body,by,12);
            }
            add(body,title(a,"Games  ·  "+games.length()),14);
            appendRows(games.length(),index->{
                JSONObject g=games.optJSONObject(games.length()-1-index);
                LinearLayout line=a.box(false),details=column(a);
                line.setPadding(a.dp(14),a.dp(12),a.dp(14),a.dp(12));
                line.setBackground(a.pill(PANEL,14));a.interactive(line,14);
                String who=g.optString("opponent"),result=g.optString("result");
                String label=result.equals("WIN")?"Win":result.equals("LOSS")?"Loss":"Draw";
                TextView name=a.text(label+(who.isEmpty()?"":"   ·   "+who),15,INK,true);
                android.graphics.drawable.Drawable dot=a.pill(result.equals("WIN")?MINT:result.equals("LOSS")?DANGER:SUB,5);
                dot.setBounds(0,0,a.dp(9),a.dp(9));
                name.setCompoundDrawablesRelative(dot,null,null,null);name.setCompoundDrawablePadding(a.dp(8));
                name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
                add(details,name,0);
                add(details,a.text(DeckTools.date(g.optLong("playedAt"))+(g.isNull("wentFirst")?"":g.optBoolean("wentFirst")?"   ·   1st":"   ·   2nd"),12,SUB,false),4);
                if(!g.optString("notes").isEmpty())add(details,a.text(g.optString("notes"),13,SUB,false),5);
                line.addView(details,a.flex());
                TextView mark=a.text("",12,SUB,false);
                mark.setCompoundDrawablesRelative(a.inlineIcon("edit",SUB),null,null,null);
                addSpaced(line,mark);
                line.setOnClickListener(v->DeckTools.game(a,g));
                return line;
            });
        }
        LinearLayout form=tile(a),row=a.box(false),buttons=a.box(false);
        AutoCompleteTextView opponent=new AutoCompleteTextView(a);
        opponent.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_dropdown_item_1line,new ArrayList<>(opponents.keySet())));
        opponent.setThreshold(1);
        styleField(opponent,"Opponent");
        EditText note=new EditText(a);styleField(note,"Note");note.setVisibility(View.GONE);
        // Budget for three 48 dp actions, their gaps and the opponent hint.
        // Include Android's text scale as well as the in-app setting.
        boolean compact=a.shortLandscape();
        boolean stack=!compact&&(a.getResources().getDisplayMetrics().widthPixels<a.dp(350)
            ||a.getResources().getConfiguration().fontScale*a.fontScale>1.1f);
        if(stack){
            add(form,opponent,0);row.addView(a.text("Went",14,SUB,true),a.flex());
        }else row.addView(opponent,a.flex());
        TextView first=a.button("1st",null),second=a.button("2nd",null);
        for(TextView choice:new TextView[]{first,second}){
            choice.setTextSize(14*a.fontScale);
            a.stateSurface(choice,a.pill(Color.TRANSPARENT,10),a.pill(FILL,10),android.R.attr.state_selected);
            choice.setOnClickListener(v->{
                boolean selected=!v.isSelected();
                turn(first,choice==first&&selected);turn(second,choice==second&&selected);
            });
            addSpaced(row,choice);
        }
        first.setContentDescription("Went first");
        second.setContentDescription("Went second");
        turn(first,false);turn(second,false);
        TextView edit=a.iconButton("note","Add note",v->{
            boolean show=note.getVisibility()==View.GONE;
            if(a.motion()&&form.isLaidOut()){
                ChangeBounds reveal=new ChangeBounds();
                reveal.addTarget(form).addTarget(buttons).setDuration(160).setInterpolator(a.ease);
                TransitionManager.beginDelayedTransition((ViewGroup)form.getParent(),reveal);
            }
            note.setVisibility(show?View.VISIBLE:View.GONE);
            v.setBackground(a.pill(show||note.length()>0?SELECTED:Color.TRANSPARENT,10));
            if(show)note.requestFocus();
        });
        addSpaced(row,edit);
        add(form,row,8);add(form,note,8);
        for(String name:new String[]{"Win","Loss","Draw"}){
            TextView log=a.button(name,v->{
                if(!a.ready)return;
                JSONObject request=new JSONObject();
                try{
                    request.put("id","").put("opponent",opponent.getText().toString().trim())
                        .put("notes",note.getText().toString().trim()).put("result",name.toUpperCase(Locale.ROOT))
                        .put("wentFirst",first.isSelected()?Boolean.TRUE:second.isSelected()?Boolean.FALSE:JSONObject.NULL);
                }catch(JSONException invalid){a.problem("Could not log game");return;}
                a.apply("match",request.toString(),0,()->a.saved(name+" logged"));
            });
            log.setContentDescription("Record "+name.toLowerCase(Locale.ROOT));
            log.setTextColor("Win".equals(name)?MINT:INK);
            log.setBackground(a.pill(RAISED,10));
            split(buttons,log,8);
        }
        if(compact){
            // Keep the result buttons visible while an expanded note scrolls with the inputs.
            LinearLayout columns=a.box(false),entry=column(a);
            columns.setPadding(a.dp(8),a.dp(4),a.dp(8),a.dp(4));
            int formWidth=Math.min(a.dp(340),Math.max(a.dp(284),a.phone.pageWidth()*3/5));
            columns.addView(entry,new LinearLayout.LayoutParams(formWidth,F));
            form.setPadding(a.dp(8),a.dp(4),a.dp(8),a.dp(4));
            ScrollView fields=new MobileScroll.Panel(a);
            fields.addView(form,F,W);
            entry.addView(fields,new LinearLayout.LayoutParams(F,0,1));
            add(entry,buttons,6);
            columns.addView(scroll,new LinearLayout.LayoutParams(0,F,1));
            body.setPadding(a.dp(12),0,0,0);
            return columns;
        }
        add(form,buttons,12);
        // Keep results within thumb reach. A short viewport scrolls the form with
        // the log so it remains usable when the software keyboard is open.
        LinearLayout shell=column(a);
        shell.addView(scroll,new LinearLayout.LayoutParams(F,0,1));
        LinearLayout.LayoutParams footer=new LinearLayout.LayoutParams(F,W);
        footer.setMargins(a.dp(16),a.dp(8),a.dp(16),a.dp(10));
        shell.addView(form,footer);
        // Reparent after layout. Adding the first form inside onLayout left it
        // unmeasured until the user resized the window.
        Runnable placeForm=()->{
            if(!shell.isAttachedToWindow())return;
            // Keep the focused field in place if the form and a row of
            // history fit above the keyboard, including the footer margins.
            int room=shell.getHeight()-footer.topMargin-footer.bottomMargin;
            boolean pin=room>=form.getHeight()+a.dp(72);
            ViewGroup target=pin?shell:body;
            if(form.getParent()==target)return;
            View focus=form.findFocus();
            ((ViewGroup)form.getParent()).removeView(form);
            LinearLayout.LayoutParams inline=new LinearLayout.LayoutParams(F,W);
            inline.bottomMargin=a.dp(12);
            target.addView(form,pin?1:0,pin?footer:inline);
            if(focus!=null)focus.requestFocus();
            // The log may already be scrolled when the keyboard moves the
            // form to its top. Reveal the form after its new bounds settle.
            if(!pin)form.post(()->{
                if(form.getParent()!=body)return;
                View field=form.findFocus();
                if(field==null||form.getHeight()+body.getPaddingTop()<=scroll.getHeight())
                    scroll.scrollTo(0,0);
                else field.requestRectangleOnScreen(
                    new android.graphics.Rect(0,0,field.getWidth(),field.getHeight()),true);
            });
        };
        View.OnLayoutChangeListener resize=(v,l,t,r,b,ol,ot,or,ob)->{
            if(b-t!=ob-ot){
                shell.removeCallbacks(placeForm);
                shell.post(placeForm);
            }
        };
        form.addOnLayoutChangeListener(resize);
        shell.addOnLayoutChangeListener(resize);
        return shell;
    }
    private void styleField(EditText field,String hint){
        field.setSingleLine();field.setHint(hint);field.setTextColor(INK);field.setHintTextColor(SUB);
        field.setBackground(a.pill(RAISED,10));field.setMinHeight(a.dp(48));
        field.setTextSize(14*a.fontScale);field.setPadding(a.dp(10),0,a.dp(10),0);
    }
    private void turn(TextView field,boolean selected){
        field.setSelected(selected);field.setTextColor(selected?ON_FILL:INK);
    }
    private int count(JSONObject deck,String section) {
        int n=0;
        JSONArray entries=deck.optJSONArray("entries");
        for(int i=0;i<entries.length();i++){
            JSONObject e=entries.optJSONObject(i);
            if(section.equals(e.optString("section")))n+=e.optInt("quantity");
        }
        return n;
    }
    private View history(ScrollView scroll){
        LinearLayout shell=column(a);
        shell.addView(scroll,new LinearLayout.LayoutParams(F,0,1));
        String deck=a.editorState.key;
        a.query("versions",deck,0,data->{
            if(!shell.isAttachedToWindow()||!deck.equals(a.editorState.key)||!deck.equals(data.optString("deckId")))return;
            boolean conflict=data.optBoolean("conflict");
            versions(scroll,data,conflict);
            if(!conflict){
                TextView keep=a.primary("Keep as a version",v->{
                    if(a.ready)a.apply("keepVersion","",0,()->a.saved("Version kept"));
                });
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(F,W);
                lp.setMargins(a.dp(16),a.dp(12),a.dp(16),a.dp(24));
                shell.addView(keep,lp);
            }
        },error->{
            if(shell.isAttachedToWindow()&&deck.equals(a.editorState.key))add(body,empty(a,"Versions unavailable",error),0);
        });
        return shell;
    }
    private LinearLayout expanded;
    private void versions(ScrollView scroll,JSONObject data,boolean conflict){
        int total=data.optInt("total");
        JSONArray rows=data.optJSONArray("versions");
        LinearLayout current=tile(a);
        add(current,a.heading(conflict?"Review conflicting versions":"Current deck",17),0);
        add(current,a.text(count(a.snapshot,"MAIN")+" main  ·  "+count(a.snapshot,"CONSIDERING")+" side",14,SUB,false),4);
        add(body,current,0);
        if(total==0){
            add(current,a.text("Keep a version to compare future edits.",14,SUB,false),10);
            return;
        }
        if(conflict)add(current,a.text("Choose a version to review. Match logs from all versions will be combined.",14,SUB,false),8);
        else {
            JSONArray diff=rows.optJSONObject(0).optJSONArray("changes");
            add(current,a.text("Current deck → version "+total,14,SUB,true),12);
            LinearLayout changes=column(a);
            add(current,changes,8);
            int limit=Math.min(3,diff.length());
            for(int i=0;i<limit;i++)add(changes,a.text(diff.optString(i),14,INK,false),4);
            if(diff.length()>limit){
                TextView more=a.button("Show all "+diff.length()+" changes",null);
                more.setBackground(a.pill(RAISED,10));
                more.setOnClickListener(v->{
                    boolean open=changes.getChildCount()==limit;
                    unfold(current,changes,more);
                    if(open)for(int i=limit;i<diff.length();i++)add(changes,a.text(diff.optString(i),14,INK,false),4);
                    else changes.removeViews(limit,changes.getChildCount()-limit);
                    more.setText(open?"Show fewer":"Show all "+diff.length()+" changes");
                });
                add(current,more,10);
            }
        }
        add(body,title(a,(conflict?"Choose a version":"Earlier versions")+"  ·  "+total),14);
        new VersionList(data,scroll).append(rows);
    }

    // Every page, comparison and confirmation belongs to the original set of heads.
    private final class VersionList {
        final String deck;
        final JSONArray heads;
        final boolean conflict;
        final int total;
        final ScrollView scroll;
        int shown;
        boolean loading;

        VersionList(JSONObject data,ScrollView scroll){
            deck=data.optString("deckId");heads=data.optJSONArray("heads");
            conflict=data.optBoolean("conflict");total=data.optInt("total");
            this.scroll=scroll;
            scroll.setOnScrollChangeListener((view,x,y,oldX,oldY)->{
                if(!loading&&y>oldY&&y+view.getHeight()+a.dp(480)>=body.getHeight())more();
            });
        }
        boolean active(){
            return body.isAttachedToWindow()&&deck.equals(a.editorState.key);
        }
        boolean matches(JSONObject reply){
            JSONArray returned=reply.optJSONArray("heads");
            if(!active()||!deck.equals(reply.optString("deckId"))||returned==null||heads.length()!=returned.length())return false;
            for(int i=0;i<heads.length();i++)if(!heads.optString(i).equals(returned.optString(i)))return false;
            return true;
        }
        void append(JSONArray rows){
            for(int i=0;i<rows.length();i++)add(body,cell(rows.optJSONObject(i),shown++),8);
            if(shown==total)scroll.setOnScrollChangeListener(null);
        }
        void more(){
            loading=true;
            a.query("versionPage",DeckTools.obj("deckId",deck,"heads",heads).toString(),shown,page->{
                if(!matches(page)||shown!=page.optInt("offset"))return;
                append(page.optJSONArray("versions"));
                loading=false;
            },error->{
                if(!active())return;
                a.problem(error);
                add(body,a.button("Retry loading versions",v->{body.removeView(v);more();}),8);
            });
        }
        View cell(JSONObject item,int index){
            LinearLayout cell=tile(a);
            String title=conflict?(item.optBoolean("deleted")?"Deleted · ":"")+item.optString("name"):"Version "+(total-index);
            TextView heading=a.text(title,15,INK,true);
            heading.setCompoundDrawablesRelative(null,null,a.inlineIcon("chev",SUB),null);
            heading.setCompoundDrawablePadding(a.dp(8));
            add(cell,heading,0);
            add(cell,a.text(DeckTools.date(item.optLong("time"))+"   ·   "+item.optInt("main")+" main   ·   "+item.optInt("side")+" side",13,SUB,false),6);
            a.interactive(cell,14);
            cell.setOnClickListener(v->{
                boolean opening=expanded!=cell;
                unfold(cell);
                if(expanded!=null){
                    expanded.removeViewAt(2);
                    expanded.setBackground(a.pill(PANEL,14));
                    ((TextView)expanded.getChildAt(0)).setCompoundDrawablesRelative(null,null,a.inlineIcon("chev",SUB),null);
                    expanded=null;
                }
                if(!opening)return;
                expanded=cell;
                heading.setCompoundDrawablesRelative(null,null,a.inlineIcon("chevd",MINT),null);
                cell.setBackground(a.pill(RAISED,14));
                LinearLayout details=column(a);
                add(cell,details,12);
                String id=item.optString("id");
                String request=DeckTools.obj("deckId",deck,"heads",heads,"id",id).toString();
                if(item.has("changes")){
                    comparison(details,id,request,item.optJSONArray("changes"));
                    return;
                }
                TextView loadingText=a.text("Loading changes…",13,SUB,false);
                add(details,loadingText,0);
                a.query("versionChanges",request,0,reply->{
                    // A collapse and reopen creates a different details view.
                    if(details.getParent()!=cell||!matches(reply)||!id.equals(reply.optString("id")))return;
                    unfold(cell);
                    details.removeView(loadingText);
                    comparison(details,id,request,reply.optJSONArray("changes"));
                },error->{
                    if(active()&&details.getParent()==cell)loadingText.setText(error);
                });
            });
            return cell;
        }
        void comparison(LinearLayout details,String id,String request,JSONArray changes){
            add(details,a.text("Current → selected",13,SUB,true),0);
            for(int k=0;k<changes.length();k++)add(details,a.text(changes.optString(k),14,INK,false),5);
            TextView review=a.primary(conflict?"Review this version":"Restore these cards",button->{
                button.setEnabled(false);
                a.query("versionReview",request,0,reply->{
                    button.setEnabled(true);
                    if(button.isShown()&&details.getParent()==expanded&&matches(reply)&&id.equals(reply.optString("id")))
                        DeckTools.reviewVersion(a,reply,request);
                },error->{
                    button.setEnabled(true);
                    if(button.isShown()&&active())a.problem(error);
                });
            });
            add(details,review,12);
            // Bring short comparisons and their action into view together. For a
            // long diff start at its first change rather than skipping to Restore.
            details.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
                public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob){
                    if(b<=t)return;
                    v.removeOnLayoutChangeListener(this);
                    int shown=Math.min(b-t,scroll.getHeight());
                    v.requestRectangleOnScreen(new android.graphics.Rect(0,0,r-l,shown),!a.motion());
                }
            });
        }
    }

    // Build game rows in batches on approach.
    private void appendRows(int count,java.util.function.IntFunction<View> row){
        ScrollView scroll=(ScrollView)body.getParent();
        class Batch implements Runnable {
            int shown;
            public void run(){
                int end=Math.min(count,shown+32);
                while(shown<end)add(body,row.apply(shown++),8);
                if(shown==count)scroll.setOnScrollChangeListener(null);
            }
        }
        Batch batch=new Batch();
        scroll.setOnScrollChangeListener((view,x,y,oldX,oldY)->{
            if(y>oldY&&y+view.getHeight()+a.dp(480)>=body.getHeight())batch.run();
        });
        batch.run();
    }
}
