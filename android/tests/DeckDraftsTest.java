package app.lockon.rustlab;

public final class DeckDraftsTest {
    private static void require(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        DeckDrafts drafts=new DeckDrafts();
        DeckDrafts.Entry a=drafts.open("A","r1","original");
        a.edit("unfinished");
        a.position(3,7,120);
        DeckDrafts.Entry b=drafts.open("B","r1","original");
        require(b.text==null);
        b.edit("different draft");
        DeckDrafts.Entry restored=drafts.open("A","r2","concurrent update");
        require(restored.source.equals("r1")&&restored.text.equals("unfinished"));
        require(restored.start==3&&restored.end==7&&restored.scroll==120);
        restored.edit("newer edit");
        a.applied("unfinished");
        require(drafts.open("A","r3","saved").text.equals("newer edit"));
        restored.applied("newer edit");
        require(drafts.open("A","r4","saved").text==null);
        require(drafts.open("B","r1","original").text.equals("different draft"));
        b.clear();
        require(drafts.open("B","r1","original").text==null);
        DeckDrafts.Entry fresh=drafts.open("A","r4","saved");
        fresh.edit("");
        fresh.position(5,5,-10);
        require(fresh.start==0&&fresh.end==0&&fresh.scroll==0);
        require(drafts.open("A","r5","").text==null);
        System.out.println("Deck text drafts passed");
    }
}
