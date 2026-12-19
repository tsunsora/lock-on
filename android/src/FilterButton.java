package app.lockon.rustlab;

/** Only explicit filters tint the fixed slider icon. */
final class FilterButton {
    final MainActivity.PressButton view;
    private final MainActivity a;
    FilterButton(MainActivity owner){
        a=owner;
        view=a.iconButton("sliders","Filters",v->{if(a.ready)a.tools.filters();});
        a.selectionSurface(view,a.PANEL,14,true);
        setActive(false);
    }
    void setActive(boolean active){
        view.setSelected(active);
        view.setContentDescription(active?"Filters, active":"Filters");
        view.setTooltipText(view.getContentDescription());
        view.symbol(a.icon("sliders",active?a.MINT:a.INK));
    }
}
