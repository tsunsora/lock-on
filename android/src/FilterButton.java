package app.lockon.rustlab;

import android.graphics.drawable.GradientDrawable;

/** Only explicit filters tint the fixed slider icon. */
final class FilterButton {
    final MainActivity.PressButton view;
    private final MainActivity a;
    FilterButton(MainActivity owner){
        a=owner;
        view=a.iconButton("sliders","Filters",v->{if(a.ready)a.tools.filters();});
        setActive(false);
    }
    void setActive(boolean active){
        view.setSelected(active);
        view.setContentDescription(active?"Filters, active":"Filters");
        view.setTooltipText(view.getContentDescription());
        view.symbol(a.icon("sliders",active?a.MINT:a.INK));
        GradientDrawable surface=a.pill(active?a.BLUE:a.PANEL,14);
        if(active)surface.setStroke(Math.max(1,a.dp(1)),a.MINT);
        view.setBackground(surface);
    }
}
