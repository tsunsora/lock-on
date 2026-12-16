package app.lockon.rustlab;

import android.app.AlertDialog;
import android.app.Dialog;
import android.text.*;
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
        ScrollView s=new ScrollView(a);s.addView(l);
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
        LinearLayout l=panel(a);EditText input=field(a,l,label,initial,false);
        AlertDialog d=form(a,title,l).setPositiveButton("Save",null).show();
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
            ArrayList<String> actions=new ArrayList<>(Arrays.asList("Edit deck details","Analysis","Test",
                "Match log","Versions & conflicts","Duplicate","Folders","Delete deck"));
            actions.add("Keep current version");
            if(data.optBoolean("undo"))actions.add("Undo last deletion");
            a.alert(a.snapshot.optString("name")).setItems(actions.toArray(new String[0]),(d,i)->{
                switch(i){
                    case 0:metadata(a);break;
                    case 1:analysis(a);break;
                    case 2:a.openSection("TEST");break;
                    case 3:matches(a);break;
                    case 4:versions(a);break;
                    case 5:prompt(a,"Duplicate","Deck name",a.snapshot.optString("name")+" (copy)",s->a.send("duplicate",s,0));break;
                    case 6:folders(a,data.optJSONArray("folders"));break;
                    case 7:confirm(a,"Delete this deck?",a.snapshot.optString("name")+"\nUndo the latest deletion from Deck actions or Decks.","Delete",()->a.send("deleteDeck","",0));break;
                    case 8:a.apply("keepVersion","",0,()->a.notice("Version kept"));break;
                    case 9:a.send("undoDelete","",0);break;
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
    static void analysis(MainActivity a){a.openSection("ANALYSIS");}
    static void matches(MainActivity a){a.openSection("MATCHES");}
    static void versions(MainActivity a){a.openSection("VERSIONS");}
    static String date(long time){return DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(new Date(time));}
    static void game(MainActivity a,JSONObject g){
        LinearLayout l=panel(a);Spinner result=a.picker("Result"),order=a.picker("Turn order");
        List<String> choices=Arrays.asList("WIN","LOSS","DRAW");
        result.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,choices));
        result.setSelection(Math.max(0,choices.indexOf(g.optString("result"))));l.addView(result,-1,a.dp(48));
        order.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,new String[]{"Turn order unknown","Played first","Played second"}));
        order.setSelection(g.isNull("wentFirst")?0:g.optBoolean("wentFirst")?1:2);l.addView(order,-1,a.dp(48));
        EditText opponent=field(a,l,"Opponent",g.optString("opponent"),false),notes=field(a,l,"Notes",g.optString("notes"),true);
        AlertDialog.Builder b=form(a,g.has("id")?"Edit game":"Log a game",l).setPositiveButton("Save",(d,i)->a.send("match",obj("id",g.optString("id"),
            "result",result.getSelectedItem(),"opponent",opponent.getText().toString(),"notes",notes.getText().toString(),
            "wentFirst",order.getSelectedItemPosition()==0?JSONObject.NULL:order.getSelectedItemPosition()==1).toString(),0));
        if(g.has("id"))b.setNeutralButton("Remove",(d,i)->confirm(a,"Remove game?",g.optString("result")+"  "+g.optString("opponent"),"Remove",()->a.send("removeMatch",g.optString("id"),0)));
        b.show();
    }
    static void reviewVersion(MainActivity a,JSONObject response,JSONObject row){
        boolean conflict=response.optBoolean("conflict");
        JSONObject deck=row.optJSONObject("deck");
        StringBuilder details=new StringBuilder(deck.optBoolean("deleted")?"Deleted · ":"")
            .append(deck.optString("name")).append("\n").append(date(row.optLong("time")))
            .append("  ·  ").append(deck.optJSONArray("matches").length()).append(" games\n")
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
            ()->a.send(conflict?"resolve":"restoreVersion",obj("id",row.optString("id"),"heads",response.optJSONArray("heads")).toString(),0));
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
        final JSONArray variants;
        final LinearLayout options,targets;
        final HorizontalScrollView strip;
        final int[] selected=new int[2],saved=new int[2];
        final boolean[] present=new boolean[2];
        int scope=2,preview;
        boolean saving;

        Printings(MainActivity owner,JSONObject row,JSONObject info,ImageView picture,String tint,
                  LinearLayout body,boolean editable,boolean standalone,boolean fromSide){
            a=owner;card=row;id=row.optString("id");color=tint;art=picture;writable=editable;
            deck=a.openDecks.key;
            variants=info.optJSONArray("variants");
            JSONArray labels=info.optJSONArray("labels");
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
            targets=a.box(false);
            if(writable){
                targets.setBackground(a.pill(a.BLUE,12));targets.setPadding(a.dp(3),a.dp(3),a.dp(3),a.dp(3));
                for(int index:new int[]{2,0,1}){
                    String name=index==2?"Both":index==1?"Side":"RESOURCE".equals(info.optString("kind"))?"Resource":"Main";
                    TextView target=a.button(name,v->{
                        scope=index;show(index==2?preview:selected[index],false);
                    });
                    target.setContentDescription("Artwork for "+(index==2?"both sections":name));
                    target.setPadding(a.dp(3),0,a.dp(3),0);target.setSingleLine();
                    target.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                    targets.addView(target,new LinearLayout.LayoutParams(0,a.dp(42),1));
                }
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.F,a.W);lp.topMargin=a.dp(10);
                body.addView(targets,lp);
            }
            strip=new HorizontalScrollView(a);strip.setHorizontalScrollBarEnabled(false);strip.setFillViewport(true);
            options=a.box(false);options.setGravity(Gravity.CENTER);
            strip.addView(options,a.W,a.W);body.addView(strip,a.F,a.W);
            for(int i=0;i<variants.length();i++){
                int index=i;
                JSONArray variant=variants.optJSONArray(i);
                String label=labels==null||labels.isNull(i)?"":labels.optString(i);
                if(label.isEmpty())label=i==0?"Standard":variant.optString(0);
                LinearLayout item=a.box(true);item.setGravity(Gravity.CENTER);
                item.setPadding(a.dp(4),a.dp(6),a.dp(4),a.dp(6));
                item.setContentDescription(label+", "+variant.optString(0));
                item.setFocusable(true);item.setOnClickListener(v->show(index,true));a.interactive(item,10);
                if(images){
                    ImageView thumbnail=new ImageView(a);
                    item.addView(thumbnail,a.dp(56),a.dp(78));a.load(thumbnail,variant.optString(1),false);
                }
                TextView caption=a.text(label,11,a.INK,false);caption.setGravity(Gravity.CENTER);
                caption.setMaxLines(2);caption.setEllipsize(TextUtils.TruncateAt.END);
                caption.setMinHeight(a.dp(images?24:36));item.addView(caption,a.F,a.W);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(a.dp(82),a.W);
                lp.setMargins(a.dp(3),a.dp(8),a.dp(3),0);options.addView(item,lp);
            }
            show(preview,false);
        }
        String printing(int index){return index==0?"":variants.optJSONArray(index).optString(0);}
        void show(int index,boolean tapped){
            if(tapped&&writable){
                if(!deck.equals(a.openDecks.key)||!a.editable||!a.ready&&!saving)return;
                for(int i=0;i<2;i++)if(scope==2||scope==i){
                    selected[i]=index;
                    if(!present[i])a.choosePrinting(id,i==1,printing(index));
                }
                flush();
            }
            preview=index;
            for(int i=0;i<targets.getChildCount();i++){
                View b=targets.getChildAt(i);
                boolean on=(i==0?2:i-1)==scope;
                b.setSelected(on);b.setBackground(on?a.pill(a.PANEL,9):null);
            }
            for(int i=0;i<options.getChildCount();i++){
                View thumb=options.getChildAt(i);
                boolean active=i==index&&(scope!=2||!writable||selected[0]==selected[1]);
                thumb.setSelected(active);
                if(active){
                    android.graphics.drawable.GradientDrawable rim=a.pill(a.BLUE,10);rim.setStroke(a.dp(2),a.MINT);
                    thumb.setBackground(rim);
                }else thumb.setBackground(null);
            }
            if(!tapped)strip.post(()->{
                View item=options.getChildAt(preview);
                strip.scrollTo(item.getLeft()-(strip.getWidth()-item.getWidth())/2,0);
            });
            String key=variants.optJSONArray(index).optString(1);
            detailArt(a,art,obj("id",id,"name",card.optString("name"),"art",key),color);
        }
        void flush(){
            if(!a.ready||!deck.equals(a.openDecks.key)||!a.editable)return;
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
    static void detail(MainActivity a,JSONObject card,boolean fromSide){
        String id=card.optString("id");
        String origin=a.currentPage(),deck=a.openDecks.key;
        boolean standalone=origin.equals("CARDS");
        a.query("cardInfo",id,0,c->{
            if(!origin.equals(a.currentPage())||!deck.equals(a.openDecks.key))return;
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
            FrameLayout header=new FrameLayout(a);
            TextView heading=a.heading(card.optString("name"),19);
            heading.setGravity(Gravity.CENTER);
            heading.setMaxLines(2);heading.setEllipsize(TextUtils.TruncateAt.END);
            int inset=a.dp(narrow?16:56);
            heading.setPadding(inset,a.dp(12),inset,a.dp(8));
            heading.setMinHeight(a.dp(56));
            header.addView(heading,a.F,a.W);
            if(!narrow)header.addView(a.closeButton(dialog,false),new FrameLayout.LayoutParams(a.dp(48),a.dp(48),Gravity.END|Gravity.CENTER_VERTICAL));
            sheet.addView(header,a.F,a.W);
            ScrollView scroll=new ScrollView(a);
            LinearLayout l=panel(a);l.setPadding(a.dp(16),0,a.dp(16),a.dp(16));
            scroll.addView(l,a.F,a.W);
            sheet.addView(scroll,new LinearLayout.LayoutParams(a.F,a.W,1));
            if(narrow){
                TextView close=a.button("Close",v->dialog.dismiss());close.setBackground(a.pill(a.BLUE,12));
                LinearLayout.LayoutParams foot=new LinearLayout.LayoutParams(a.F,a.W);
                foot.setMargins(a.dp(16),a.dp(8),a.dp(16),a.dp(14));sheet.addView(close,foot);
                dialog.getWindow().setGravity(Gravity.BOTTOM);
                dialog.getWindow().getAttributes().y=a.dp(8);
            }
            dialog.setContentView(sheet);
            dialog.getWindow().setBackgroundDrawable(a.pill(a.PANEL,22));
            TextView summary=a.text(id+"   ·   "+kind+"   "+join(c.optJSONArray("colors")," / ")+"\n"+
                c.optString("set")+"   "+c.optString("rarity")+"   "+join(c.optJSONArray("traits"),", "),13,a.SUB,false);
            summary.setGravity(Gravity.CENTER);
            summary.setPadding(0,0,0,a.dp(10));l.addView(summary,a.F,a.W);
            ImageView art=new ImageView(a);
            int height=Math.max(168,Math.min(standalone?380:255,a.getResources().getConfiguration().screenHeightDp*(standalone?42:27)/100));
            l.addView(art,a.F,a.dp(height));
            StringBuilder stats=new StringBuilder();
            for(String key:new String[]{"level","cost","ap","hp"})if(!c.isNull(key)){
                if(stats.length()>0)stats.append("   ");
                stats.append(key.toUpperCase(Locale.ROOT)).append(" ").append(c.optInt(key));
            }
            if(stats.length()>0){
                TextView values=a.text(stats.toString(),14,a.INK,true);
                values.setGravity(Gravity.CENTER);values.setPadding(0,a.dp(10),0,0);
                l.addView(values,a.F,a.W);
            }
            TextView body=a.text(c.optString("text")+(c.isNull("link")?"":"\n"+c.optString("link")),14,a.INK,false);
            body.setTextIsSelectable(true);
            body.setPadding(0,a.dp(8),0,a.dp(6));l.addView(body,a.F,a.W);
            JSONArray colors=c.optJSONArray("colors");
            String color=colors==null?"":colors.optString(0);
            art.setContentDescription("Inspect "+card.optString("name"));
            boolean editable=!standalone&&a.editable&&c.optBoolean("playable");
            JSONArray variants=c.optJSONArray("variants");
            if(variants!=null&&variants.length()>1&&(editable||a.enabled("showArtwork",true))){
                int at=l.indexOfChild(art)+1;
                LinearLayout chooser=a.box(true);
                l.addView(chooser,at,new LinearLayout.LayoutParams(a.F,a.W));
                new Printings(a,card,c,art,color,chooser,editable,standalone,fromSide);
            }else detailArt(a,art,card,color);
            if(editable){
                for(int j=0;j<2;j++){
                    final int side=j;
                    JSONObject e=c.optJSONObject(side==0?"main":"side");int count=e==null?0:e.optInt("quantity");
                    LinearLayout steps=a.box(false);
                    TextView section=a.text((side==1?"Side":"RESOURCE".equals(kind)?"Resource":"Main")+"  ·  "+count,15,a.INK,true);
                    steps.addView(section,a.flex());
                    String op=side==1?"side":"adjust";
                    TextView minus=a.stepButton(false,v->{if(!a.ready)return;dialog.dismiss();a.send(op,id,-1);});
                    minus.setEnabled(count>0);minus.setAlpha(count>0?1f:.45f);minus.setContentDescription("Remove from "+section.getText());steps.addView(minus,a.dp(48),a.dp(48));
                    TextView plus=a.stepButton(true,v->{if(!a.ready)return;dialog.dismiss();a.send(op,id,1);});
                    plus.setContentDescription("Add to "+section.getText());LinearLayout.LayoutParams add=new LinearLayout.LayoutParams(a.dp(48),a.dp(48));add.leftMargin=a.dp(6);
                    steps.addView(plus,add);
                    LinearLayout.LayoutParams group=new LinearLayout.LayoutParams(a.F,a.W);group.topMargin=a.dp(6);
                    l.addView(steps,group);
                    if(count>0){
                        TextView move=a.button(side==0?"Move 1 to side deck":"Move 1 to deck",v->{
                            if(!a.ready)return;
                            dialog.dismiss();a.send("move",id,side==0?1:-1);
                        });
                        move.setBackground(a.pill(a.BLUE,14));
                        LinearLayout.LayoutParams space=new LinearLayout.LayoutParams(a.F,a.W);
                        space.topMargin=a.dp(6);l.addView(move,space);
                    }
                }
                boolean cover=id.equals(value(a.snapshot,"coverCard"));
                TextView use=a.button(cover?"Clear cover":"Use as cover",v->{if(!a.ready)return;dialog.dismiss();a.send("cover",cover?"":id,0);});
                use.setBackground(a.pill(a.BLUE,14));
                LinearLayout.LayoutParams space=new LinearLayout.LayoutParams(a.F,a.W);
                space.topMargin=a.dp(6);l.addView(use,space);
            }
            dialog.show();
            dialog.getWindow().setLayout(width,a.W);
            if(a.motion()&&art.getVisibility()==View.VISIBLE){
                art.setScaleX(.94f);art.setScaleY(.94f);art.setAlpha(0f);
                art.animate().scaleX(1).scaleY(1).alpha(1).setDuration(190).setInterpolator(a.ease);
            }
        });
    }
}
