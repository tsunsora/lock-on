package app.lockon.rustlab;

import android.app.AlertDialog;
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
    private static JSONObject obj(Object... pairs) {
        JSONObject o=new JSONObject();
        try {for(int i=0;i<pairs.length;i+=2)o.put((String)pairs[i],pairs[i+1]);}
        catch(JSONException bad){throw new IllegalArgumentException(bad);}
        return o;
    }
    private static String value(JSONObject o,String k){return o.isNull(k)?"":o.optString(k);}
    private static String join(JSONArray list,String sep){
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
        return new AlertDialog.Builder(a).setTitle(title).setView(s).setNegativeButton("Cancel",null);
    }
    private static EditText field(MainActivity a,LinearLayout l,String name,String text,boolean multiline){
        TextView label=new TextView(a);label.setText(name);label.setPadding(0,a.dp(8),0,0);l.addView(label);
        EditText input=new EditText(a);input.setSingleLine(!multiline);input.setText(text);
        input.setContentDescription(name);input.setMinHeight(a.dp(48));input.setSelectAllOnFocus(!multiline);
        if(multiline){input.setMinLines(2);input.setMaxLines(6);}
        l.addView(input,-1,-2);return input;
    }
    private static void prompt(MainActivity a,String title,String label,String initial,Consumer<String> done){
        LinearLayout l=panel(a);EditText input=field(a,l,label,initial,false);
        AlertDialog d=form(a,title,l).setPositiveButton("Save",null).show();
        d.getButton(-1).setOnClickListener(v->{
            String name=input.getText().toString().trim();
            if(name.isEmpty()){input.setError("Enter a name");return;}
            done.accept(name);d.dismiss();
        });
    }
    private static void confirm(MainActivity a,String title,String body,String action,Runnable go){
        new AlertDialog.Builder(a).setTitle(title).setMessage(body).setNegativeButton("Cancel",null)
            .setPositiveButton(action,(dialog,i)->go.run()).show();
    }
    static void menu(MainActivity a){
        if(!a.ready)return;
        a.query("library","",0,data->{
            ArrayList<String> actions=new ArrayList<>(Arrays.asList("Edit deck details","Analysis","Practice",
                "Match log","Versions & conflicts","Duplicate","Folders","Delete deck"));
            actions.add("Keep current version");
            if(data.optBoolean("undo"))actions.add("Undo last deletion");
            new AlertDialog.Builder(a).setTitle(a.snapshot.optString("name")).setItems(actions.toArray(new String[0]),(d,i)->{
                switch(i){
                    case 0:metadata(a);break;
                    case 1:analysis(a);break;
                    case 2:Practice.open(a);break;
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
    static void browse(MainActivity a){
        if(!a.ready)return;
        a.query("library","",0,data->{
            LinearLayout panel=panel(a);
            LinearLayout tools=a.box(false);
            JSONArray folders=data.optJSONArray("folders"),rows=data.optJSONArray("rows");
            EditText find=new EditText(a);find.setHint("Search decks, cards, tags or notes");find.setSingleLine();
            find.setMinHeight(a.dp(48));panel.addView(find,-1,-2);
            Spinner folder=new Spinner(a),sort=new Spinner(a),filter=new Spinner(a);
            List<String> all=new ArrayList<>(Arrays.asList("All folders","Unfiled"));all.addAll(Arrays.asList(strings(folders)));
            folder.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,all));
            sort.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,new String[]{"Recent","Name","Deck size","Folder","Games"}));
            filter.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,new String[]{"All","Legal","Draft","Conflicts"}));
            tools.addView(folder,a.flex());tools.addView(filter,a.flex());tools.addView(sort,a.flex());panel.addView(tools,-1,-2);
            GridView list=new GridView(a);
            list.setHorizontalSpacing(a.dp(12));list.setVerticalSpacing(a.dp(5));
            list.setNumColumns(a.grid?Math.max(1,(a.getResources().getDisplayMetrics().widthPixels-a.dp(92))/a.dp(285)):1);
            List<JSONObject> visible=new ArrayList<>();
            class DeckRow extends LinearLayout {
                final ImageView art=new ImageView(a);
                final TextView title=new TextView(a),subtitle=new TextView(a),status=a.text("",12,a.GOLD,true);
                DeckRow(){
                    super(a);setGravity(Gravity.CENTER_VERTICAL);setMinimumHeight(a.dp(68));setPadding(0,a.dp(5),0,a.dp(5));
                    addView(art,a.dp(45),a.dp(62));
                    LinearLayout info=a.box(true);info.setPadding(a.dp(8),0,0,0);
                    title.setTextSize(17);title.setTypeface(null,1);
                    info.addView(title);info.addView(subtitle);info.addView(status);addView(info,a.flex());
                }
                void bind(JSONObject item){
                    String key=value(item,"art");
                    art.setVisibility(key.isEmpty()||!a.enabled("showArtwork",true)?GONE:VISIBLE);
                    a.load(art,key,false);
                    title.setText((item.optInt("index")==a.active?"✓  ":"")+item.optString("name")+(item.optBoolean("conflict")?"  ·  Needs review":""));
                    String f=value(item,"folder");
                    subtitle.setText((f.isEmpty()?"":f+"  ·  ")+item.optInt("main")+" main  ·  "+item.optInt("side")+" side  ·  "+item.optString("score"));
                    boolean legal=item.optBoolean("legal");
                    status.setTextColor(legal?a.MINT:a.GOLD);
                    status.setText((legal?"Legal":"Draft")+"  "+join(item.optJSONArray("colors")," / "));
                }
            }
            BaseAdapter adapter=new BaseAdapter(){
                public int getCount(){return visible.size();}
                public JSONObject getItem(int i){return visible.get(i);}
                public long getItemId(int i){return getItem(i).optInt("index");}
                public View getView(int i,View old,ViewGroup parent){
                    DeckRow row=old==null?new DeckRow():(DeckRow)old;
                    row.bind(getItem(i));return row;
                }
            };
            list.setAdapter(adapter);panel.addView(list,new LinearLayout.LayoutParams(-1,0,1f));
            TextView empty=new TextView(a);empty.setText(data.optBoolean("draft")?"Create a deck or add a card to save your first deck.":"No matching decks");empty.setPadding(0,a.dp(16),0,a.dp(16));panel.addView(empty);list.setEmptyView(empty);
            if(data.optBoolean("undo")) panel.addView(a.button("Undo last deletion",null),-1,-2);
            AlertDialog dialog=new AlertDialog.Builder(a).setTitle("Decks").setView(panel).setPositiveButton("New deck",(d,i)->
                prompt(a,"New deck","Deck name","",s->a.send("new",s,0))).setNeutralButton("Folders",(d,i)->folders(a,folders))
                .setNegativeButton("Close",null).show();
            if(data.optBoolean("undo"))panel.getChildAt(panel.getChildCount()-1).setOnClickListener(v->{dialog.dismiss();a.send("undoDelete","",0);});
            dialog.getWindow().setLayout(-1,-1);
            Runnable refresh=()->{
                visible.clear();
                String text=find.getText().toString().trim().toLowerCase(Locale.ROOT);
                int pos=folder.getSelectedItemPosition(),mode=filter.getSelectedItemPosition();
                for(int i=0;!data.optBoolean("draft")&&i<rows.length();i++){
                    JSONObject o=rows.optJSONObject(i);
                    String f=value(o,"folder");
                    if(pos==1&&!f.isEmpty()||pos>1&&!f.equals(all.get(pos)))continue;
                    if(mode==1&&!o.optBoolean("legal")||mode==2&&o.optBoolean("legal")||mode==3&&!o.optBoolean("conflict"))continue;
                    if(text.isEmpty()||(o.optString("name")+" "+f+" "+o.optString("notes")+" "+o.optString("cards")+" "+join(o.optJSONArray("tags")," ")).toLowerCase(Locale.ROOT).contains(text))visible.add(o);
                }
                int order=sort.getSelectedItemPosition();
                visible.sort((x,y)->order==0?Long.compare(y.optLong("updated"),x.optLong("updated")):
                    order==4?Integer.compare(y.optInt("games"),x.optInt("games")):order==2?Integer.compare(y.optInt("main"),x.optInt("main")):
                    value(x,order==1?"name":"folder").compareToIgnoreCase(value(y,order==1?"name":"folder")));
                adapter.notifyDataSetChanged();
            };
            find.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int i,int c,int n){}
                public void onTextChanged(CharSequence s,int i,int c,int n){}
                public void afterTextChanged(Editable s){refresh.run();}
            });
            AdapterView.OnItemSelectedListener changed=new AdapterView.OnItemSelectedListener(){
                public void onItemSelected(AdapterView<?> p,View v,int i,long id){refresh.run();}
                public void onNothingSelected(AdapterView<?> p){}
            };
            folder.setOnItemSelectedListener(changed);sort.setOnItemSelectedListener(changed);filter.setOnItemSelectedListener(changed);
            list.setOnItemClickListener((parent,v,i,id)->{dialog.dismiss();a.send("switch","",visible.get(i).optInt("index"));});
            refresh.run();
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
        new AlertDialog.Builder(a).setTitle("Folders").setItems(options.toArray(new String[0]),(d,i)->{
            if(i==0){prompt(a,"New folder","Folder name","",s->a.send("folder",obj("name",s).toString(),0));return;}
            String f=options.get(i);
            new AlertDialog.Builder(a).setTitle(f).setItems(new String[]{"Move current deck here","Rename","Remove folder"},(dd,k)->{
                if(k==0)a.send("metadata",obj("name",a.snapshot.optString("name"),"notes",a.snapshot.optString("notes"),"tags",a.snapshot.optJSONArray("tags"),"folder",f).toString(),0);
                if(k==1)prompt(a,"Rename folder","Folder name",f,s->a.send("folder",obj("old",f,"name",s).toString(),0));
                if(k==2)confirm(a,"Remove folder?","Decks in "+f+" will become unfiled.","Remove",()->a.send("folder",obj("old",f).toString(),0));
            }).setNegativeButton("Cancel",null).show();
        }).setNegativeButton("Close",null).show();
    }
    static void analysis(MainActivity a){
        a.query("analysis","",0,data->a.show("Analysis · "+data.optString("rules"),data.optInt("resources")+" resources  ·  "+
            data.optInt("side")+" side\n"+data.optString("score")+"\n\n"+join(data.optJSONArray("lines"),"\n")));
    }
    static void matches(MainActivity a){
        JSONArray matches=a.snapshot.optJSONArray("matches");String[] rows=new String[matches.length()+1];rows[0]="Log a game";
        for(int i=0;i<matches.length();i++){
            JSONObject g=matches.optJSONObject(matches.length()-i-1);
            rows[i+1]=g.optString("result")+"   "+g.optString("opponent")+"\n"+date(g.optLong("playedAt"))+(g.isNull("wentFirst")?"":g.optBoolean("wentFirst")?"  ·  First":"  ·  Second");
        }
        new AlertDialog.Builder(a).setTitle("Match log").setItems(rows,(d,i)->game(a,i==0?new JSONObject():matches.optJSONObject(matches.length()-i))).setNegativeButton("Close",null).show();
    }
    static String date(long time){return DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(new Date(time));}
    static void game(MainActivity a,JSONObject g){
        LinearLayout l=panel(a);Spinner result=new Spinner(a),order=new Spinner(a);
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
    static void versions(MainActivity a){
        a.query("versions","",0,response->{
            boolean conflict=response.optBoolean("conflict");JSONArray all=response.optJSONArray("versions");
            List<JSONObject> items=new ArrayList<>();List<String> labels=new ArrayList<>();
            for(int i=0;i<all.length();i++){
                JSONObject v=all.optJSONObject(i),deck=v.optJSONObject("deck");
                if(conflict!=v.optBoolean("head")||!conflict&&deck.optBoolean("deleted"))continue;
                items.add(v);labels.add((deck.optBoolean("deleted")?"Deleted · ":"")+deck.optString("name")+"\n"+date(v.optLong("time"))+"  ·  "+deck.optJSONArray("matches").length()+" games");
            }
            if(items.isEmpty()){a.show("Versions","Earlier versions appear here after your first edit.");return;}
            new AlertDialog.Builder(a).setTitle(conflict?"Review conflicting versions":"Earlier versions").setItems(labels.toArray(new String[0]),(d,i)->{
                JSONObject row=items.get(i),deck=row.optJSONObject("deck");
                StringBuilder details=new StringBuilder(labels.get(i)).append("\n").append(value(deck,"folder")).append("  ").append(join(deck.optJSONArray("tags"),", ")).append("\n").append(deck.optString("notes")).append("\n\n");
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
            }).setNegativeButton("Close",null).show();
        });
    }
    static void detail(MainActivity a,JSONObject card){
        String id=card.optString("id");a.query("cardInfo",id,0,c->{
            LinearLayout l=panel(a);String kind=c.optString("kind");
            TextView summary=new TextView(a);summary.setText(id+"   ·   "+kind+"   "+join(c.optJSONArray("colors")," / ")+"\n"+
                c.optString("set")+"   "+c.optString("rarity")+"   "+join(c.optJSONArray("traits"),", "));
            l.addView(summary);
            ImageView art=new ImageView(a);art.setAdjustViewBounds(true);l.addView(art,-1,a.dp(255));a.load(art,card.optString("art"),true);
            if(card.optString("art").isEmpty()||!a.enabled("showArtwork",true))art.setVisibility(View.GONE);
            StringBuilder stats=new StringBuilder();
            for(String key:new String[]{"level","cost","ap","hp"})if(!c.isNull(key))stats.append(key.toUpperCase(Locale.ROOT)).append(" ").append(c.optInt(key)).append("   ");
            TextView body=new TextView(a);body.setText(stats+"\n"+c.optString("text")+(c.isNull("link")?"":"\n"+c.optString("link")));body.setTextIsSelectable(true);
            body.setPadding(0,a.dp(8),0,a.dp(10));l.addView(body);
            AlertDialog dialog=form(a,card.optString("name"),l).setNegativeButton("Close",null).create();
            art.setOnClickListener(v->{ImageView image=new ImageView(a);image.setAdjustViewBounds(true);a.load(image,card.optString("art"),true);
                new AlertDialog.Builder(a).setView(image).setPositiveButton("Done",null).show();});
            if(a.editable&&c.optBoolean("playable")){
                JSONArray variants=c.optJSONArray("variants");
                for(int j=0;j<2;j++){
                    final int side=j;
                    JSONObject e=c.optJSONObject(side==0?"main":"side");int count=e==null?0:e.optInt("quantity");
                    LinearLayout steps=a.box(false);
                    TextView section=new TextView(a);section.setText((side==1?"Side":"RESOURCE".equals(kind)?"Resource":"Main")+"  ·  "+count);
                    steps.addView(section,a.flex());
                    String op=side==1?"side":"adjust";
                    TextView minus=a.button("−",v->{dialog.dismiss();a.send(op,id,-1);});
                    minus.setEnabled(count>0);minus.setContentDescription("Remove from "+section.getText());steps.addView(minus);
                    TextView plus=a.button("+",v->{dialog.dismiss();a.send(op,id,1);});
                    plus.setContentDescription("Add to "+section.getText());steps.addView(plus);l.addView(steps,-1,-2);
                    if(count>0){
                        LinearLayout row=a.box(false);
                        row.addView(a.button(side==0?"Move to side":"Move to deck",v->{dialog.dismiss();a.send("move",id,side==0?1:-1);}),a.flex());
                        if(variants.length()>0)row.addView(a.button("Printing",v->{
                            String[] labels=new String[variants.length()+1];labels[0]="Default artwork";
                            for(int p=0;p<variants.length();p++)labels[p+1]=variants.optJSONArray(p).optString(0);
                            new AlertDialog.Builder(a).setTitle("Choose printing").setItems(labels,(d,index)->{
                                dialog.dismiss();a.send("printing",obj("id",id,"printing",index==0?"":labels[index]).toString(),side);
                            }).setNegativeButton("Cancel",null).show();
                        }),a.flex());
                        l.addView(row,-1,-2);
                    }
                }
                boolean cover=id.equals(value(a.snapshot,"coverCard"));
                l.addView(a.button(cover?"Clear cover":"Use as cover",v->{dialog.dismiss();a.send("cover",cover?"":id,0);}),-1,-2);
            }
            dialog.show();
        });
    }
}
