package app.lockon.rustlab;

import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Typeface;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.*;
import android.widget.*;
import java.text.DateFormat;
import java.util.*;
import java.util.function.Consumer;
import org.json.*;

/** Deck actions. All committed changes go through Rust and the serial save queue. */
final class DeckTools {
    private static final String SIDE="CONSIDERING";
    static JSONObject obj(Object... pairs) {
        JSONObject o=new JSONObject();
        try {for(int i=0;i<pairs.length;i+=2)o.put((String)pairs[i],pairs[i+1]);}
        catch(JSONException bad){throw new IllegalArgumentException(bad);}
        return o;
    }
    static String value(JSONObject o,String k){return o.isNull(k)?"":o.optString(k);}
    static String join(JSONArray list,String sep){
        StringBuilder s=new StringBuilder();
        for(int i=0;list!=null&&i<list.length();i++){if(i!=0)s.append(sep);s.append(list.optString(i));}
        return s.toString();
    }
    private static String[] strings(JSONArray list){
        String[] names=new String[list.length()];
        for(int i=0;i<names.length;i++)names[i]=list.optString(i);
        return names;
    }
    private static LinearLayout panel(MainActivity a){
        LinearLayout l=a.box(true);l.setGravity(Gravity.START);l.setPadding(a.dp(20),a.dp(8),a.dp(20),a.dp(8));return l;
    }
    private static AlertDialog.Builder form(MainActivity a,String title,LinearLayout l){
        ScrollView s=new MobileScroll.Panel(a);s.addView(l);
        return a.alert(title).setView(s).setNegativeButton("Cancel",null);
    }
    private static EditText field(MainActivity a,LinearLayout l,String name,String text,boolean multiline){
        TextView label=new TextView(a);label.setText(name);label.setPadding(0,a.dp(8),0,0);l.addView(label);
        EditText input=new EditText(a);input.setSingleLine(!multiline);input.setText(text);
        input.setContentDescription(name);input.setMinHeight(a.dp(48));input.setSelectAllOnFocus(!multiline);
        if(multiline){input.setMinLines(2);input.setMaxLines(6);}
        l.addView(input,-1,-2);return input;
    }
    static void prompt(MainActivity a,String title,String label,String initial,Consumer<String> done){
        prompt(a,title,label,initial,done,null,null);
    }
    static void prompt(MainActivity a,String title,String label,String initial,Consumer<String> done,String other,Consumer<String> instead){
        LinearLayout l=panel(a);EditText input=field(a,l,label,initial,false);
        AlertDialog.Builder form=form(a,title,l).setPositiveButton("Save",null);
        if(other!=null)form.setNeutralButton(other,(dialog,i)->instead.accept(input.getText().toString().trim()));
        AlertDialog d=form.show();
        d.getButton(-1).setOnClickListener(v->{
            String name=input.getText().toString().trim();
            if(name.isEmpty()){input.setError("Enter a name");return;}
            done.accept(name);d.dismiss();
        });
    }
    static void confirm(MainActivity a,String title,String body,String action,Runnable go){
        a.alert(title).setMessage(body).setNegativeButton("Cancel",null)
            .setPositiveButton(action,(dialog,i)->go.run()).show();
    }
    static void menu(MainActivity a){
        if(!a.ready)return;
        a.query("library","",0,data->{
            ArrayList<String> actions=new ArrayList<>(Arrays.asList("Duplicate","Folders","Delete deck"));
            if(data.optBoolean("undo"))actions.add("Undo last deletion");
            a.alert(a.snapshot.optString("name")).setItems(actions.toArray(new String[0]),(d,i)->{
                switch(i){
                    case 0:prompt(a,"Duplicate","Deck name",a.snapshot.optString("name")+" (copy)",s->a.send("duplicate",s,0));break;
                    case 1:folders(a,data.optJSONArray("folders"));break;
                    case 2:confirm(a,"Delete this deck?",data.optBoolean("undo")
                        ?"This replaces the last deletion you can undo."
                        :"You can undo this from the My decks menu.","Delete",a::deleteDeck);break;
                    case 3:a.send("undoDelete","",0);break;
                }
            }).setNegativeButton("Close",null).show();
        });
    }
    static void metadata(MainActivity a){
        JSONObject deck=a.snapshot;LinearLayout l=panel(a);
        EditText name=field(a,l,"Deck name",deck.optString("name"),false);
        EditText folder=field(a,l,"Folder",value(deck,"folder"),false);
        EditText tags=field(a,l,"Tags · one per line",join(deck.optJSONArray("tags"),"\n"),true);
        EditText notes=field(a,l,"Notes",deck.optString("notes"),true);
        AlertDialog dialog=form(a,"Deck details",l).setPositiveButton("Save",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            if(name.getText().toString().trim().isEmpty()){name.setError("Enter a name");return;}
            JSONArray labels=new JSONArray();
            for(String t:tags.getText().toString().split("\n"))if(!t.trim().isEmpty())labels.put(t.trim());
            a.send("metadata",obj("name",name.getText().toString(),"folder",folder.getText().toString(),
                "tags",labels,"notes",notes.getText().toString()).toString(),0);dialog.dismiss();
        });
    }
    static void folders(MainActivity a,JSONArray existing){
        List<String> options=new ArrayList<>();options.add("New folder");options.addAll(Arrays.asList(strings(existing)));
        a.alert("Folders").setItems(options.toArray(new String[0]),(d,i)->{
            if(i==0){prompt(a,"New folder","Folder name","",s->a.send("folder",obj("name",s).toString(),0));return;}
            String f=options.get(i);
            a.alert(f).setItems(new String[]{"Move current deck here","Rename","Remove folder"},(dd,k)->{
                if(k==0)a.send("metadata",obj("name",a.snapshot.optString("name"),"notes",a.snapshot.optString("notes"),"tags",a.snapshot.optJSONArray("tags"),"folder",f).toString(),0);
                if(k==1)prompt(a,"Rename folder","Folder name",f,s->a.send("folder",obj("old",f,"name",s).toString(),0));
                if(k==2)confirm(a,"Remove folder?","Decks in "+f+" will become unfiled.","Remove",()->a.send("folder",obj("old",f).toString(),0));
            }).setNegativeButton("Cancel",null).show();
        }).setNegativeButton("Close",null).show();
    }
    static String date(long time){return DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(new Date(time));}
    static void game(MainActivity a,JSONObject g){
        LinearLayout l=panel(a);Spinner result=a.picker("Result"),order=a.picker("Turn order");
        List<String> choices=Arrays.asList("WIN","LOSS","DRAW");
        result.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,choices));
        result.setSelection(Math.max(0,choices.indexOf(g.optString("result"))));
        EditorPages.add(l,result,0);
        order.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,new String[]{"Turn order unknown","Played first","Played second"}));
        order.setSelection(g.isNull("wentFirst")?0:g.optBoolean("wentFirst")?1:2);
        EditorPages.add(l,order,8);
        EditText opponent=field(a,l,"Opponent",g.optString("opponent"),false),notes=field(a,l,"Notes",g.optString("notes"),true);
        AlertDialog.Builder b=form(a,g.has("id")?"Edit game":"Log a game",l).setPositiveButton("Save",(d,i)->a.send("match",obj("id",g.optString("id"),
            "result",result.getSelectedItem(),"opponent",opponent.getText().toString(),"notes",notes.getText().toString(),
            "wentFirst",order.getSelectedItemPosition()==0?JSONObject.NULL:order.getSelectedItemPosition()==1).toString(),0));
        if(g.has("id"))b.setNeutralButton("Remove",(d,i)->confirm(a,"Remove game?",g.optString("result")+"  "+g.optString("opponent"),"Remove",()->a.send("removeMatch",g.optString("id"),0)));
        b.show();
    }
    static void reviewVersion(MainActivity a,JSONObject row,String request){
        boolean conflict=row.optBoolean("conflict");
        JSONObject deck=row.optJSONObject("deck");
        StringBuilder details=new StringBuilder(deck.optBoolean("deleted")?"Deleted · ":"")
            .append(deck.optString("name")).append("\n").append(date(row.optLong("time")))
            .append("  ·  ").append(deck.optInt("games")).append(" games\n")
            .append(value(deck,"folder")).append("  ").append(join(deck.optJSONArray("tags"),", "))
            .append("\n").append(deck.optString("notes")).append("\n\n");
        details.append("Current → selected\n").append(join(row.optJSONArray("changes"),"\n")).append("\n\n");
        JSONArray entries=deck.optJSONArray("entries");
        for(int k=0;k<entries.length();k++){
            JSONObject e=entries.optJSONObject(k);String section=e.optString("section");
            details.append(SIDE.equals(section)?"SIDE":section).append("  ").append(e.optInt("quantity")).append(" × ").append(e.optString("cardNumber")).append(" ").append(value(e,"printingId")).append("\n");
        }
        if(conflict)details.append("\nGame logs from all versions will be combined.");
        else details.append("\nYour current name, folder, notes, tags and match history will be kept.");
        confirm(a,conflict?"Keep this version?":"Restore these cards?",details.toString(),deck.optBoolean("deleted")?"Keep deletion":conflict?"Keep":"Restore",
            ()->a.send(conflict?"resolve":"restoreVersion",request,0));
    }
    private static void detailArt(MainActivity a,ImageView art,JSONObject card,String color){
        String key=card.optString("art");
        a.load(art,key,true);
        art.setVisibility(key.isEmpty()||!a.enabled("showArtwork",true)?View.GONE:View.VISIBLE);
        art.setOnClickListener(v->CardInspect.open(a,card,color));
    }
    /** The preview changes immediately. Serial saves coalesce repeated taps to the latest choice. */
    private static final class Printings {
        final MainActivity a;
        final JSONObject card;
        final String id,color,deck;
        final boolean writable;
        final ImageView art;
        final JSONArray variants,labels;
        final TextView selectedLabel;
        final LinearLayout options,targets;
        final HorizontalScrollView strip;
        final int[] selected=new int[2],saved=new int[2];
        final boolean[] present=new boolean[2];
        int scope=2,preview;
        boolean saving;

        Printings(MainActivity owner,JSONObject row,JSONObject info,ImageView picture,String tint,
                  LinearLayout choices,LinearLayout body,boolean editable,boolean standalone,boolean fromSide){
            a=owner;card=row;id=row.optString("id");color=tint;art=picture;writable=editable;
            deck=a.editorState.key;
            variants=info.optJSONArray("variants");
            labels=info.optJSONArray("labels");
            boolean images=a.enabled("showArtwork",true);
            for(int i=0;i<2;i++){
                JSONObject e=info.optJSONObject(i==0?"main":"side");
                present[i]=e!=null&&e.optInt("quantity")>0;
                String picked=present[i]?value(e,"printingId"):writable?a.preferredPrinting(id,i==1):"";
                for(int j=0;j<variants.length();j++){
                    JSONArray v=variants.optJSONArray(j);
                    if(v.optString(0).equals(picked))selected[i]=j;
                    if(standalone&&v.optString(1).equals(row.optString("art")))preview=j;
                }
                saved[i]=selected[i];
            }
            if(!standalone){
                int section=fromSide||!present[0]&&present[1]?1:0;
                if(selected[0]!=selected[1])scope=section;
                preview=selected[section];
            }
            selectedLabel=a.text("",13,a.MINT,true);
            selectedLabel.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            targets=a.box(false);
            if(writable){
                LinearLayout scopeRow=a.box(false);
                TextView caption=a.text("Artwork",13,a.SUB,true);
                caption.setPadding(0,0,a.dp(10),0);
                scopeRow.addView(caption);
                targets.setBackground(a.pill(a.RAISED,12));targets.setPadding(a.dp(3),a.dp(3),a.dp(3),a.dp(3));
                for(int index:new int[]{2,0,1}){
                    String name=index==2?"Both":index==1?"Side":"RESOURCE".equals(info.optString("kind"))?"Resource":"Main";
                    TextView target=a.button(name,v->{
                        scope=index;show(index==2?preview:selected[index],false);
                    });
                    a.stateSurface(target,a.pill(android.graphics.Color.TRANSPARENT,9),a.pill(a.FILL,9),android.R.attr.state_selected);
                    target.setContentDescription("Artwork for "+(index==2?"both sections":name));
                    target.setPadding(a.dp(3),0,a.dp(3),0);target.setMaxLines(1);
                    target.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                    EditorPages.split(targets,target,8);
                }
                scopeRow.addView(targets,a.flex());
                EditorPages.add(body,scopeRow,12);
            }
            strip=new HorizontalScrollView(a);strip.setOverScrollMode(View.OVER_SCROLL_NEVER);
            strip.setHorizontalScrollBarEnabled(false);strip.setFillViewport(true);
            options=a.box(false);options.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            strip.addView(options,a.W,a.W);
            EditorPages.add(choices,strip,12);
            if(images)EditorPages.add(choices,selectedLabel,5);
            for(int i=0;i<variants.length();i++){
                int index=i;
                JSONArray variant=variants.optJSONArray(i);
                String label=label(i);
                LinearLayout item=a.box(true);item.setGravity(Gravity.CENTER);
                item.setPadding(a.dp(5),a.dp(5),a.dp(5),a.dp(5));
                android.graphics.drawable.GradientDrawable rim=a.pill(a.SELECTED,10);
                rim.setStroke(a.dp(2),a.MINT);
                a.stateSurface(item,a.pill(android.graphics.Color.TRANSPARENT,10),rim,android.R.attr.state_selected);
                item.setContentDescription(label+", "+variant.optString(0));
                item.setFocusable(true);item.setOnClickListener(v->show(index,true));a.interactive(item,10);
                if(images){
                    ImageView thumbnail=new ImageView(a);
                    thumbnail.setBackground(a.pill(a.RAISED,5));thumbnail.setClipToOutline(true);
                    item.addView(thumbnail,a.dp(40),a.dp(56));a.load(thumbnail,variant.optString(1),false);
                }else{
                    TextView name=a.text(label,13,a.INK,false);
                    name.setGravity(Gravity.CENTER);name.setMinHeight(a.dp(38));item.addView(name,a.F,a.W);
                }
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(images?50:106),a.W);
                if(i>0)lp.setMarginStart(a.dp(8));
                options.addView(item,lp);
            }
            show(preview,false);
        }
        String label(int i){
            String label=labels==null||labels.isNull(i)?"":labels.optString(i);
            return !label.isEmpty()?label:i==0?"Standard":variants.optJSONArray(i).optString(0);
        }
        String printing(int index){return index==0?"":variants.optJSONArray(index).optString(0);}
        void show(int index,boolean tapped){
            if(tapped&&writable){
                if(!deck.equals(a.editorState.key)||!a.editable||!a.ready&&!saving)return;
                for(int i=0;i<2;i++)if(scope==2||scope==i){
                    selected[i]=index;
                    if(!present[i])a.choosePrinting(id,i==1,printing(index));
                }
                flush();
            }
            boolean changed=preview!=index;
            preview=index;
            if(changed&&selectedLabel.isShown())a.arrive(selectedLabel);
            selectedLabel.setText(label(index));
            for(int i=0;i<targets.getChildCount();i++){
                TextView b=(TextView)targets.getChildAt(i);
                boolean on=(i==0?2:i-1)==scope;
                b.setSelected(on);b.setTextColor(on?a.ON_FILL:a.INK);
            }
            for(int i=0;i<options.getChildCount();i++){
                View thumb=options.getChildAt(i);
                boolean active=i==index&&(scope!=2||!writable||selected[0]==selected[1]);
                thumb.setSelected(active);
            }
            strip.post(()->{
                View item=options.getChildAt(preview);
                int x=item.getLeft()-(strip.getWidth()-item.getWidth())/2;
                if(tapped&&a.motion())strip.smoothScrollTo(x,0);else strip.scrollTo(x,0);
            });
            String key=variants.optJSONArray(index).optString(1);
            detailArt(a,art,obj("id",id,"name",card.optString("name"),"art",key),color);
            if(changed&&a.motion()){
                art.setAlpha(.65f);art.setScaleX(.98f);art.setScaleY(.98f);
                art.animate().alpha(1).scaleX(1).scaleY(1).setDuration(140).setInterpolator(a.ease);
            }
        }
        void flush(){
            if(!a.ready||!deck.equals(a.editorState.key)||!a.editable)return;
            boolean main=present[0]&&selected[0]!=saved[0],side=present[1]&&selected[1]!=saved[1];
            if(!main&&!side)return;
            int part=main&&side&&selected[0]==selected[1]?2:main?0:1;
            int pick=selected[part==1?1:0];
            saving=true;
            a.apply("printing",obj("id",id,"printing",printing(pick)).toString(),part,()->{
                if(part!=1)saved[0]=pick;
                if(part!=0)saved[1]=pick;
                saving=false;flush();
            });
        }
    }
    // Move related fields as a unit before wrapping the words inside either one.
    private static View detailPair(MainActivity a,int width,View first,View second,boolean spread){
        if(first==null)return second;
        if(second==null)return first;
        int free=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED);
        first.measure(free,free);
        second.measure(free,free);
        boolean stack=first.getMeasuredWidth()+a.dp(12)+second.getMeasuredWidth()>width;
        LinearLayout row=a.box(stack);
        if(stack){
            row.addView(first,a.F,a.W);
            EditorPages.add(row,second,4);
        }else{
            if(spread)row.addView(first,a.flex());else row.addView(first,a.W,a.W);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.W,a.W);
            lp.setMarginStart(a.dp(12));
            row.addView(second,lp);
        }
        return row;
    }
    private static void facts(MainActivity a,LinearLayout body,JSONObject card,int width){
        JSONArray abilities=card.optJSONArray("abilities");
        for(int i=0;abilities!=null&&i<abilities.length();i++){
            JSONObject ability=abilities.optJSONObject(i);
            String title=value(ability,"title"),limit=value(ability,"limit"),cost=value(ability,"cost");
            String description=value(ability,"body");
            if(!title.isEmpty()){
                TextView heading=a.heading(title,16);
                if(android.os.Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
                View qualifier=detailPair(a,width,
                    limit.isEmpty()?null:a.text(limit,13,a.SUB,false),
                    cost.isEmpty()?null:a.text("Cost "+cost,13,a.SUB,false),false);
                EditorPages.add(body,detailPair(a,width,heading,qualifier,true),16);
            }
            String payment=value(ability,"payment");
            if(!payment.isEmpty()){
                // Use one selectable line so longer costs can wrap across the full sheet.
                String label=cost.isEmpty()?"Cost":"Additional cost";
                SpannableString row=new SpannableString(label+"   "+payment);
                row.setSpan(new ForegroundColorSpan(a.SUB),0,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                row.setSpan(new StyleSpan(Typeface.BOLD),0,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                TextView action=a.text("",14,a.INK,false);
                action.setText(row);
                action.setLineSpacing(a.dp(3),1);
                action.setTextIsSelectable(true);
                EditorPages.add(body,action,8);
            }
            if(!description.isEmpty()){
                TextView text=a.text(description,16,a.INK,false);
                text.setLineSpacing(a.dp(4),1);
                text.setTextIsSelectable(true);
                EditorPages.add(body,text,title.isEmpty()?16:8);
            }
        }
        String errata=value(card,"errata");
        if(!errata.isEmpty()){
            TextView printed=a.text(errata,13,a.SUB,false);
            printed.setLineSpacing(a.dp(3),1);printed.setTextIsSelectable(true);
            EditorPages.add(body,printed,16);
        }
        String[] names={"Traits","Zones","Link","Set","Rarity"};
        String[] values={join(card.optJSONArray("traits"),", "),join(card.optJSONArray("zones"),", "),
            value(card,"link").trim(),value(card,"set"),value(card,"rarity")};
        LinearLayout metadata=EditorPages.column(a);
        for(int i=0;i<names.length;i++){
            if(values[i].isEmpty())continue;
            LinearLayout row=a.box(false);row.setGravity(Gravity.TOP);
            TextView label=a.text(names[i],13,a.SUB,true);
            row.addView(label,Math.max(a.dp(72),Math.round(label.getPaint().measureText("Rarity"))+a.dp(12)),a.W);
            TextView info=a.text(values[i],14,a.INK,false);
            info.setTextIsSelectable(true);
            row.addView(info,a.flex());
            EditorPages.add(metadata,row,8);
        }
        if(metadata.getChildCount()>0)EditorPages.add(body,metadata,24);
    }
    private static void numbers(MainActivity a,LinearLayout stats,JSONObject card,int columns){
        String[] keys={"cost","level","ap","hp"},names={"Cost","Level","AP","HP"};
        LinearLayout row=null;
        for(int i=0;i<keys.length;i++)if(!card.isNull(keys[i])){
            if(row==null||row.getChildCount()==columns){
                row=a.box(false);
                EditorPages.add(stats,row,12);
            }
            LinearLayout cell=EditorPages.column(a);
            cell.addView(a.text(names[i],12,a.SUB,false),a.F,a.W);
            EditorPages.add(cell,a.text(""+card.optInt(keys[i]),18,a.INK,true),4);
            EditorPages.split(row,cell,8);
        }
    }
    static void detail(MainActivity a,JSONObject card,boolean fromSide){
        String id=card.optString("id");
        String origin=a.currentPage(),deck=a.editorState.key;
        boolean standalone=origin.equals("CARDS");
        a.query("cardInfo",id,0,c->{
            if(!origin.equals(a.currentPage())||!deck.equals(a.editorState.key))return;
            String kind=c.optString("kind");
            Dialog dialog=new Dialog(a);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            int width=Math.min(a.dp(560),a.getResources().getDisplayMetrics().widthPixels-a.dp(16));
            boolean narrow=width<a.dp(480);
            int maxHeight=a.dp(a.getResources().getConfiguration().screenHeightDp*9/10);
            LinearLayout sheet=new LinearLayout(a){
                @Override protected void onMeasure(int w,int h){
                    int bound=MeasureSpec.getMode(h)==MeasureSpec.UNSPECIFIED?maxHeight:Math.min(maxHeight,MeasureSpec.getSize(h));
                    super.onMeasure(w,MeasureSpec.makeMeasureSpec(bound,MeasureSpec.AT_MOST));
                }
            };
            sheet.setOrientation(LinearLayout.VERTICAL);
            int pad=a.dp(16);
            LinearLayout header=a.box(false),identity=EditorPages.column(a);
            header.setPadding(pad,a.dp(12),a.dp(8),a.dp(12));
            TextView heading=a.heading(card.optString("name"),20);
            // The full printing name distinguishes variants. Give long titles
            // room in portrait and keep the artwork reachable on short screens.
            heading.setMaxLines(maxHeight>=a.dp(480)?4:2);
            heading.setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED);
            heading.setAutoSizeTextTypeUniformWithConfiguration(14,Math.max(15,Math.round(20*a.fontScale)),1,
                android.util.TypedValue.COMPLEX_UNIT_SP);
            heading.setEllipsize(TextUtils.TruncateAt.END);
            identity.addView(heading,a.F,a.W);
            JSONArray colors=c.optJSONArray("colors");
            String color=colors==null?"":colors.optString(0);
            StringBuilder type=new StringBuilder();
            for(int i=0;colors!=null&&i<colors.length();i++){
                if(i>0)type.append(" / ");
                type.append(CatalogTools.optionName(0,colors.optString(i)));
            }
            if(type.length()>0)type.append(' ');
            type.append(CatalogTools.optionName(1,kind));
            TextView subtitle=a.text(type.toString(),13,a.SUB,true);
            if(!color.isEmpty()){
                android.graphics.drawable.GradientDrawable dot=a.pill(CardInspect.edge(color),6);
                dot.setStroke(a.dp(1),(a.INK&0xffffff)|0x38000000);
                dot.setBounds(0,0,a.dp(10),a.dp(10));
                subtitle.setCompoundDrawablesRelative(dot,null,null,null);
                subtitle.setCompoundDrawablePadding(a.dp(6));
            }
            int identityWidth=width-pad-a.dp(8+48+8);
            EditorPages.add(identity,detailPair(a,identityWidth,subtitle,a.text(id,13,a.SUB,false),false),4);
            identity.setPadding(0,0,a.dp(8),0);header.addView(identity,a.flex());
            header.addView(a.closeButton(dialog,false),a.dp(48),a.dp(48));
            sheet.addView(header,a.F,a.W);
            ScrollView scroll=new MobileScroll.Panel(a);
            LinearLayout body=EditorPages.column(a);body.setPadding(pad,0,pad,pad);
            scroll.addView(body,a.F,a.W);
            sheet.addView(scroll,new LinearLayout.LayoutParams(a.F,a.W,1));
            if(narrow){
                dialog.getWindow().setGravity(Gravity.BOTTOM);
                dialog.getWindow().getAttributes().y=a.dp(8);
            }
            dialog.setContentView(sheet);
            dialog.getWindow().setBackgroundDrawable(a.pill(a.PANEL,22));

            LinearLayout hero=a.box(false),stats=EditorPages.column(a);
            ImageView art=new ImageView(a);
            art.setBackground(a.pill(a.RAISED,10));art.setClipToOutline(true);
            art.setContentDescription("Inspect "+card.optString("name"));
            boolean large=a.fontScale*a.getResources().getConfiguration().fontScale>1.2f;
            boolean images=a.enabled("showArtwork",true)&&!card.optString("art").isEmpty();
            int contentWidth=width-2*pad;
            int face=Math.min(a.dp(182),Math.round((contentWidth-pad)*.5f));
            LinearLayout.LayoutParams preview=new LinearLayout.LayoutParams(face,Math.round(face*88f/63));
            preview.setMarginEnd(pad);hero.addView(art,preview);
            hero.addView(stats,a.flex());
            body.addView(hero,a.F,a.W);
            numbers(a,stats,c,images||large?2:4);
            boolean editable=!standalone&&a.editable&&c.optBoolean("playable");
            JSONArray variants=c.optJSONArray("variants");
            if(variants!=null&&variants.length()>1&&(editable||a.enabled("showArtwork",true))){
                new Printings(a,card,c,art,color,stats,body,editable,standalone,fromSide);
            }else detailArt(a,art,card,color);
            if(stats.getChildCount()==0){
                stats.setVisibility(View.GONE);
                preview.setMarginEnd(0);
                hero.setGravity(Gravity.CENTER);
                if(art.getVisibility()==View.GONE)body.removeView(hero);
            }
            facts(a,body,c,contentWidth);
            if(editable){
                // Keep both quantities within thumb reach while the rules and artwork scroll.
                // Each group needs two 48 dp controls and space for a two-digit count.
                boolean stack=width-2*pad<a.dp(16+2*(96+(large?32:28)));
                LinearLayout controls=a.box(stack);
                if(!stack&&maxHeight>=a.dp(330)){
                    View divider=new View(a);divider.setBackgroundColor((a.SUB&0xffffff)|0x38000000);
                    sheet.addView(divider,a.F,a.dp(1));
                    controls.setPadding(pad,a.dp(12),pad,a.dp(12));
                    sheet.addView(controls,a.F,a.W);
                }else{
                    // A short window cannot fit a pinned footer and a usable preview.
                    EditorPages.add(body,controls,14);
                }
                for(int j=0;j<2;j++){
                    final int side=j;
                    JSONObject e=c.optJSONObject(side==0?"main":"side");
                    int count=e==null?0:e.optInt("quantity");
                    String name=side==1?"Side":"RESOURCE".equals(kind)?"Resource":"Main";
                    String op=side==1?"side":"adjust";
                    LinearLayout group=EditorPages.column(a),steps=a.box(false);
                    steps.setBackground(a.pill(a.RAISED,10));
                    TextView section=a.text(name,13,a.SUB,true);section.setGravity(Gravity.CENTER);
                    group.addView(section,a.F,a.W);
                    TextView minus=a.stepButton(false,v->{if(!a.ready)return;dialog.dismiss();a.send(op,id,-1);});
                    minus.setEnabled(count>0);minus.setAlpha(count>0?1f:.45f);
                    minus.setContentDescription("Remove from "+name);steps.addView(minus,a.dp(48),a.dp(48));
                    TextView amount=a.text(""+count,18,a.INK,true);amount.setGravity(Gravity.CENTER);
                    amount.setFontFeatureSettings("tnum");
                    amount.setMaxLines(1);
                    amount.setAutoSizeTextTypeUniformWithConfiguration(10,18,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                    amount.setContentDescription(count+" in "+name);
                    steps.addView(amount,a.flex());
                    MainActivity.PressButton plus=a.stepButton(true,v->{if(!a.ready)return;dialog.dismiss();a.send(op,id,1);});
                    boolean canAdd=count<card.optInt(side==1?"side_limit":"limit",Integer.MAX_VALUE);
                    a.copyAvailable(plus,canAdd);
                    plus.setContentDescription(canAdd?"Add to "+name:"Copy limit reached in "+name);
                    steps.addView(plus,a.dp(48),a.dp(48));
                    EditorPages.add(group,steps,8);
                    if(stack)EditorPages.add(controls,group,10);else EditorPages.split(controls,group,16);
                    if(count>0){
                        TextView move=a.button(side==0?"Move 1 to side deck":"Move 1 to deck",v->{
                            if(!a.ready)return;
                            dialog.dismiss();a.send("move",id,side==0?1:-1);
                        });
                        move.setBackground(a.pill(a.RAISED,14));
                        EditorPages.add(body,move,12);
                    }
                }
                boolean cover=id.equals(value(a.snapshot,"coverCard"));
                TextView use=a.button(cover?"Clear cover":"Use as cover",v->{if(!a.ready)return;dialog.dismiss();a.send("cover",cover?"":id,0);});
                use.setBackground(a.pill(a.RAISED,14));
                EditorPages.add(body,use,8);
            }
            dialog.create();
            a.preparePopup(dialog);
            dialog.getWindow().setLayout(width,a.W);
            dialog.show();
        });
    }
}
