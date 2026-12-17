package app.lockon.rustlab;

import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.view.View;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Use native scrolling and keep the indicator in the space beside the content. */
final class MobileScroll {
    private MobileScroll(){}

    static void style(MainActivity a,View view){
        view.setOverScrollMode(View.OVER_SCROLL_NEVER);
        view.setVerticalScrollBarEnabled(true);
        view.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        view.setScrollBarDefaultDelayBeforeFade(420);
        view.setScrollBarFadeDuration(160);
        if(Build.VERSION.SDK_INT>=29){
            // Android bases the minimum thumb length on the scrollbar width.
            // A transparent inset gives long catalogs a legible, slim thumb.
            int inset=a.dp(4),end=a.dp(2);
            view.setScrollBarSize(2*inset+a.dp(3));
            view.setVerticalScrollbarTrackDrawable(null);
            view.setVerticalScrollbarThumbDrawable(new InsetDrawable(
                a.pill((a.SUB&0xffffff)|0x99000000,2),inset,end,inset,end));
        }else view.setScrollBarSize(a.dp(3));
    }

    static class Panel extends ScrollView {
        Panel(MainActivity a){super(a);style(a,this);}
    }

    static GridView grid(MainActivity a){
        GridView grid=new GridView(a);
        style(a,grid);
        return grid;
    }

    // In sheets the parent already has side padding. Put the thumb there
    // without sacrificing any of the width used for controls or content.
    static void addInGutter(LinearLayout parent,ScrollView panel,int height){
        int space=parent.getPaddingEnd();
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,height,1);
        parent.setClipToPadding(false);
        params.setMarginEnd(-space);
        panel.setPaddingRelative(0,0,space,0);
        parent.addView(panel,params);
    }

    static void toTop(MainActivity a,GridView grid){
        if(grid.getChildCount()==0)return;
        grid.smoothScrollBy(0,0); // Stop an active fling before changing position.
        int first=grid.getFirstVisiblePosition();
        if(!a.motion()||first>=grid.getChildCount()){
            grid.setSelection(0);
        }else if(first==0){
            int dy=grid.getChildAt(0).getTop()-grid.getPaddingTop();
            if(dy<0)grid.smoothScrollBy(dy,140);
        }else grid.smoothScrollToPositionFromTop(0,0,175);
    }
}
