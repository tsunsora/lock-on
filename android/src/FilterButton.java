package app.lockon.rustlab;

import android.graphics.drawable.GradientDrawable;
import android.widget.TextView;

/** Only explicit filters tint the fixed slider icon. */
final class FilterButton {
    final TextView view;
    private final MainActivity a;
    FilterButton(MainActivity owner){
        a=owner;
        view=a.iconButton("sliders","Filters",v->{if(a.ready)a.tools.filters();});
        setActive(false);
    }
    void setActive(boolean active){
        view.setSelected(active);
        view.setContentDescription(active?"Filters, active":"Filters");
        GradientDrawable surface=a.pill(active?a.BLUE:a.PANEL,10);
        if(active)surface.setStroke(Math.max(1,a.dp(1)),a.MINT);
        view.setBackground(surface);
    }
}
