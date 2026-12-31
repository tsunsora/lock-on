slint::slint! {
#[edition = "1.19"]
import { TextEdit, Palette as Widgets } from "std-widgets.slint";

import "../assets/lock-on-ui-bold.ttf";
export global Palette {
    // Solid controls. Text and icons use accent, which may need a lighter tone.
    in-out property <color> fill;
    in-out property <color> on-fill;
    in-out property <color> ink;
    in-out property <color> muted;
    in-out property <color> surface;
    in-out property <color> sky-top;
    in-out property <color> sky-bottom;
    in-out property <color> panel;
    in-out property <color> bar;
    in-out property <color> tile;
    in-out property <color> control;
    in-out property <color> selected;
    in-out property <color> thumb;
    in-out property <color> thumb-ink;
    out property <color> line: ink.with-alpha(light ? 16% : 10%);
    out property <color> button: control.mix(ink, 97%);
    out property <color> positive: light ? #126449 : #86dfbe;
    out property <color> highlight: selected.mix(accent, 84%);
    out property <color> danger: light ? #a42937 : #ffb4ab;
    in-out property <color> accent: #99c8ff;
    in-out property <bool> light;
    changed light => { Widgets.color-scheme = self.light ? ColorScheme.light : ColorScheme.dark; }
    in-out property <bool> black;
}
export struct PilotLink { unit:string, condition:string, pilots:string }
export struct Bar {label:string, count:int, fraction:float, offset:float, tint:color}
export struct HistoryRow {title:string,sub:string,local:bool}
export struct Delta {title:string,sub:string,change:string,added:bool}
export struct DeckGroup {label:string, count:int, start:int, size:int}
export struct Ability { title: string, limit: string, cost: string, payment: string, body: string }
export struct OptionRow { label: string, action: string }
export struct SendChoice { label: string, count: int, selected: bool }
export struct ColorDot { letter: string, tint: color }
export struct Tile {
    marks: [ColorDot], other-section:string,
    id: string, title: string, subtitle: string, art: image, tint: color,
    row:int, count: int, limit: int, info: string, tag: string, filled: bool, in-side:bool,
    kind: string, colors: string, cost: string, level: string, ap: string, hp: string,
    caption: string,
}

component Label inherits Text {
    color: Palette.ink;
    font-size: 14px;
    vertical-alignment: center;
    overflow: elide;
}

component Heading inherits Label {
    font-family: "Lock On UI"; font-size: 18px; font-weight: 700;
}
global Layout {
    out property <length> scroll-target: 14px;
    out property <length> scroll-gutter: scroll-target + 10px;
    // Use only for rows whose height is independent of their width.
    public pure function row-width(available: length, content: length, viewport: length) -> length {
        return available - (content > viewport ? Layout.scroll-gutter : 0px);
    }
}

global Motion {
    // Keep edges aligned to the physical display, including fractional DPI.
    in-out property <length> pixel: 1px;
    public pure function snap(v: length) -> length { return round(v / pixel) * pixel; }
    in-out property <bool> reduced;
    in-out property <bool> modal;
    in-out property <bool> card-closing;
    out property <duration> short: reduced ? 0ms : 90ms;
    out property <duration> medium: reduced ? 0ms : 140ms;
    out property <duration> long: reduced ? 0ms : 190ms;
    out property <duration> expand: reduced ? 0ms : 230ms;
}

// A constant hit area keeps cards still as the thumb widens. Only the
// cross-axis size and color animate. Position always follows the viewport.
component ScrollHandle inherits Rectangle {
    in property <bool> horizontal;
    in property <length> viewport;
    in property <length> extent;
    in-out property <length> offset;
    property <length> limit: max(0px, extent - viewport);
    property <length> track: max(0px, (horizontal ? self.width : self.height) - 8px);
    property <length> thumb: Motion.snap(min(track * 0.9, max(min(36px, track / 2),
        track * viewport / max(1px, extent))));
    property <length> travel: max(0px, track - thumb);
    property <length> start: 4px + Motion.snap(travel * clamp(-offset / max(limit, Motion.pixel), 0, 1));
    property <bool> active: hit.has-hover || hit.pressed;
    property <length> thickness: hit.pressed ? 8px : active ? 6px : 4px;
    animate thickness { duration: Motion.short; easing: ease-out; }

    callback grab();
    function scroll-to(distance: length) {
        root.offset = -clamp(distance, 0px, root.limit);
    }
    accessible-role: slider;
    accessible-label: horizontal ? "Horizontal scroll" : "Vertical scroll";
    accessible-orientation: horizontal ? Orientation.horizontal : Orientation.vertical;
    accessible-value: -offset / 1px;
    accessible-value-minimum: 0;
    accessible-value-maximum: limit / 1px;
    accessible-value-step: viewport / 1px;
    accessible-action-increment => { root.scroll-to(-root.offset + root.viewport); }
    accessible-action-decrement => { root.scroll-to(-root.offset - root.viewport); }
    accessible-action-set-value(v) => { if v.is-float() { root.scroll-to(v.to-float() * 1px); } }

    Rectangle {
        width: root.horizontal ? root.track : 2px;
        height: root.horizontal ? 2px : root.track;
        border-radius: 1px;
        background: Palette.ink.with-alpha(12%);
        opacity: root.active ? 1 : 0;
        animate opacity { duration: Motion.short; }
    }
    Rectangle {
        x: root.horizontal ? root.start : (parent.width - self.width) / 2;
        y: root.horizontal ? (parent.height - self.height) / 2 : root.start;
        width: root.horizontal ? root.thumb : root.thickness;
        height: root.horizontal ? root.thickness : root.thumb;
        border-radius: root.thickness / 2;
        background: root.active ? Palette.accent : Palette.muted.with-alpha(64%);
        animate background { duration: Motion.short; }
    }
    hit := TouchArea {
        property <length> position: root.horizontal ? self.mouse-x : self.mouse-y;
        property <bool> dragging;
        property <length> origin;
        property <length> distance;
        property <length> saved-limit;
        function anchor() {
            self.origin = self.position;
            self.distance = -root.offset;
            self.saved-limit = root.limit;
        }
        pointer-event(e) => {
            if e.kind == PointerEventKind.down && e.button == PointerEventButton.left {
                self.dragging = self.position >= root.start && self.position <= root.start + root.thumb;
                if self.dragging {
                    root.grab();
                    self.anchor();
                } else {
                    root.scroll-to(-root.offset + (self.position < root.start ? -root.viewport : root.viewport));
                }
            } else if e.kind == PointerEventKind.up || e.kind == PointerEventKind.cancel {
                self.dragging = false;
            }
        }
        moved => {
            if self.pressed && self.dragging && root.travel > 0px {
                // A virtual list can refine its height while being dragged.
                if root.limit != self.saved-limit { self.anchor(); }
                root.scroll-to(self.distance + (self.position - self.origin) / root.travel * root.limit);
            }
        }
        scroll-event(e) => {
            let delta = root.horizontal && e.delta-x != 0px ? e.delta-x : e.delta-y;
            if delta == 0px { return reject; }
            root.scroll-to(-root.offset - delta);
            accept
        }
    }
}

component ScrollView inherits Rectangle {
    callback grab-vertical();
    out property <length> visible-width <=> view.width;
    out property <length> visible-height <=> view.height;
    in-out property <length> content-width <=> view.content-width;
    in-out property <length> content-height <=> view.content-height;
    in-out property <length> content-x <=> view.content-x;
    in-out property <length> content-y <=> view.content-y;
    in property <bool> mouse-drag-pan-enabled;
    // A focused row must fit between both edges, including after a resize.
    public function reveal-row(top: length, extent: length) {
        root.content-y = clamp(root.content-y, -top, min(0px, root.visible-height - top - extent));
    }
    property <bool> vertical: content-height > visible-height;
    property <bool> horizontal: content-width > visible-width;
    view := Flickable {
        width: parent.width; height: parent.height;
        mouse-drag-pan-enabled: root.mouse-drag-pan-enabled;
        @children
    }
    if root.vertical: ScrollHandle {
        grab => { root.grab-vertical(); }
        x: parent.width - self.width; y: 0px; width: Layout.scroll-target;
        height: parent.height - (root.horizontal ? Layout.scroll-target : 0px);
        viewport: root.visible-height; extent: root.content-height; offset <=> root.content-y;
    }
    if root.horizontal: ScrollHandle {
        x: 0px; y: parent.height - self.height; height: Layout.scroll-target;
        width: parent.width - (root.vertical ? Layout.scroll-target : 0px);
        horizontal: true;
        viewport: root.visible-width; extent: root.content-width; offset <=> root.content-x;
    }
}

// Slint recognizes ListView and its viewport properties for row virtualization.
component ListView inherits ScrollView {
    accessible-role: list;
    accessible-orientation: Orientation.vertical;
    @children
}

// A zero-width focus scope participates in Tab traversal without taking pointer
// input from a surrounding Flickable. Modal overlays suspend page shortcuts.
component ButtonKeys inherits FocusScope {
    x: 0px; width: 0px;
    in property <bool> available: true;
    in property <bool> in-modal;
    in property <bool> has-menu;
    callback open-menu();
    enabled: root.available && !Motion.card-closing && (!Motion.modal || root.in-modal);
    callback activate();
    key-pressed(e) => {
        if (self.enabled && self.has-menu && e.modifiers.shift && e.text == Key.F10) {
            root.open-menu();
            return accept;
        }
        if (self.enabled && (e.text == Key.Space || e.text == Key.Return)) {
            root.activate();
            return accept;
        }
        return reject;
    }
}

component FocusLine inherits Rectangle {
    border-width: 2px;
    border-color: Palette.accent;
    border-radius: 8px;
}

// One-shot transitions keep scrolling and pointer geometry independent of animation.
component Arrival inherits Rectangle {
    property <bool> ready;
    in property <float> exit-progress;
    property <float> entry-scale: ready || Motion.reduced ? 1 : 0.97;
    transform-scale: entry-scale * (1 - 0.03 * exit-progress);
    animate entry-scale { duration: Motion.long; easing: cubic-bezier(0.2, 0, 0, 1); }
    Timer { interval: 1ms; running: !root.ready; triggered => { root.ready = true; } }
    opacity: ready || Motion.reduced ? 1 : 0;
    animate opacity { duration: Motion.medium; easing: cubic-bezier(0.2, 0, 0, 1); }
    out property <length> rise: ready || Motion.reduced ? 0px : 12px;
    animate rise { duration: Motion.expand; easing: cubic-bezier(0.45, 0, 0, 1); }
}

// Match Android's launch surface. Only the light spreads, and the entire
// surface dissolves as one layer so the mark never moves over live controls.
component Launch inherits Rectangle {
    in property <bool> painted;
    callback done();
    // Windows has no system splash. Let the first frame stay visible through
    // the native window entrance before starting the same reveal as Android.
    property <bool> revealing;
    Timer {
        interval: 260ms;
        running: root.painted && !root.revealing;
        triggered => { root.revealing = true; }
    }
    property <duration> duration: 420ms;
    property <float> progress: revealing ? 1 : 0;
    animate progress { duration: root.duration; easing: cubic-bezier(0.4, 0, 0.2, 1); }
    Timer { interval: root.duration; running: root.revealing; triggered => { root.done(); } }
    property <length> glow: 120px + 104px * progress;
    opacity: 1 - progress;
    background: @radial-gradient(circle root.glow, Palette.surface.mix(Palette.accent, 84%), Palette.surface);
    Image {
        source: @image-url("../assets/lock-on-window.png");
        width: 96px; height: self.width;
        x: Motion.snap((root.width - self.width) / 2);
        y: Motion.snap((root.height - self.height) / 2);
    }
}

// Align the stroke canvas to physical pixels, including at fractional DPI.
component Glyph inherits Rectangle {
    in property <image> source;
    in property <color> colorize: Palette.ink;
    in property <length> size: 18px;
    width: Motion.snap(size);
    Image {
        width: root.width; height: self.width;
        y: Motion.snap((parent.height - self.height) / 2);
        source: root.source; colorize: root.colorize;
    }
}

component DownArrow inherits Glyph {
    size: 16px;
    source: @image-url("../assets/chevd.svg");
}

component IconHint inherits Rectangle {
    in property <string> label;
    width: message.preferred-width + 20px; height: 30px;
    background: Palette.control; border-color: Palette.line; border-width: 1px; border-radius: 7px;
    message := Label { x: 10px; text: root.label; font-size: 13px; font-weight: 500; }
}

component Action inherits Rectangle {
    in property <bool> in-modal;
    in property <image> glyph;
    in property <bool> plain;
    in property <bool> icon-only;
    in property <bool> quiet;
    in property <length> icon-size: 18px;
    in property <length> type-size: 14px;
    in property <bool> leading;
    in property <color> ink: root.prominent ? Palette.on-fill : root.selected ? Palette.accent : root.quiet ? Palette.muted : Palette.ink;
    in property <bool> has-icon: glyph.width > 0;
    in property <bool> dropdown;
    property <length> trailing: dropdown && !icon-only ? 26px : 0px;
    property <length> gap: has-icon && !icon-only ? 8px : 0px;
    property <length> symbol: has-icon ? Motion.snap(icon-size) : 0px;
    out property <length> label-width: text-label.preferred-width;
    out property <bool> keyboard-focus: key.has-focus;
    out property <bool> pointer-over: touch.has-hover;
    forward-focus: key;
    property <length> group: symbol + gap + (icon-only ? 0px : label-width);
    property <length> start: Motion.snap(icon-only ? (self.width - symbol) / 2 :
        leading ? 14px : max(3px, (self.width - trailing - group) / 2));
    in property <string> label;
    in property <bool> prominent;
    in property <bool> selected;
    in property <bool> available: true;
    callback fire();
    accessible-role: button;
    accessible-label: label;
    accessible-action-default => { if (root.available) { root.fire(); } }
    height: 38px;
    width: 100px;
    border-radius: 8px;
    property <color> base: prominent ? Palette.fill : selected ? Palette.selected : plain ? transparent : Palette.button;
    background: base;
    opacity: available ? 1 : 0.44;
    out property <color> shown-ink: root.ink;
    animate base, shown-ink { duration: Motion.short; easing: cubic-bezier(0.2, 0, 0, 1); }
    Rectangle {
        border-radius: root.border-radius;
        background: root.shown-ink;
        opacity: !root.available ? 0 : touch.pressed ? 0.16 : touch.has-hover ? 0.085 : 0;
        animate opacity { duration: touch.pressed ? 0ms : Motion.short; easing: cubic-bezier(0.2, 0, 0, 1); }
    }
    // Give the surface immediate feedback without resampling glyphs or text.
    Rectangle {
        if root.has-icon: Glyph {
            x: root.start; size: root.icon-size;
            source: root.glyph; colorize: root.shown-ink;
        }
        if root.dropdown && !root.icon-only: DownArrow {
            x: Motion.snap(parent.width - 26px); colorize: root.shown-ink;
        }
        text-label := Label {
            property <bool> centered: !root.leading && !root.has-icon;
            x: centered ? 2px : root.start + root.symbol + root.gap;
            width: max(0px, parent.width - self.x - root.trailing - 2px);
            y: -1px; height: parent.height;
            horizontal-alignment: centered ? center : left;
            visible: !root.icon-only; text: root.label; font-weight: root.prominent ? 600 : 500;
            font-size: root.type-size; color: root.shown-ink;
        }
    }
    if root.icon-only: Tooltip { IconHint { label: root.label; } }
    touch := TouchArea { enabled: root.available; mouse-cursor: pointer; clicked => {root.fire();} }
    key := ButtonKeys { in-modal: root.in-modal; available: root.available && root.visible; activate => {root.fire();} }
    if key.has-focus: FocusLine {
        border-radius: root.border-radius;
        border-color: root.prominent ? Palette.on-fill : Palette.accent;
    }
}

// Give a popup one keyboard cursor. The checked option stays visible when
// the user explores other choices, and the pointer can take over at any time.
component MenuSurface inherits Arrival {
    in property <int> count;
    in property <int> initial: -1;
    in-out property <int> cursor: -1;
    in property <bool> above;
    in property <length> anchor: 16px;
    callback choose(int);
    callback dismiss();
    background: Palette.panel; border-radius: 12px;
    border-color: Palette.line; border-width: 1px;
    drop-shadow-color: #0004; drop-shadow-blur: 16px; drop-shadow-offset-y: 4px;
    transform-origin: {x: clamp(root.anchor, 0px, root.width), y: root.above ? root.height : 0px};
    TouchArea {}
    FocusScope {
        init => { self.focus(); }
        key-pressed(e) => {
            if e.text == Key.Escape { root.dismiss(); return accept; }
            if root.count < 1 { return reject; }
            let current = root.cursor >= 0 ? root.cursor : root.initial;
            if e.text == Key.Return || e.text == Key.Space {
                if current >= 0 && current < root.count { root.choose(current); }
                return accept;
            }
            if e.text == Key.Home { root.cursor = 0; return accept; }
            if e.text == Key.End { root.cursor = root.count - 1; return accept; }
            if e.text == Key.UpArrow || e.text == Key.DownArrow || e.text == Key.Tab {
                let back = e.text == Key.UpArrow || (e.text == Key.Tab && e.modifiers.shift);
                root.cursor = mod((current < 0 && back ? 0 : current) + root.count + (back ? -1 : 1), root.count);
                return accept;
            }
            return reject;
        }
    }
    @children
}

component MenuRow inherits Action {
    in property <int> index;
    in-out property <int> cursor;
    leading: true; plain: true;
    border-radius: 6px;
    changed pointer-over => { if self.pointer-over { root.cursor = -1; } }
    if root.index == root.cursor && !root.pointer-over: FocusLine { border-radius: 6px; }
}

component FilterButton inherits Action {
    in property <bool> expanded;
    label: "Filters";
    glyph: @image-url("../assets/sliders.svg");
    icon-only: true; icon-size: 20px;
    width: 48px; height: 40px;
    accessible-expanded: root.expanded;
    accessible-description: root.selected ? "Additional filters applied" : "No additional filters";
}

export enum ToastKind { success, info, working, undo, error }

component Toast inherits Rectangle {
    in property <string> message;
    in property <ToastKind> kind;
    in property <length> max-width-hint;
    callback dismiss();
    callback undo();
    property <bool> failed: kind == ToastKind.error;
    property <bool> reversible: kind == ToastKind.undo;
    property <bool> note: kind == ToastKind.info || kind == ToastKind.working;
    property <length> space: reversible ? 204px : 112px;
    property <color> tint: failed ? (Palette.light ? #ab293c : #ffb4b7) : Palette.accent;
    width: Motion.snap(min(max-width-hint, 540px, max(180px, copy.preferred-width + space)));
    height: Motion.snap(max(56px, min(132px, copy.preferred-height + 28px)));
    border-radius: 15px;
    background: Palette.light ? Palette.surface : Palette.control.mix(Palette.ink, 95%);
    drop-shadow-color: Palette.light ? #10152334 : #00000066;
    drop-shadow-blur: 18px;
    drop-shadow-offset-y: 5px;
    TouchArea { }
    Rectangle {
        x: 14px; width: 30px; height: self.width; border-radius: 15px;
        background: root.tint.with-alpha(Palette.light ? 12% : 16%);
        Image {
            width: 18px; height: 18px; colorize: root.tint;
            source: root.failed ? @image-url("../assets/alert.svg")
                : root.note ? @image-url("../assets/info.svg") : @image-url("../assets/check.svg");
        }
    }
    copy := Label {
        x: 56px; width: root.width - root.space; height: root.height - 20px;
        text: root.message; font-size: 15px; font-weight: 600; wrap: word-wrap;
    }
    if root.reversible: Action {
        x: root.width - 136px; width: 84px; height: 36px;
        selected: true; glyph: @image-url("../assets/undo.svg"); icon-size: 16px;
        label: "Undo"; fire => { root.undo(); }
    }
    Action {
        x: root.width - 44px; width: 36px; height: 36px;
        label: "Dismiss notification"; icon-only: true; plain: true; quiet: true;
        glyph: @image-url("../assets/x.svg"); fire => { root.dismiss(); }
    }
}

// Render the initials with the platform font's hinting at the current DPI.
// The filter checkbox supplies the full color name to accessibility tools.
component ColorInitial inherits Text {
    width: 100%; height: 100%;
    color: black; font-size: 13px; font-weight: 700;
    horizontal-alignment: center; vertical-alignment: center;
}

component Dots inherits Rectangle {
    in property <[ColorDot]> dots;
    width: max(0px, dots.length*25px - 3px); height:22px;
    for dot[i] in dots: Rectangle {
        x:i*25px; width:22px; height:22px; border-radius:11px; background:dot.tint;
        border-color:Palette.line; border-width:1px;
        ColorInitial { text:dot.letter; }
    }
}
component ViewChoice inherits Rectangle {
    in property <bool> list;
    callback pick(int);
    width:76px; height:40px; background:Palette.control; border-radius:10px;
    property <length> cell: (self.width - 8px) / 2;
    Rectangle {
        x: root.list ? 4px + root.cell : 4px; width:root.cell; height:parent.height - 8px;
        border-radius:6px; background:Palette.selected;
        animate x { duration: Motion.medium; easing: cubic-bezier(0.2, 0, 0, 1); }
    }
    for name[i] in ["Grid","List"]: Action {
        x:4px+i*root.cell; width:root.cell; height:parent.height - 8px; border-radius:6px;
        label:name;icon-only:true;plain:true;selected:root.list == (i==1);background:transparent;
        accessible-checked: self.selected;
        glyph:i==0 ? @image-url("../assets/grid.svg") : @image-url("../assets/list.svg");
        fire=>{root.pick(i);}
    }
}
component SettingsGroup inherits Rectangle {
    in property <string> heading;
    height: group-layout.preferred-height;
    group-layout := VerticalLayout {
        padding: 16px; spacing: 12px;
        Heading { height: 28px; text: root.heading; }
        VerticalLayout {
            spacing: 12px;
            @children
        }
    }
}

component SettingRow inherits Rectangle {
    in property <string> title;
    in property <string> detail;
    in property <length> trailing: 144px;
    height: max(48px, copy.height + 4px);
    copy := Rectangle {
        x: 0px; width: max(1px, parent.width - root.trailing - 16px);
        height: title.height + (root.detail == "" ? 0px : 2px + sub.height);
        title := Label {
            y: 0px; height: max(20px, self.preferred-height); width: parent.width;
            text: root.title; font-weight: 600; font-size: 15px; wrap: word-wrap;
        }
        sub := Label {
            y: title.height + 2px; height: max(18px, self.preferred-height); width: parent.width;
            text: root.detail; font-size: 13px; color: Palette.muted; wrap: word-wrap;
        }
    }
    @children
}

// One pointer and keyboard target per row. Multi-action and destructive
// settings keep their own explicit controls.
component InteractiveSetting inherits SettingRow {
    in property <bool> available: true;
    callback activate();
    Rectangle {
        x: -8px; width: parent.width + 16px; border-radius: 8px;
        background: Palette.ink.with-alpha(!root.available ? 0 : touch.pressed ? 0.10 : touch.has-hover ? 0.055 : 0);
        animate background { duration: touch.pressed ? 0ms : Motion.short; }
    }
    @children
    touch := TouchArea { enabled: root.available; mouse-cursor: pointer; clicked => {root.activate();} }
    key := ButtonKeys { available: root.available; activate => {root.activate();} }
    if key.has-focus: FocusLine { x: -8px; width: parent.width + 16px; }
}

component SettingAction inherits InteractiveSetting {
    in property <string> label;
    in property <image> glyph;
    accessible-role: button;
    accessible-label: root.title + ", " + root.label;
    accessible-action-default => {if (root.available) {root.activate();}}
    Glyph {
        x: action-label.x - 26px; source: root.glyph; size: 18px;
        colorize: action-label.color;
    }
    action-label := Label {
        x: parent.width - self.width; width: self.preferred-width;
        text: root.label; font-weight: 600;
        color: root.available ? Palette.accent : Palette.muted;
    }
}

component SettingsToggle inherits InteractiveSetting {
    in property <bool> checked;
    callback toggled();
    trailing: 50px;
    accessible-role: switch;
    accessible-label: root.title;
    accessible-checked: root.checked;
    accessible-action-default => {root.toggled();}
    activate => {root.toggled();}
    Rectangle {
        width: 46px; height: 26px; x: parent.width - self.width;
        border-radius: 13px;
        background: root.checked ? Palette.fill : Palette.button;
        border-width: 1px; border-color: root.checked ? transparent : Palette.muted.with-alpha(40%);
        animate background, border-color { duration: Motion.short; }
        Rectangle {
            x: root.checked ? 23px : 3px; width: 20px; height: 20px; border-radius: 10px;
            background: root.checked ? Palette.on-fill : Palette.muted;
            animate background { duration: Motion.short; }
            animate x { duration: Motion.medium; easing: cubic-bezier(0.2, 0, 0, 1); }
        }
    }
}

component SettingsSegments inherits Rectangle {
    in property <[string]> labels;
    in property <int> index;
    in property <bool> reduce;
    in property <bool> in-modal;
    callback pick(int);
    width: 312px; height: 44px;
    border-radius: 12px; background: Palette.button;
    property <length> cell: (self.width - 8px) / max(1, root.labels.length);
    // Slide only when the choice changes, never when the window is resized.
    property <float> position: root.index;
    animate position { duration: root.reduce ? 0ms : Motion.medium; easing: cubic-bezier(0.2, 0, 0, 1); }
    Rectangle {
        x: Motion.snap(4px + root.position * root.cell); width: Motion.snap(root.cell); height: parent.height - 8px;
        border-radius: 8px; background: Palette.thumb;
    }
    for label[i] in root.labels: Rectangle {
        x: Motion.snap(4px + i * root.cell); width: Motion.snap(4px + (i + 1) * root.cell) - self.x;
        accessible-role: button; accessible-label: label; accessible-checked: root.index == i;
        accessible-action-default => {root.pick(i);}
        Rectangle {
            height: parent.height - 8px; border-radius: 8px;
            background: Palette.ink.with-alpha(hit.pressed ? 0.10 : hit.has-hover && root.index != i ? 0.06 : 0);
            animate background { duration: hit.pressed ? 0ms : Motion.short; }
            Label {
                text: label; font-size: 13px; font-weight: 600; horizontal-alignment: center;
                color: i == root.index ? Palette.thumb-ink : Palette.ink;
                animate color { duration: Motion.short; }
            }
        }
        hit := TouchArea {
            x: i == 0 ? -4px : 0px;
            width: parent.width + (i == 0 || i == root.labels.length - 1 ? 4px : 0px);
            mouse-cursor: pointer; clicked => {root.pick(i);}
        }
        key := ButtonKeys { in-modal: root.in-modal; activate => {root.pick(i);} }
        if key.has-focus: FocusLine { height: parent.height - 4px; }
    }
}

// A one-shot clock for the few sequences that have multiple timed stages.
// Stopping the timer also drops the animation-tick dependency while idle.
component DeckCue inherits Rectangle {
    width: 0px; height: 0px;
    in property <duration> length;
    in property <bool> on-entry;
    property <duration> start;
    out property <duration> elapsed: stop-clock.running && !Motion.reduced
        ? clamp(animation-tick() - start, 0ms, length) : length;
    public function play() {
        if !Motion.reduced {
            root.start = animation-tick();
            if stop-clock.running {stop-clock.restart();} else {stop-clock.start();}
        }
    }
    public function finish() { stop-clock.stop(); }
    init => { if root.on-entry { root.play(); } }
    stop-clock := Timer { interval: root.length; running: false; triggered => { self.stop(); } }
}

component Distribution inherits Rectangle {
    in property <[Bar]> bars;
    in property <string> title;
    height: bars.length == 0 ? 0px : bars.length == 1 ? 32px : 60px + ceil(bars.length/2)*20px;
    visible: bars.length > 0;
    Label {x:0px;y:0px;height:24px;text:root.title;font-weight:600;}
    reveal := DeckCue { length: 190ms; on-entry: true; }
    if root.bars.length > 1: Rectangle {
        x:0px; y:32px; height:10px; clip:true;
        width:root.width * (1 - pow(1 - reveal.elapsed/reveal.length, 3));
        for b[i] in root.bars: Rectangle {
            x: b.offset * root.width; width: max(1px,b.fraction * root.width - (i+1 < root.bars.length ? 2px : 0px));
            border-radius:2px; background:b.tint;
            animate x, width {duration:Motion.medium; easing:ease-out;}
        }
    }
    for b[i] in root.bars: Rectangle {
        x:root.bars.length == 1 ? self.width : mod(i,2)*self.width;
        width:root.width/2; y:root.bars.length == 1 ? 2px : 52px + floor(i/2)*20px; height:20px;
        Rectangle {x:0px;width:12px;height:12px;border-radius:2px;background:b.tint;}
        Label {x:18px;width:parent.width - 20px;text:b.label;font-size:13px;}
    }
}

component RecordBars inherits Rectangle {
    in property <[Bar]> entries;
    in property <bool> selectable;
    callback select(string);
    callback reveal(length,length);
    property <length> row-height: selectable ? 40px : 28px;
    height:entries.length * row-height;
    reveal := DeckCue { length: 190ms; on-entry: true; }
    property <float> progress: 1 - pow(1 - reveal.elapsed/reveal.length, 3);
    for b[i] in root.entries: Rectangle {
        y:i*root.row-height;height:root.row-height;
        property <int> wins: round(b.count*b.offset);
        property <int> losses: round(b.count*b.fraction);
        property <int> draws: b.count - self.wins - self.losses;
        property <length> edge: self.width - (root.selectable ? 32px : 0px);
        Label {x:root.selectable ? 8px : 0px;width:116px;text:b.label;font-size:13px;}
        Rectangle {
            x:128px;width:parent.edge - 232px;height:8px;background:Palette.control;border-radius:2px;clip:true;
            Rectangle { x:0px; width:parent.width * root.progress * b.offset;
                background:Palette.light ? #42517b : #a4aed2; }
            Rectangle { x:parent.width * root.progress * b.offset; width:parent.width * root.progress * b.fraction;
                background:Palette.light ? #b32644 : #fb879e; }
        }
        Label {
            x:parent.edge - 100px;width:100px;horizontal-alignment:right;font-size:13px;
            text:parent.wins + "W  " + parent.losses + "L" + (parent.draws > 0 ? "  " + parent.draws + "D" : "");
        }
        if root.selectable: Rectangle {
            border-radius:8px;
            background:Palette.ink.with-alpha(hit.pressed ? 0.10 : hit.has-hover ? 0.055 : 0);
            animate background {duration:hit.pressed ? 0ms : Motion.short;}
            Glyph {x:parent.width - 24px;size:16px;source:@image-url("../assets/plus.svg");colorize:Palette.accent;}
            hit := TouchArea {
                accessible-role:button;accessible-label:"Use opponent " + b.label;
                accessible-action-default=>{root.select(b.label);}
                mouse-cursor:pointer;clicked=>{root.select(b.label);}
            }
            key := ButtonKeys {
                activate=>{root.select(b.label);}
                changed has-focus=>{if self.has-focus {root.reveal(self.absolute-position.y,root.row-height);}}
            }
            if key.has-focus: FocusLine {}
        }
    }
}

component HistoryEntry inherits Rectangle {
    forward-focus: key;
    out property <bool> keyboard-focus: key.has-focus;
    in property <image> icon;
    in property <string> title;
    in property <string> detail;
    callback open();
    callback reveal(length,length);
    height:60px; border-radius:8px;
    background:hit.pressed ? Palette.selected : hit.has-hover ? Palette.control : transparent;
    animate background {duration:hit.pressed ? 0ms : Motion.short;}
    if root.icon.width > 0: Glyph {x:8px;size:20px;source:root.icon;colorize:Palette.muted;}
    VerticalLayout {
        x:root.icon.width > 0 ? 40px : 8px; width:parent.width - self.x - 36px;
        alignment:center; spacing:2px;
        Label {height:22px;font-weight:600;text:root.title;}
        if root.detail != "": Label {height:20px;font-size:13px;color:Palette.muted;text:root.detail;}
    }
    Glyph {x:parent.width - 24px;size:16px;source:@image-url("../assets/chev.svg");colorize:hit.has-hover ? Palette.accent : Palette.muted;}
    hit := TouchArea {
        accessible-role:button; accessible-label:root.title + (root.detail == "" ? "" : ", " + root.detail);
        accessible-action-default=>{root.open();}
        mouse-cursor:pointer;clicked=>{root.open();}
    }
    key := ButtonKeys {
        activate=>{root.open();}
        changed has-focus=>{if self.has-focus {root.reveal(root.absolute-position.y,root.height);}}
    }
    if key.has-focus: FocusLine {}
}

component SettingsMenu inherits InteractiveSetting {
    in property <[string]> labels;
    in property <int> index;
    in property <bool> selected;
    callback open([string], int, length, length);
    trailing: 176px;
    accessible-role: button;
    accessible-label: root.title + ", " + root.labels[root.index];
    accessible-action-default => {root.activate();}
    activate => {root.open(root.labels, root.index, choice.absolute-position.x, choice.absolute-position.y);}
    choice := Rectangle {
        width: root.trailing; height: 40px; x: parent.width - self.width;
        border-radius: 8px; background: root.selected ? Palette.selected : Palette.button;
        animate background { duration: Motion.short; }
        Label {
            x: 12px; width: parent.width - 48px; text: root.labels[root.index];
            color: root.selected ? Palette.accent : Palette.ink; font-weight: 500;
        }
        DownArrow { x: parent.width - 28px; colorize: root.selected ? Palette.accent : Palette.ink; }
    }
}

component SettingsColor inherits Rectangle {
    in property <color> shade;
    in property <color> shade-secondary;
    in property <color> shade-pale;
    in property <bool> chosen;
    in property <string> name;
    callback pick();
    accessible-role: button; accessible-label: root.name; accessible-checked: root.chosen;
    accessible-action-default => {root.pick();}
    border-radius: self.width / 2;
    border-width: root.chosen ? 2.5px : 1px;
    border-color: root.chosen || hover.has-hover ? Palette.accent : Palette.line;
    Rectangle {
        width: parent.width - 12px; height: self.width;
        clip: true; border-radius: self.width / 2;
        background: root.shade;
        Rectangle { x: 0px; y: parent.height / 2; width: parent.width / 2; height: parent.height / 2; background: root.shade-secondary; }
        Rectangle { x: parent.width / 2; y: parent.height / 2; width: parent.width / 2; height: parent.height / 2; background: root.shade-pale; }
    }
    animate border-width, border-color { duration: Motion.short; }
    Tooltip { IconHint { label: root.name; } }
    key := ButtonKeys { activate => {root.pick();} }
    if key.has-focus: FocusLine { x: -3px; width: parent.width + 6px; height: self.width; border-radius: self.width / 2; }
    hover := TouchArea { mouse-cursor: pointer; clicked => {root.pick();} }
}

component Field inherits Rectangle {
    in property <image> glyph;
    in property <bool> shortcut;
    in property <bool> in-modal;
    in property <length> type-size: 16px;
    in property <bool> show-glyph: glyph.width > 0;
    property <length> inset: show-glyph ? 43px : 14px;
    in-out property <string> value;
    in property <string> hint;
    callback change();
    callback submit();
    forward-focus: entry;
    public function clear() { root.value = ""; root.change(); entry.focus(); }
    height: 40px; border-radius: 8px; background: Palette.button;
    border-width: 2px; border-color: entry.has-focus ? Palette.accent : transparent;
    animate border-color { duration: Motion.short; }
    // Give the glyph and padding the same focus behavior as the text.
    // Keep this behind the input and Clear so selection and deletion still work.
    TouchArea { mouse-cursor: text; clicked => {entry.focus();} }
    if root.show-glyph: Glyph { x: Motion.snap(12px); size: 20px; source: root.glyph; colorize: Palette.muted; }
    if root.value == "": Label {x:root.inset; height:parent.height; y:-1px; width: max(0px,root.width - self.x - (root.show-shortcut ? 60px : 8px)); text:root.hint; color:Palette.muted; font-size:root.type-size;}
    property <bool> show-shortcut: root.shortcut && root.value == "" && !entry.has-focus && root.width > 280px;
    if root.show-shortcut: Rectangle {
        x: parent.width - 52px; width: 40px; height:20px; border-radius:5px; border-color:Palette.line; border-width:1px;
        Label {font-size:11px; color:Palette.muted; text:"Ctrl F"; horizontal-alignment:center;}
    }
    entry := TextInput {
        x:root.inset; y:-1px; width: max(1px,parent.width - self.x - 36px); height:parent.height; color:Palette.ink;
        selection-background-color: Palette.fill; selection-foreground-color: Palette.on-fill;
        accessible-label: root.hint; single-line:true; font-size:root.type-size; text <=> root.value; vertical-alignment:center;
        edited => {root.change();} accepted => {root.submit();}
    }
    if root.value != "": Action {
        in-modal: root.in-modal; x:parent.width - 36px; width:32px; height:32px; label:"Clear"; glyph:@image-url("../assets/x.svg"); icon-only:true; plain:true;
        fire => {root.clear();}
    }
}

component CardBack inherits Rectangle {
    // The play guide shows a stack. Only the top card belongs in the tile.
    Image {
        width: parent.width; height: parent.height;
        source: @image-url("../assets/gundam-card-back.webp");
        source-clip-height: 424; image-fit: ImageFit.cover;
    }
}

component Art inherits Rectangle {
    in property <Tile> item;
    in property <bool> cover;
    in property <bool> thumbnail;
    in property <bool> labeled-elsewhere;
    in property <bool> pending;
    in property <image> source: root.item.art;
    // Dissolve decoded artwork over a solid back. Cached artwork starts filled
    // and a recycled tile returns to its back at once, so neither one fades.
    property <float> shown: root.item.filled ? 1 : 0;
    animate shown { duration: root.item.filled ? Motion.long : 0ms; easing: cubic-bezier(0.4, 0, 0.2, 1); }
    // Reuse the device-sized, clipped thumbnail as its row scrolls. Artwork
    // and size changes invalidate this layer. Full-size views stay live.
    cache-rendering-hint: root.thumbnail && root.shown == 1;
    border-radius: self.width < 60px ? 4px : 8px; clip: true;
    if root.shown < 1: CardBack {
        // Add identifying information only when the back would be ambiguous.
        if !root.item.filled && !root.pending && !root.labeled-elsewhere && root.width >= 90px && root.height >= 115px: Rectangle {
            property <color> panel: root.item.tint.mix(#0a1426, 38%);
            property <bool> numbered: root.item.cost != "" || root.item.level != "";
            Rectangle {
                y: 0px; height: min(38px, parent.height * 0.23); background: parent.panel;
                property <length> inset: parent.numbered ? 42px : 8px;
                if root.item.cost != "" || root.item.level != "": Rectangle {
                    x: 0px; width: 36px; background: #00000033;
                    Heading {
                        y: 0px; height: root.item.level == "" ? parent.height : parent.height * 0.57;
                        text: root.item.cost; color: white; horizontal-alignment: center; font-size: 16px;
                    }
                    Label {
                        y: parent.height * 0.54; height: parent.height * 0.46;
                        text: root.item.level == "" ? "" : "Lv " + root.item.level;
                        color: white; horizontal-alignment: center; font-size: 11px;
                    }
                }
                Label {
                    x: parent.inset; width: parent.width - self.x - 4px;
                    y: root.item.ap == "" ? 0px : 1px; height: root.item.ap == "" ? parent.height : parent.height * 0.5;
                    text: root.item.colors + " " + root.item.kind; color: white; font-size: 11px; font-weight: 600;
                }
                if root.item.ap != "": Label {
                    x: parent.inset; width: parent.width - self.x - 4px;
                    y: parent.height * 0.46; height: parent.height * 0.5;
                    text: (root.item.tag == "Max" ? "Max  " : "") + root.item.ap + " / " + root.item.hp;
                    color: #ffffffdc; font-size: 11px;
                }
            }
            Rectangle {
                y: parent.height - self.height; height: min(54px, parent.height * 0.25); background: parent.panel;
                Label {
                    x: 7px; width: parent.width - 14px; height: parent.height;
                    text: root.item.title; wrap: word-wrap; color: white;
                    font-weight: 600; font-size: root.width < 140px ? 12px : 14px;
                }
            }
        }
    }
    if root.item.filled: Image {
        width: root.cover ? parent.width * 1.18 : parent.width;
        height: root.cover ? max(parent.height, self.width * 88 / 63) : parent.height;
        y: root.cover ? min(0px, (parent.height - self.height) * 0.29) : 0px;
        source: root.source; image-fit: ImageFit.cover;
        opacity: root.shown;
    }
}

export struct CardStrip { title: string, cells: [OptionRow] }

// A mouse drag owns the entire row, including the gaps between the painted cells.
component CardRange inherits Rectangle {
    in property <CardStrip> strip;
    callback pick(int, int, bool);
    property <int> count: root.strip.cells.length;
    property <int> cursor: 0;
    height: 32px;
    Label {
        x: 0px; y: -1px; height: parent.height; width: 44px;
        text: root.strip.title; font-size: 13px; font-weight: 600;
    }
    slots := Rectangle {
        x: 46px; width: parent.width - self.x + 2px;
        property <length> pitch: self.width / max(1, root.count);
        property <length> gap: self.pitch < 24px ? 2px : 4px;
        for cell[i] in root.strip.cells: Rectangle {
            property <bool> chosen: cell.action != "";
            property <bool> hover: track.has-hover && track.current == i;
            property <bool> focused: keys.has-focus && root.cursor == i;
            x: Motion.snap(i * slots.pitch + slots.gap / 2);
            width: max(1px, Motion.snap((i + 1) * slots.pitch - slots.gap / 2) - self.x);
            accessible-role: checkbox; accessible-label: root.strip.title + " " + cell.label;
            accessible-checked: self.chosen;
            accessible-action-default => { root.pick(i, i, false); }
            border-radius: min(7px, self.width / 3);
            border-width: 2px;
            border-color: self.focused ? Palette.ink : self.chosen ? Palette.accent : transparent;
            animate border-color { duration: self.focused ? 0ms : Motion.short; }
            animate background { duration: Motion.short; }
            background: self.chosen ? Palette.selected : self.hover || self.focused ? Palette.button : Palette.control;
            Label {
                y: -1px; height: parent.height; horizontal-alignment: center;
                text: cell.label; color: parent.chosen ? Palette.accent : Palette.ink;
                animate color { duration: Motion.short; }
                font-size: parent.width < 23px ? 12px : 14px; font-weight: parent.chosen ? 700 : 500;
            }
        }
        // One Tab stop per stat. Arrows move between its values without changing the results.
        keys := FocusScope {
            x: 0px; width: 0px; enabled: root.count > 0 && !Motion.modal;
            key-pressed(e) => {
                if e.text == Key.LeftArrow || e.text == Key.RightArrow {
                    root.cursor = clamp(root.cursor + (e.text == Key.LeftArrow ? -1 : 1), 0, root.count - 1);
                    return accept;
                }
                if e.text == Key.Space || e.text == Key.Return {
                    root.pick(root.cursor, root.cursor, false);
                    return accept;
                }
                return reject;
            }
        }
        track := TouchArea {
            enabled: root.count > 0; mouse-cursor: pointer;
            property <int> current: clamp(floor(self.mouse-x / slots.pitch), 0, max(0,root.count - 1));
            property <int> anchor: -1;
            property <int> last: -1;
            pointer-event(e) => {
                if e.button == PointerEventButton.left && e.kind == PointerEventKind.down {
                    self.anchor = self.current;
                    self.last = -1;
                }
                if e.kind == PointerEventKind.up && self.anchor >= 0 {
                    if self.last != self.current {
                        root.pick(self.anchor, self.current, self.last >= 0 || self.current != self.anchor);
                    }
                    self.anchor = -1;
                }
                if e.kind == PointerEventKind.cancel { self.anchor = -1; }
            }
            moved => {
                if self.pressed && self.anchor >= 0 && self.current != self.last && (self.anchor != self.current || self.last >= 0) {
                    self.last = self.current;
                    root.pick(self.anchor, self.current, true);
                }
            }
        }
    }
}

component FilterChoice inherits Action {
    in property <string> category;
    in property <string> value;
    in property <bool> expanded;
    height: 40px; leading: true; dropdown: true; quiet: true; type-size: 13px;
    selected: root.value != "" || root.expanded;
    border-width: root.selected ? 2px : 0px; border-color: Palette.accent;
    label: self.width < 120px && self.value != "" ? self.value : self.category;
    accessible-label: root.category + ", " + caption.text;
    accessible-expanded: root.expanded;
    caption := Label {
        visible: root.width >= 120px;
        x: 20px + root.label-width; y: -1px; height: parent.height;
        width: max(0px, parent.width - self.x - 32px);
        horizontal-alignment: right; font-size: 13px; font-weight: 600;
        text: root.value == "" ? "Any" : root.value;
        color: root.selected ? Palette.accent : Palette.ink;
    }
}

// Keep timing, restrictions and the text they govern together. Body-only
// effects use the same text measure without reserving an empty heading.
component CardStats inherits Rectangle {
    in property <[OptionRow]> numbers;
    in property <int> columns: max(1, numbers.length);
    height: ceil(numbers.length / columns) * 54px;
    for number[i] in root.numbers: Rectangle {
        width: parent.width / root.columns; height: 48px;
        x: mod(i, root.columns) * self.width; y: floor(i / root.columns) * 54px;
        Label { y: 0px; height: 18px; text: number.label; font-size: 13px; color: Palette.muted; }
        Heading { y: 18px; height: 26px; text: number.action; font-size: 20px; }
    }
}

component CardAbility inherits Rectangle {
    in property <Ability> ability;
    property <bool> titled: ability.title != "";
    property <bool> stacked: qualifier.text != "" && timing.preferred-width + qualifier.preferred-width + 16px > root.width;
    height: description.y + description.height;
    timing := Text {
        x: 0px; y: 0px; width: min(self.preferred-width, root.width);
        height: root.titled ? max(20px, self.preferred-height) : 0px; wrap: word-wrap;
        color: Palette.accent; font-size: 15px; font-weight: 600;
        text: root.ability.title;
    }
    qualifier := Text {
        x: root.stacked ? 0px : parent.width - self.width;
        y: root.stacked ? timing.height + 4px : 0px;
        width: min(self.preferred-width, root.width); wrap: word-wrap;
        height: root.stacked ? self.preferred-height : timing.height;
        color: Palette.muted; font-size: 13px; font-weight: 500; vertical-alignment: center;
        text: root.ability.limit + (root.ability.cost == "" ? "" :
            (root.ability.limit == "" ? "" : "    ") + "Cost " + root.ability.cost);
    }
    payment := Rectangle {
        x: 0px; y: root.titled ? qualifier.y + qualifier.height : 0px;
        visible: root.ability.payment != "";
        height: self.visible ? 7px + max(label.preferred-height, action.preferred-height) : 0px;
        label := Text {
            x: 0px; y: 7px; width: self.preferred-width; height: self.preferred-height;
            text: root.ability.cost == "" ? "Cost" : "Additional cost";
            color: Palette.muted; font-size: 13px; font-weight: 600;
        }
        action := Text {
            x: label.width + 10px; y: 7px; width: parent.width - self.x; height: self.preferred-height;
            text: root.ability.payment; wrap: word-wrap; color: Palette.ink; font-size: 14px;
        }
    }
    description := Text {
        x: 0px; y: payment.y + payment.height + (root.titled && self.text != "" ? 6px : 0px);
        width: parent.width; height: self.text == "" ? 0px : self.preferred-height;
        wrap: word-wrap; text: root.ability.body; color: Palette.ink; font-size: 16px;
    }
}

// Identical reading order in the browser and the deck inspector.
component CardFacts inherits VerticalLayout {
    in property <[Ability]> abilities;
    in property <string> errata;
    in property <[OptionRow]> metadata;
    spacing: 14px;
    for rule in root.abilities: CardAbility { ability: rule; }
    if root.errata != "": Text {
        text: root.errata; color: Palette.muted; wrap: word-wrap; font-size: 13px;
    }
    if root.metadata.length > 0 && (root.abilities.length > 0 || root.errata != ""): Rectangle {
        height: 1px; background: Palette.line;
    }
    if root.metadata.length > 0: VerticalLayout {
        spacing: 6px;
        for line in root.metadata: Rectangle {
            height: max(20px, description.preferred-height);
            Label {x: 0px; width: 65px; text: line.label; color: Palette.muted; font-size: 13px; font-weight: 600; height: 20px;}
            description := Text {x: 74px; y: 0px; width: parent.width - 74px; text: line.action; color: Palette.ink; font-size: 14px; wrap: word-wrap;}
        }
    }
}

component BrowserDetails inherits Rectangle {
    in property <Tile> card;
    in property <image> thumbnail;
    in property <[OptionRow]> numbers;
    in property <[OptionRow]> metadata;
    in property <[Ability]> abilities;
    in property <string> errata;
    in property <[Tile]> printings;
    in property <int> chosen;
    callback close();
    callback inspect();
    callback select-print(int);
    border-radius: 14px;
    background: Palette.light ? #ffffff : Palette.panel;
    title := Heading {
        x: 20px; y: 12px; width: parent.width - 123px; height: max(40px, min(60px, self.preferred-height));
        font-size: 20px;
        text: root.card.id == "" ? "No card selected" : root.card.title; wrap: word-wrap;
    }
    Action {x: parent.width - 94px; y: 16px; width: 74px; height: 36px; label: "Close"; fire => { root.close(); }}
    body := ScrollView {
        visible: root.card.id != "";
        x: 20px; width: parent.width - 28px;
        y: max(66px, title.y + title.height + 10px); height: parent.height - self.y - 12px;
        content-width: self.visible-width;
        content-height: column.preferred-height;
        column := VerticalLayout {
            x:0px; y:0px; width: body.visible-width - Layout.scroll-gutter; height: self.preferred-height;
            spacing: 16px;
            Rectangle {
                height: max(face.height + 16px, summary.height + 12px);
                face := Art {
                    labeled-elsewhere: true;
                    x: 0px; y: 8px; width: Motion.snap((parent.width - 12px) * 5 / 9 - 16px);
                    height: Motion.snap(self.width * 88 / 63); item: root.card;
                    source: self.width <= root.thumbnail.width * Motion.pixel ? root.thumbnail : root.card.art;
                    TouchArea {mouse-cursor: pointer; clicked => { root.inspect(); }}
                }
                summary := Rectangle {
                    x: face.width + 16px; y: 8px; width: parent.width - self.x; height: stats.y + stats.height;
                    if root.card.colors != "": Rectangle {
                        x: 0px; y: 5px; width: 12px; height: 12px; border-radius: 6px; background: root.card.tint;
                    }
                    kind := Text {
                        x: root.card.colors == "" ? 0px : 20px; y: 0px; width: parent.width - self.x;
                        height: max(22px, self.preferred-height); wrap: word-wrap; vertical-alignment: center;
                        text: root.card.colors + (root.card.colors == "" ? "" : " ") + root.card.kind;
                        color: Palette.ink; font-weight: 600; font-size: 15px;
                    }
                    Label { y: kind.height; height: 22px; text: root.card.id; color: Palette.muted; }
                    stats := CardStats { y: kind.height + 38px; columns: 2; numbers: root.numbers; }
                }
            }
            CardFacts { abilities: root.abilities; errata: root.errata; metadata: root.metadata; }
            if root.printings.length > 1: print-grid := Rectangle {
                property <int> fit: max(1, floor((self.width + 8px) / 84px));
                property <int> rows: ceil(root.printings.length / self.fit);
                property <int> cols: self.rows <= 1 ? self.fit : ceil(root.printings.length / self.rows);
                property <length> cell: (self.width + 8px) / self.cols;
                height: self.rows * 132px;
                for printing[i] in root.printings: Rectangle {
                    x: mod(i,parent.cols) * parent.cell; y: floor(i / parent.cols) * 132px;
                    width: parent.cell - 8px; height: 124px;
                    background: i == root.chosen ? Palette.selected : hover.has-hover ? Palette.control : transparent;
                    animate background { duration: Motion.short; }
                    accessible-role: button; accessible-label: printing.caption; accessible-checked: i == root.chosen;
                    function choose() { if i == root.chosen { root.inspect(); } else { root.select-print(i); } }
                    accessible-action-default => { self.choose(); }
                    art-key := ButtonKeys {
                        activate => { parent.choose(); }
                        changed has-focus => {
                            if self.has-focus { body.reveal-row(print-grid.y + parent.y, parent.height); }
                        }
                    }
                    if art-key.has-focus: FocusLine {}
                    border-radius: 8px; border-width: i == root.chosen ? 1px : 0px; border-color: Palette.accent;
                    Art {item: printing; y: 8px; width: 56px; height: 78px; thumbnail: true;}
                    Label {x: 4px; width: parent.width - 8px; y: 89px; height: 30px;
                        text: printing.tag; font-size: 11px; horizontal-alignment: center; wrap: word-wrap;}
                    hover := TouchArea {
                        mouse-cursor: pointer; clicked => { parent.choose(); }
                    }
                }
            }
        }
    }
    property <string> card-id: root.card.id;
    changed card-id => { body.content-y = 0px; }
}

// One clock for an edit across the catalog, deck and count readout. A recycled
// row must match both the card number and its deck section to get the pulse.
global EditFeedback {
    in-out property <string> card;
    in-out property <bool> side;
    in-out property <int> delta;
    in-out property <duration> began;
    out property <duration> elapsed: card != "" && !Motion.reduced
        ? clamp(animation-tick() - began, 0ms, 230ms) : 230ms;
}

component EditRim inherits Rectangle {
    in property <Tile> item;
    visible: EditFeedback.card != "" && root.item.id == EditFeedback.card
        && root.item.in-side == EditFeedback.side;
    border-width: 2px;
    border-color: EditFeedback.delta > 0 ? (Palette.light ? #007969 : #76d3c5) : (Palette.light ? #b32644 : #ff939e);
    opacity: min(1, (230ms - EditFeedback.elapsed) / 90ms);
}

component RollingCount inherits Rectangle {
    in property <int> count;
    in property <bool> changing;
    in property <bool> trailing;
    in property <color> ink: Palette.accent;
    property <float> progress: changing ? min(1, EditFeedback.elapsed / 140ms) : 1;
    property <length> offset: EditFeedback.delta > 0 ? 10px : -10px;
    clip: true;
    if root.progress < 1: Label {
        y: -root.offset * root.progress; width: parent.width; height:parent.height;
        text: max(0,root.count - EditFeedback.delta);
        color:root.ink; font-size:17px; font-weight:700;
        horizontal-alignment: root.trailing ? right : center;
        opacity: 1 - root.progress;
    }
    Label {
        y: root.offset * pow(1 - root.progress, 2); width:parent.width; height:parent.height;
        text:root.count; color:root.ink; font-size:17px; font-weight:700;
        horizontal-alignment: root.trailing ? right : center;
        opacity:min(1,root.progress*2);
        transform-scale: EditFeedback.delta > 0 ? 100% + 5% * sin(180deg * root.progress) : 100%;
    }
}

// Hand artwork and hit regions share the resting layout. The moving copy
// comes to the front without taking over its neighbours' pointer regions.
component FanSlot inherits Rectangle {
    in property <int> index;
    in property <int> cards;
    in property <length> span;
    in property <length> row-height;
    in property <length> area;
    property <int> fan-number: floor(index/10);
    property <float> middle: (min(10,cards - fan-number * 10) - 1) / 2;
    property <float> position: mod(index,10) - middle;
    property <angle> tilt: min(4deg,16deg/max(1,middle));
    property <float> swing: sin(middle * tilt);
    // Reserve room for the outer corners when their neighbour lifts.
    property <length> step: clamp((span - 12px - self.width - 2.4 * self.height * swing)/max(1,middle * 2),0px,self.width*0.62);
    x:Motion.snap((area - self.width)/2 + position * step);
    y:Motion.snap(fan-number*row-height + self.height*0.10 + self.width*0.5*swing + 6px*abs(position) + 3px);
    height:self.width*88/63;
    transform-origin: {x:self.width / 2, y:self.height * 1.2};
    transform-rotation:tilt*position;
    animate x,y,transform-rotation {duration:Motion.medium; easing:ease-out;}
}

component PracticeFace inherits Rectangle {
    in property <Tile> card;
    in property <float> turn;
    in property <float> arrival;
    in property <int> drawn;
    property <float> fraction:1 - pow(1 - root.arrival,3);
    opacity:root.fraction;
    Rectangle {
        y:(1 - root.fraction)*12px;
        transform-scale-x: max(0.01,abs(cos(180deg * root.turn)))*100%;
        if root.turn <= 0.5: CardBack {
            border-radius: Motion.snap(min(8px, self.width * 0.065)); clip: true;
        }
        if root.turn > 0.5: Art {
            item:root.card;
            if root.drawn > 0: Rectangle {
                x:5px; y:root.card.filled ? parent.height - 25px : (parent.height - self.height) / 2;
                width:min(62px,parent.width - 10px);height:20px;
                border-radius:6px;background:Palette.fill;
                Label {width:parent.width;height:parent.height;text:"Draw " + root.drawn;
                    horizontal-alignment:center;font-size:11px;font-weight:600;color:Palette.on-fill;}
            }
        }
    }
}

// The same 18px plus/minus marks repeat throughout both editor panes.
// Draw their round-ended strokes directly and dim just the ink at the limit.
component QuantityButton inherits Rectangle {
    in property <bool> add;
    in property <bool> available: true;
    in property <string> title;
    in property <string> caption;
    in property <bool> in-modal;
    property <string> label: !available ? "Copy limit reached for" : add ? "Add one" : "Remove one";
    callback fire();
    accessible-role: button;
    accessible-label: label + " " + title;
    accessible-action-default => { if (root.available) { root.fire(); } }
    property <bool> first: caption != "";
    property <bool> targeted: touch.has-hover || key.has-focus;
    property <color> surface: first && available ? (targeted ? Palette.selected : Palette.control) : Palette.button;
    property <color> foreground: first && targeted && available ? Palette.accent : Palette.ink;
    // Dim against the actual button surface. Both strokes then have the
    // same color at their intersection, including at the copy limit.
    property <color> ink: available ? foreground : foreground.mix(surface, 44%);
    border-radius: 8px;
    background: !available ? surface : touch.pressed ? surface.mix(ink, 84%)
        : touch.has-hover ? surface.mix(ink, 91.5%) : surface;
    animate background { duration: touch.pressed ? 0ms : Motion.short; easing: cubic-bezier(0.2, 0, 0, 1); }
    property <length> group-width: first ? min(self.width, 26px + caption-text.preferred-width) : 18px;
    Rectangle {
        x: Motion.snap((parent.width - root.group-width) / 2); width: 18px; height: 18px;
        Rectangle { width: 13.5px; height: 1.5px; border-radius: 0.75px; background: root.ink; }
        if root.add: Rectangle { width: 1.5px; height: 13.5px; border-radius: 0.75px; background: root.ink; }
    }
    caption-text := Label {
        visible: root.first; text: root.caption; font-weight: 500; color: root.ink;
        x: Motion.snap((parent.width - root.group-width) / 2) + 26px;
        width: max(0px, root.group-width - 26px); y: -1px; height: parent.height;
    }
    if !root.first || !root.available: Tooltip {
        IconHint { label: root.available ? root.label : "Copy limit reached"; }
    }
    touch := TouchArea { enabled: root.available; mouse-cursor: pointer; clicked => { root.fire(); } }
    key := ButtonKeys { in-modal: root.in-modal; available: root.available && root.visible; activate => { root.fire(); } }
    if key.has-focus: FocusLine {}
}

component Stepper inherits Rectangle {
    in property <Tile> item;
    in property <bool> in-modal;
    property <string> description: (item.title == "Missing card" ? item.id : item.title)
        + ", " + item.count + " in " + (item.in-side ? "Side" : "Main")
        + (item.limit > 0 ? ", limit " + item.limit : "")
        + (item.tag == "Off-color" ? ", off-color" : "");
    callback adjust(int);
    height: 40px; border-radius: 8px; background: Palette.button;
    if root.item.count == 0: QuantityButton {
        add: true; title: root.description; in-modal: root.in-modal;
        caption: root.item.tag == "" ? "Add" : root.item.tag;
        available: root.item.limit > 0; fire => { root.adjust(1); }
    }
    if root.item.count > 0: Rectangle {
        QuantityButton { x: 0px; width: parent.width / 3; title: root.description; in-modal: root.in-modal; fire => { root.adjust(-1); } }
        RollingCount {
            width:parent.width / 3; count:root.item.count;
            changing:root.item.id == EditFeedback.card && root.item.in-side == EditFeedback.side;
        }
        QuantityButton {
            x: parent.width - self.width; width: parent.width / 3; title: root.description; in-modal: root.in-modal;
            add: true; available: root.item.count < root.item.limit; fire => { root.adjust(1); }
        }
    }
}

// Keep the hit box flat while the image turns so the pointer never chases an edge.
component CardViewer inherits Rectangle {
    in property <float> exit-progress;
    in property <Tile> card;
    in property <image> projection;
    in property <length> size;
    in property <color> rim;
    in property <float> tilt-x;
    in property <float> tilt-y;
    callback aim(float, float);
    callback close();
    property <bool> ready;
    property <float> entry: root.ready || Motion.reduced ? 1 : 0;
    animate entry { duration: Motion.long; easing: cubic-bezier(0.2, 0, 0, 1); }
    property <float> appear: root.entry * (1 - root.exit-progress);
    Timer { running: !root.ready; interval: 1ms; triggered => { root.ready = true; } }
    background: #000.with-alpha(62% * root.appear);
    TouchArea {
        mouse-cursor: pointer;
        clicked => { root.close(); }
        scroll-event(e) => { return accept; }
    }
    face := Rectangle {
        height: Motion.snap(root.size);
        width: Motion.snap(self.height * 63 / 88);
        x: Motion.snap((root.width - self.width) / 2);
        y: Motion.snap((root.height - self.height - 44px) / 2);
        property <float> scale: 0.94 + 0.06 * root.appear;
        Rectangle {
            // Reuse one shadow throughout the entrance.
            opacity: root.appear;
            width: face.width * 0.9;
            height: face.height * 0.93;
            border-radius: self.width * 0.05;
            background: #00000012;
            drop-shadow-color: #00000066;
            drop-shadow-blur: 32px;
        }
        if root.projection.width > 0: Image {
            opacity: root.appear;
            // The projector already interpolates the source. Present its pixels
            // 1:1 except during entry or when the high-DPI size cap applies.
            property <bool> native-size: root.appear == 1 && root.size <= 1920 * Motion.pixel;
            width: self.native-size ? root.projection.width * Motion.pixel : Motion.snap(face.width * 1.08 * face.scale);
            height: self.native-size ? root.projection.height * Motion.pixel : Motion.snap(face.height * 1.05 * face.scale);
            image-rendering: self.native-size ? ImageRendering.pixelated : ImageRendering.smooth;
            x: Motion.snap((face.width - self.width) / 2);
            y: Motion.snap((face.height - self.height) / 2);
            image-fit: fill;
            source: root.projection;
        }
        if root.projection.width == 0: Rectangle {
            opacity: root.appear;
            // Keep the live text and vector symbols for artwork-free cards.
            width: face.width * face.scale;
            height: face.height * face.scale;
            x: (face.width - self.width) / 2 + root.tilt-x * 4px;
            y: (face.height - self.height) / 2 + root.tilt-y * 5px;
            transform-scale-x: 100% - root.tilt-x * root.tilt-x * 3%;
            transform-scale-y: 100% - root.tilt-y * root.tilt-y * 3%;
            transform-rotation: root.tilt-x * root.tilt-y * 1.7deg;
            border-radius: self.width * 0.05;
            clip: true;
            background: Palette.surface;
            Art { item: root.card; }
            Rectangle { border-color: root.rim; border-width: 2px; border-radius: parent.border-radius; }
        }
        TouchArea {
            changed has-hover => { if (!self.has-hover) { root.aim(0, 0); } }
            pointer-event(e) => {
                if (e.kind == PointerEventKind.cancel || (e.kind == PointerEventKind.up && e.touch-finger-id != 0)
                    || self.mouse-x < 0px || self.mouse-x > self.width || self.mouse-y < 0px || self.mouse-y > self.height) {
                    root.aim(0, 0);
                } else if (e.kind == PointerEventKind.move || e.kind == PointerEventKind.down) {
                    root.aim(2 * self.mouse-x / self.width - 1, 2 * self.mouse-y / self.height - 1);
                }
            }
        }
    }
    Label {
        opacity: root.appear;
        x: 24px; width: root.width - 48px; y: face.y + face.height + 20px; height: 24px;
        horizontal-alignment: center; font-size: 16px; font-weight: 600; color: #ffffffe6; text: root.card.title;
    }
    Action {
        opacity: root.appear;
        x: root.width - 56px; y: 12px; width: 44px; height: 44px; border-radius: 22px;
        label: "Close"; icon-only: true; icon-size: 22px; glyph: @image-url("../assets/x.svg");
        ink: white; background: #00000094; fire => { root.close(); }
    }
}

// Offset is measured from the centre. Bound it after each move, including
// resizes, to keep a small image centred and a large image inside its margins.
component FullImage inherits Arrival {
    in property <image> picture;
    in property <image> fitted;
    in-out property <float> zoom:1;
    callback close();
    background:#000000d4; clip:true;
    property <length> base:min(1080px,root.width - 48px);
    property <float> aspect:root.picture.height/max(1,root.picture.width);
    property <float> fit:clamp((root.height - 48px)/(root.base*max(0.001,root.aspect)),0.05,1);
    property <length> dx;
    property <length> dy;
    property <length> room-x:max(0px,(root.base*root.fit*root.zoom - root.width)/2 + 24px);
    property <length> room-y:max(0px,(root.base*root.aspect*root.fit*root.zoom - root.height)/2 + 24px);
    function pan(x:length,y:length) {
        root.dx=clamp(x,-root.room-x,root.room-x);
        root.dy=clamp(y,-root.room-y,root.room-y);
    }
    function zoom-at(value:float,px:length,py:length) {
        let next=clamp(value,1,4/root.fit);
        let ratio=next/root.zoom;
        let x=(px - root.width/2)*(1 - ratio) + clamp(root.dx,-root.room-x,root.room-x)*ratio;
        let y=(py - root.height/2)*(1 - ratio) + clamp(root.dy,-root.room-y,root.room-y)*ratio;
        root.zoom=next;
        root.pan(x,y);
    }
    poster := Image {
        source:root.zoom==1 && self.width<=root.fitted.width*Motion.pixel + 1px ? root.fitted : root.picture;
        image-fit:contain;
        width:Motion.snap(root.base*root.fit*root.zoom);height:Motion.snap(root.base*root.fit*root.zoom*root.aspect);
        x:Motion.snap((parent.width - self.width)/2 + clamp(root.dx,-root.room-x,root.room-x));
        y:Motion.snap((parent.height - self.height)/2 + clamp(root.dy,-root.room-y,root.room-y));
    }
    TouchArea {
        property <length> start-x;
        property <length> start-y;
        property <bool> dragged;
        property <bool> over-image: self.mouse-x>=poster.x && self.mouse-x<poster.x+poster.width && self.mouse-y>=poster.y && self.mouse-y<poster.y+poster.height;
        mouse-cursor:root.zoom>1 && self.over-image ? move : pointer;
        pointer-event(e)=>{if(e.kind==PointerEventKind.down){self.dragged=false;self.start-x=root.dx;self.start-y=root.dy;}}
        moved=>{
            if(self.pressed && (self.dragged || abs(self.mouse-x - self.pressed-x)>4px || abs(self.mouse-y - self.pressed-y)>4px)){
                self.dragged=true;
                root.pan(self.start-x + self.mouse-x - self.pressed-x,self.start-y + self.mouse-y - self.pressed-y);
            }
        }
        clicked=>{
            if(!self.dragged){
                if(!self.over-image){root.close();}
                else{root.zoom-at(root.zoom>1 ? 1 : 2.5/root.fit,self.mouse-x,self.mouse-y);}
            }
        }
        scroll-event(e)=>{
            if(e.modifiers.control && e.delta-y!=0px){
                root.zoom-at(root.zoom*(e.delta-y>0px ? 1.2 : 1/1.2),self.mouse-x,self.mouse-y);
            }else{root.pan(root.dx+e.delta-x,root.dy+e.delta-y);}
            return accept;
        }
    }
    Rectangle {
        width:212px;height:48px;x:parent.width - 224px;y:12px;border-radius:12px;background:Palette.panel.with-alpha(95%);
        Action {x:4px;width:44px;plain:true;glyph:@image-url("../assets/minus.svg");icon-only:true;label:"Zoom out";available:root.zoom>1;fire=>{root.zoom-at(root.zoom/1.5,root.width/2,root.height/2);}}
        Label {x:48px;width:72px;horizontal-alignment:center;text:round(root.zoom*100)+"%";}
        Action {x:120px;width:44px;plain:true;glyph:@image-url("../assets/plus.svg");icon-only:true;label:"Zoom in";available:root.zoom<4/root.fit;fire=>{root.zoom-at(root.zoom*1.5,root.width/2,root.height/2);}}
        Action {x:164px;width:44px;plain:true;glyph:@image-url("../assets/x.svg");icon-only:true;label:"Close full size";fire=>{root.close();}}
    }
}
// A miniature library shared by the device and theme illustrations.
component TourLibrary inherits Rectangle {
    in property <[Tile]> cards;
    in property <bool> day;
    property <color> paper: day ? #ffffff : #1f242d;
    property <color> ink: day ? #2257cf : #99c8ff;
    background: day ? #f5f7fb : #14171d;
    Rectangle {
        y: 0px; height: parent.height * 0.22; background: root.paper;
        for i in 3: Rectangle {
            x: 8px + i * parent.width * 0.22; width: parent.width * 0.16;
            height: 4px; border-radius: 2px; background: root.ink.with-alpha(i == 0 ? 95% : 26%);
        }
    }
    for i in 2: Rectangle {
        x: 7px + i * (parent.width - 7px) / 2; y: parent.height * 0.22 + 7px;
        width: (parent.width - 21px) / 2; height: parent.height - self.y - 7px;
        border-radius: 4px; clip: true; background: root.paper;
        Art { y: 0px; height: parent.height * 0.70; item: root.cards[i]; cover: true; labeled-elsewhere: true; border-radius: 0px; }
        Rectangle { x: 5px; y: parent.height * 0.82; width: parent.width * 0.56; height: 3px; border-radius: 2px; background: root.ink.with-alpha(70%); }
    }
}

component TourThemes inherits Rectangle {
    in property <[Tile]> cards;
    in property <int> choice;
    callback pick(int);
    width: 468px; height: 142px;
    for name[i] in ["System", "Sky", "Twilight"]: Rectangle {
        x: i * 160px; width: 148px;
        property <bool> active: root.choice == i;
        accessible-role: button; accessible-label: name; accessible-checked: self.active;
        accessible-action-default => {root.pick(i);}
        border-radius: 12px; border-width: 2px;
        border-color: self.active || key.has-focus ? Palette.accent : touch.has-hover ? Palette.muted : transparent;
        background: self.active ? Palette.selected : Palette.panel;
        animate background { duration: Motion.medium; }
        animate border-color { duration: key.has-focus ? 0ms : Motion.short; }
        Rectangle {
            y: 8px; width: parent.width - 16px; height: 92px; clip: true; border-radius: 6px;
            TourLibrary { cards: root.cards; day: i != 2; }
            if i == 0: Rectangle {
                x: parent.width / 2; width: parent.width / 2; clip: true;
                TourLibrary { x: -parent.width; width: 2 * parent.width; cards: root.cards; day: false; }
            }
        }
        Label {
            y: 100px; height: 40px; text: name; font-weight: 600;
            horizontal-alignment: center; color: parent.active ? Palette.accent : Palette.ink;
            animate color { duration: Motion.short; }
        }
        if self.active: Image {
            x: 14px; y: 112px; width: 16px; height: 16px; colorize: Palette.accent; source: @image-url("../assets/check.svg");
        }
        touch := TouchArea { mouse-cursor: pointer; clicked => {root.pick(i);} }
        key := ButtonKeys { in-modal: true; activate => {root.pick(i);} }
    }
}

// The counter belongs to this example only. No changes reach the library.
component TourDeck inherits Rectangle {
    in property <Tile> card;
    in-out property <int> copies: 3;
    width: 366px; height: 160px;
    border-radius: 14px; background: Palette.panel;
    Art { x: 12px; width: 98px; height: 136px; item: root.card; labeled-elsewhere: true; }
    gauge := Rectangle {
        x: 130px; width: parent.width - self.x - 20px;
        property <color> progress: root.copies == 4 ? (Palette.light ? #996300 : #ffc34f) : Palette.accent;
        Label { x: 0px; y: 20px; width: parent.width - 88px; height: 28px; text: "Main deck"; font-weight: 600; }
        Heading { x: parent.width - 80px; width: 80px; y: 20px; height: 28px; horizontal-alignment: right; text: (46 + root.copies) + "/50"; color: parent.progress; }
        Rectangle {
            y: 56px; height: 7px; border-radius: 4px; background: Palette.line;
            Rectangle {
                x: 0px; width: parent.width * (46 + root.copies) / 50; border-radius: 4px;
                background: root.copies == 4 ? #ffc34d : gauge.progress; animate width, background { duration: Motion.medium; easing: ease-out; }
            }
        }
        Rectangle {
            y: 88px; height: 48px; background: Palette.control; border-radius: 8px;
            Heading { horizontal-alignment: center; text: root.copies + (root.copies == 1 ? " copy" : " copies"); font-size: 16px; }
            Action {
                x: 0px; width: 48px; height: 48px; plain: true; glyph: @image-url("../assets/minus.svg"); icon-only: true;
                in-modal: true; label: "Remove a practice copy"; available: root.copies > 0; fire => {root.copies -= 1;}
            }
            Action {
                x: parent.width - self.width; width: 48px; height: 48px; selected: true; glyph: @image-url("../assets/plus.svg"); icon-only: true;
                in-modal: true; label: "Add a practice copy"; available: root.copies < 4; fire => {root.copies += 1;}
            }
        }
    }
}

component TourDevices inherits Rectangle {
    in property <[Tile]> cards;
    width: 380px; height: 156px;
    property <color> edge: Palette.muted;
    Rectangle { x: 84px; y: 124px; width: 34px; height: 22px; background: root.edge; }
    Rectangle { x: 55px; y: 145px; width: 92px; height: 6px; border-radius: 3px; background: root.edge; }
    Rectangle {
        x: 0px; y: 0px; width: 202px; height: 134px; border-radius: 10px; background: root.edge;
        Rectangle {
            width: parent.width - 12px; height: parent.height - 12px; border-radius: 5px; clip: true;
            TourLibrary { cards: root.cards; day: Palette.light; }
        }
    }
    Image { x: 233px; width: 34px; height: 34px; source: @image-url("../assets/sync.svg"); colorize: Palette.accent; }
    Rectangle {
        x: 298px; width: 82px; border-radius: 14px; background: root.edge;
        Rectangle {
            width: parent.width - 10px; height: parent.height - 10px; border-radius: 10px; background: Palette.panel;
            Rectangle { y: 7px; width: 24px; height: 4px; border-radius: 2px; background: root.edge; }
            Art { width: 58px; height: 81px; item: root.cards[0]; labeled-elsewhere: true; }
            Rectangle { y: 135px; width: 30px; height: 3px; border-radius: 2px; background: root.edge; }
        }
    }
}

component TourSearch inherits Rectangle {
    in property <Tile> card;
    width: 230px; height: 184px;
    Art { x: 18px; width: 132px; height: 184px; item: root.card; labeled-elsewhere: true; }
    Rectangle {
        x: 167px; y: 115px; width: 16px; height: 72px; border-radius: 8px; background: Palette.accent;
        transform-rotation: -45deg;
    }
    Rectangle {
        x: 70px; y: 38px; width: 130px; height: 130px; clip: true; border-radius: 65px; background: Palette.accent;
        Rectangle {
            width: 116px; height: 116px; clip: true; border-radius: 58px;
            Art { x: -80px; y: -64px; width: 222px; height: 310px; item: root.card; labeled-elsewhere: true; }
        }
    }
}

component WelcomeTour inherits Arrival {
    in property <int> step;
    in property <[Tile]> cards;
    in property <int> count;
    in property <int> theme;
    in-out property <int> copies;
    callback go(int);
    callback database();
    callback pick(int);
    width: 664px; height: 492px;
    border-radius: 20px; clip: true; background: Palette.panel;
    property <[string]> titles: ["Lock On", "Your card library", "Build a deck", "Find a card", "Sync your devices", "Choose a theme"];
    property <[string]> descriptions: [
        "A deck builder for the Gundam Card Game.\nBrowse cards, build decks and test your opening hand.",
        root.count + (root.count == 1 ? " card is" : " cards are") + " available offline. Open Card list to check for updates.",
        root.copies == 4 ? "The gold bar marks 50 cards in your main deck.\nUse − to remove a copy and try again." :
            "Try + to fill this practice deck to 50 cards.\nYour saved decks stay unchanged.",
        "Search by card name, number or rules text.\nNarrow the results by color, type, level or cost.",
        "Connect your phone and PC to the same Wi-Fi, then pair them in Sync.\nShare decks directly between devices without an account.",
        "System follows your Windows theme.\nAdjust the theme, interface size and animations in Settings → Appearance."
    ];
    property <int> previous;
    property <int> direction: 1;
    changed step => {
        root.direction = root.step < root.previous ? -1 : 1;
        root.previous = root.step;
        cue.play();
        keyboard.focus();
    }
    cue := DeckCue { length: Motion.long; }
    property <float> rest: Motion.reduced ? 0 : 1 - cue.elapsed / 190ms;
    property <float> slide: rest * rest * rest;
    init => { keyboard.focus(); }
    keyboard := FocusScope {
        key-pressed(e) => {
            if (e.modifiers.control || e.modifiers.alt) { return reject; }
            if (e.text == Key.Escape) { root.go(6); return accept; }
            if (e.text == Key.LeftArrow) { if (root.step > 0) {root.go(root.step - 1);} return accept; }
            if (e.text == Key.RightArrow || e.text == Key.Return || e.text == Key.Space) {
                root.go(root.step + 1); return accept;
            }
            return reject;
        }
        // Each page has its own illustration. Only the contents move, so
        // rapid clicks always hit the same navigation controls.
        Rectangle {
            y: 0px; height: 240px; clip: true;
            background: Palette.accent.mix(Palette.panel, Palette.light ? 10% : 8%);
            for i in 3: Rectangle {
                width: 262px + i * 136px; height: self.width; border-radius: self.width / 2;
                border-width: 1px; border-color: Palette.accent.with-alpha(18% - i * 5%);
            }
            if root.cards.length == 3: Rectangle {
                x: Motion.snap(root.direction * root.slide * 18px); opacity: 1 - root.slide;
                if root.step == 0: Rectangle {
                    for n in [0, 2, 1]: Rectangle {
                        property <int> side: n - 1;
                        width: self.side == 0 ? 134px : 116px; height: self.width * 88 / 63;
                        x: Motion.snap((parent.width - self.width) / 2 + self.side * 112px);
                        y: self.side == 0 ? 24px : 49px;
                        transform-rotation: self.side * 12deg;
                        border-radius: 8px; background: Palette.panel;
                        drop-shadow-color: #060a1655; drop-shadow-blur: 12px; drop-shadow-offset-y: 5px;
                        Art { item: root.cards[n]; labeled-elsewhere: true; }
                    }
                }
                if root.step == 1: Rectangle {
                    for card[i] in root.cards: Rectangle {
                        x: parent.width / 2 - 144px + i * 100px; y: 33px; width: 88px; height: 123px;
                        for j in 2: Rectangle {
                            y: (j - 2) * 5px; width: parent.width - (2 - j) * 8px;
                            background: Palette.accent.with-alpha(22% + j * 26%); border-radius: 7px;
                        }
                        Art { item: card; labeled-elsewhere: true; }
                    }
                    Action {
                        width: 194px; height: 42px; y: 174px; glyph: @image-url("../assets/database.svg");
                        in-modal: true; label: "Card list"; fire => {root.database();}
                    }
                }
                if root.step == 2: TourDeck { card: root.cards[0]; copies <=> root.copies; }
                if root.step == 3: TourSearch { card: root.cards[2]; }
                if root.step == 4: TourDevices { cards: root.cards; }
                if root.step == 5: TourThemes { cards: root.cards; choice: root.theme; pick(i) => {root.pick(i);} }
            }
            if root.step < 5: Action {
                x: parent.width - self.width - 12px; y: 12px; width: 92px; plain: true;
                in-modal: true; label: "Skip tour"; fire => {root.go(6);}
            }
        }
        Rectangle {
            y: 240px; height: 166px; opacity: 1 - root.slide;
            Heading {
                y: root.step == 1 ? 16px : 26px; height: 40px;
                horizontal-alignment: center; font-size: 27px; text: root.titles[root.step];
            }
            Label {
                x: 24px; width: parent.width - 48px; y: root.step == 1 ? 60px : 76px;
                height: root.step == 1 ? 26px : 54px; color: Palette.muted;
                font-size: 16px; horizontal-alignment: center; wrap: word-wrap;
                text: root.descriptions[root.step];
            }
            if root.step == 1: Label {
                y: 92px; height: 48px; width: parent.width - 64px;
                text: "Card data from gcg-api (ODbL 1.0). Not affiliated with Bandai.\nCard names, text and images are copyright Bandai.";
                font-size: 12px; color: Palette.muted; wrap: word-wrap; horizontal-alignment: center;
            }
        }
        Rectangle {
            x: 28px; width: parent.width - 56px; y: parent.height - 72px; height: 44px;
            for name[i] in root.titles: Rectangle {
                x: i * 30px; width: 30px;
                accessible-role: button; accessible-checked: i == root.step;
                accessible-label: "Step " + (i + 1) + " of 6, " + name;
                accessible-action-default => {root.go(i);}
                Rectangle {
                    width: root.step == i ? 24px : 10px; height: 8px; border-radius: 4px;
                    background: root.step == i || hit.has-hover ? Palette.accent : Palette.muted.with-alpha(48%);
                    animate width, background { duration: Motion.medium; easing: ease-out; }
                }
                hit := TouchArea { mouse-cursor: pointer; clicked => {root.go(i);} }
            }
            Label {
                x: 196px; width: 84px; color: Palette.muted; font-size: 13px;
                text: "Step " + (root.step + 1) + " of 6";
            }
            if root.step > 0: Action {
                x: parent.width - 244px; width: 100px; height: 44px;
                in-modal: true; label: "Back"; glyph: @image-url("../assets/back.svg");
                fire => {root.go(root.step - 1);}
            }
            Action {
                x: parent.width - self.width; width: 132px; height: 44px; prominent: true;
                in-modal: true; label: root.step == 5 ? "Start building" : "Next";
                fire => {root.go(root.step + 1);}
            }
        }
    }
}

component LinkEntry inherits VerticalLayout {
    in property <PilotLink> entry;
    callback lookup(string) -> [OptionRow];
    callback inspect(string);
    callback reveal(length,length);
    property <bool> expanded;
    property <[OptionRow]> choices;
    changed entry => { self.expanded = false; }
    function toggle() {
        if !self.expanded { self.choices = self.lookup(self.entry.condition); }
        self.expanded = !self.expanded;
    }
    header := Rectangle {
        height:max(42px, unit.preferred-height + 16px, requirement.preferred-height + 16px);
        background:hit.has-hover || root.expanded ? Palette.control : transparent;
        animate background { duration: Motion.short; }
        border-radius:6px;
        unit := Text {
            x:8px;width:(parent.width - 46px)*0.45; text:root.entry.unit;
            wrap:word-wrap;color:Palette.ink;font-size:14px;font-weight:600;
        }
        requirement := Text {
            x:unit.x + unit.width + 12px;width:parent.width - self.x - 26px;
            text:root.entry.pilots=="" ? root.entry.condition : root.entry.pilots;
            wrap:word-wrap;color:Palette.muted;font-size:14px;
        }
        Glyph {x:parent.width - 22px;size:16px;colorize:Palette.accent;
            source:root.expanded ? @image-url("../assets/chevu.svg") : @image-url("../assets/chevd.svg");}
        hit := TouchArea {
            accessible-role:button;
            accessible-label:unit.text + ", " + requirement.text + (root.expanded ? ", hide pilots" : ", find pilots");
            accessible-action-default=>{root.toggle();}
            mouse-cursor:pointer;clicked=>{root.toggle();}
        }
        key := ButtonKeys {
            activate=>{root.toggle();}
            changed has-focus=>{if self.has-focus {root.reveal(header.absolute-position.y,header.height);}}
        }
        if key.has-focus: FocusLine {}
    }
    if root.expanded: VerticalLayout {
        if root.choices.length==0: Label {height:40px;text:"No matching pilots in this card list.";color:Palette.muted;}
        for pilot in root.choices: Action {
            height:38px;width:100%;label:pilot.label;plain:true;leading:true;ink:Palette.accent;
            changed keyboard-focus=>{if self.keyboard-focus {root.reveal(self.absolute-position.y,self.height);}}
            fire=>{root.inspect(pilot.action);}
        }
    }
    Rectangle {height:1px;background:Palette.line;}
}

export component App inherits Window {
    private property <length> physical-pixel: 1phx;
    init => {
        Widgets.color-scheme = Palette.light ? ColorScheme.light : ColorScheme.dark;
        Motion.pixel = root.physical-pixel;
    }
    changed physical-pixel => {
        root.settings-menu = 0;
        Motion.pixel = root.physical-pixel;
        if (root.projected-card.width > 0 && !root.moving-card) { root.draw-card(); }
    }
    title: "Lock On";
    icon: @image-url("../assets/lock-on-window.png");
    preferred-width: 1180px; preferred-height: 760px; min-width: 990px; min-height: 680px;
    background: Palette.bar;
    default-font-family: "Segoe UI";
    // Only the background edge moves between full-width and sidebar pages.
    // Content always uses the final width, so text and card columns stay put.
    property <bool> section-rail: root.width >= 840px && (root.screen == 3 || root.screen == 4);
    property <length> content-left: root.show-library || root.section-rail ? root.rail-width : 0px;
    property <length> section-width: min(728px, root.width - root.content-left - 64px);
    property <length> section-x: Motion.snap((root.width + root.content-left - root.section-width) / 2);
    out property <length> frame-left: root.content-left;
    animate frame-left { duration: root.show-launch || root.reduce-motion ? 0ms : Motion.medium; easing:cubic-bezier(0.2,0,0,1); }
    Rectangle {
        x: Motion.snap(root.frame-left); y: 56px;
        width: root.width - self.x; height: root.height - self.y;
        border-top-left-radius: 18px; border-top-right-radius: 18px;
        background: @linear-gradient(180deg, Palette.sky-top, Palette.light ? Palette.sky-top : Palette.surface, Palette.sky-bottom);
    }
    // Decks have their own model so opening the library does not discard
    // the catalog's bounded pool of card images.
    in property <[Tile]> library-cards;
    in property <[Tile]> cards;
    in property <[Tile]> rows;
    in property <int> screen; // 0 library, 1 browse, 2 editor, 3 settings, 4 sync
    // Follow tab order. A later selection restarts just this short entrance.
    property <int> route-index: [0, 1, 4, 3, 2][root.screen];
    property <int> previous-index: 0;
    property <int> direction: 1;
    page-cue := DeckCue { length: 140ms; }
    detail-cue := DeckCue { length: 140ms; }
    changed screen => {
        root.settings-menu = 0;
        card-exit.finish();
        root.direction = root.route-index < root.previous-index ? -1 : 1;
        root.previous-index = root.route-index;
        detail-cue.finish();
        swap-cue.finish();
        if (!root.show-launch && !root.reduce-motion) { page-cue.play(); }
    }
    property <float> travel: pow(1 - page-cue.elapsed / page-cue.length, 3);
    out property <length> page-drift: Motion.snap(root.direction * root.travel * 7px);
    // Restoring a tab already moves the whole page. Only a card click should
    // introduce the details panel on its own.
    public function open-details() {
        root.show-detail = true;
        if root.travel == 0 { detail-cue.play(); }
    }
    in property <bool> launch-painted;
    in property <int> page;
    in property <int> pages;
    in property <int> matches;
    in property <int> main-count;
    in property <string> current;
    in property <Tile> detail;
    in property <bool> practice-inspect;
    in property <string> move-origin;
    pure callback same-folder(string, string) -> bool;
    in property <image> detail-thumbnail;
    in property <[Tile]> hand;
    in property <bool> redrawn;
    in-out property <string> query;
    callback frame-presented();
    callback monitor-scale(float);
    pure callback active(int,int) -> bool;
    in-out property <int> type-index;
    in-out property <int> color-index;
    in-out property <int> dialog;
    in-out property <string> reset-code;
    changed dialog => {
        if root.dialog != 0 { root.settings-menu = 0; }
        if root.dialog != 0 { card-exit.finish(); }
        if (root.dialog != 52) { root.reset-code = ""; }
        if (root.dialog != 21 && root.dialog != 25) { root.tour-catalog = false; }
    }
    in-out property <string> draft-name;
    callback navigate(int);
    callback refresh();
    callback turn(int);
    in-out property <length> scroll-y;
    in property <int> top-row;
    in property <bool> grid-loading;
    in property <bool> page-loading;
    in property <bool> detail-loading;
    in property <bool> tour-loading;
    out property <bool> loading: grid-loading || page-loading || detail-loading || tour-loading;
    in-out property <bool> card-list;
    in-out property <bool> show-filters;
    in-out property <bool> show-detail;
    in-out property <int> card-menu;
    in property <image> projected-card;
    in-out property <bool> moving-card;
    in property <bool> sync-card-redraw;
    property <length> viewer-size: min(root.height - 112px, root.width * 0.9 * 88 / 63);
    property <color> viewer-rim: root.detail.tint.mix(#fff, 55%);
    public function draw-card() { root.frame-card(root.viewer-size / 1px, root.viewer-rim); }
    changed viewer-size => { if (root.projected-card.width > 0 && !root.moving-card) { root.draw-card(); } }
    // Backends without the Windows pre-draw hook still need a clock.
    Timer { running: root.moving-card && !root.sync-card-redraw; interval: 16ms; triggered => { root.draw-card(); } }
    in property <float> tilt-x;
    in property <float> tilt-y;
    callback aim-card(float, float);
    callback frame-card(float, color);
    callback reset-card();
    changed card-menu => {
        if root.card-menu != 0 { card-exit.finish(); }
        if root.card-menu != 5 { root.moving-card = false; }
    }
    // Keep the outgoing layer and its last rendered tilt until the fade ends.
    card-exit := DeckCue { length: 150ms; }
    property <bool> exiting-art;
    out property <bool> card-closing: card-exit.elapsed < card-exit.length;
    property <float> card-exit-progress: root.card-closing ? pow(card-exit.elapsed / card-exit.length, 2) : 0;
    property <bool> viewer-shown: root.card-menu == 5 || (root.card-closing && root.exiting-art);
    property <bool> inspector-shown: root.dialog == 3 || (root.card-closing && !root.exiting-art);
    changed viewer-shown => { if !root.viewer-shown { root.reset-card(); } }
    changed card-closing => { Motion.card-closing = root.card-closing; }
    property <bool> modal-active: root.dialog != 0 || root.card-menu == 5 || root.settings-menu != 0 || root.card-closing;
    changed modal-active => { Motion.modal = root.modal-active; }
    in property <int> card-sort;
    in property <int> deck-colors;
    in property <int> card-types;
    in property <[CardStrip]> card-strips;
    in property <[OptionRow]> card-sets;
    in property <[OptionRow]> card-rarities;
    in-out property <string> card-trait;
    in property <string> card-set-caption;
    in property <string> card-rarity-caption;
    in property <[OptionRow]> card-metadata;
    in property <[OptionRow]> card-numbers;
    in property <[Tile]> card-prints;
    in property <[Ability]> card-abilities;
    in property <string> card-errata;
    in property <Tile> preview-item;
    in-out property <int> preview-slot: -1;
    callback request-preview(string);
    changed scroll-y => {
        root.preview-slot = -1;
        if result-keys.has-focus {
            let top = floor(root.result-index / root.card-columns) * root.pitch + root.scroll-y;
            if top + root.pitch <= 0px || top >= root.card-viewport {
                root.result-index = min(max(0,root.matches - 1), ceil(-root.scroll-y/root.pitch)*root.card-columns);
            }
        }
    }
    callback pick-stat(int, int, int, bool);
    // A cold deck open paints the deck and search controls first. The
    // catalog model is already populated and can keep receiving artwork.
    in property <bool> defer-results;
    property <bool> catalog-shown: root.screen == 1 || root.screen == 2;
    property <length> detail-width: min(408px, root.width * 0.41);
    out property <length> card-width: max(320px, root.browser-width - (root.screen == 1 && root.show-detail && root.matches > 0 ? root.detail-width + 8px : 0px));
    property <bool> narrow-cards: root.card-width < 720px;
    property <length> card-top: root.screen == 2 ? 112px : 76px;
    property <length> quick-top: root.search-top + 46px;
    property <bool> stacked-types: root.card-width < (root.screen == 2 ? 678px : 824px);
    property <length> chip-rows: root.stacked-types ? 76px : 37px;
    // Slide the full-size controls out from under the quick filters. One edge
    // drives both the clip and the result list, including mid-flight reversals.
    // Keep the number targets wide enough to scrub across, even in a split editor.
    out property <bool> stacked-stats: root.card-width < 620px;
    out property <length> filters-top: root.quick-top + root.chip-rows + 8px;
    property <length> filter-pad: 12px;
    property <length> filter-inner: root.card-width - 2 * root.filter-pad;
    // When even one list row won't fit, let the filters use the results area.
    property <bool> filters-fill-pane: root.stacked-stats && root.card-area < 304px;
    out property <bool> filters-cover-results: root.filters-fill-pane && root.show-filters;
    property <length> stat-step: root.filters-fill-pane ? 32px : root.stacked-stats ? 36px : 38px;
    property <length> field-height: 40px;
    out property <length> filters-height: 2 * root.filter-pad + (root.stacked-stats ? 4 : 2) * root.stat-step + 4px + root.field-height;
    // Share a narrow row between both menus and Trait after reserving Clear and three gaps.
    property <length> clear-width: root.filter-inner < 400px ? 52px : root.stacked-stats ? 64px : 88px;
    property <length> choice-width: Motion.snap(min((root.filter-inner - root.clear-width - 24px) / 3,
        clamp(root.filter-inner * 0.21, 128px, 184px)));
    out property <length> choice-step: root.choice-width + 8px;
    property <float> drawer-from;
    drawer-cue := DeckCue {
        length: root.show-filters ? 190ms : 150ms;
    }
    property <float> drawer-rest: pow(1 - drawer-cue.elapsed / drawer-cue.length, 3);
    out property <float> drawer-progress: root.show-filters
        ? 1 - (1 - root.drawer-from) * root.drawer-rest : root.drawer-from * root.drawer-rest;
    property <length> drawer-space: Motion.snap((root.filters-height + 8px) * root.drawer-progress);
    public function toggle-filters() {
        root.drawer-from = root.drawer-progress;
        root.show-filters = !root.show-filters;
        root.preview-slot = -1;
        drawer-cue.play();
    }
    public function restore-filters(open: bool) {
        drawer-cue.finish();
        root.show-filters = open;
    }
    // Start the clipped viewport above the resting cards. Scrolling and
    // hit testing keep their original coordinates as the artwork lifts.
    property <length> lift-room: Motion.snap(4px);
    property <length> results-top: root.quick-top + root.chip-rows + 12px + root.drawer-space;
    out property <length> card-area: self.height - (root.quick-top + root.chip-rows + 12px) - (self.screen == 2 ? 24px : 0px);
    out property <length> card-viewport: max(60px, root.card-area - root.drawer-space);
    // Keep column geometry stable when filtering toggles the scrollbar.
    property <length> card-span: root.card-width - Layout.scroll-gutter;
    out property <int> card-columns: root.card-list ? 1 : max(1, floor((root.card-span + 12px) / 148px));
    property <length> tile-width: (root.card-span + 12px) / self.card-columns - 12px;
    // Keep hover art below the last filter row. Skip loading it if it cannot enlarge the tile.
    property <length> preview-width: min(300px, (root.height - root.results-top - 8px) * 63 / 88);
    // Reserve a full action row at large interface scales. The drawer slides
    // over a stable grid, so its animation must not change the row pitch.
    property <length> result-art-width: root.screen == 2
        ? min(root.tile-width, max(76px, (root.card-area - 50px) * 63 / 88)) : root.tile-width;
    out property <length> pitch: root.card-list ? 83px : root.result-art-width * 88 / 63 + (root.screen == 2 ? 56px : 12px);
    property <int> first-row: max(0, floor(-scroll-y / pitch));
    changed first-row => { if(root.catalog-shown && root.first-row != root.top-row) { root.move-grid(root.first-row); } }
    changed card-columns => { if (root.catalog-shown) { root.move-grid(-1); } }
    changed pitch => { if (root.catalog-shown) { root.move-grid(-1); } }
    changed card-viewport => { if (root.catalog-shown) { root.move-grid(-1); } }
    callback move-grid(int);
    callback drain-art();
    callback poll-background(bool);
    in property <bool> warming;
    Timer { interval: root.grid-loading ? 8ms : 12ms; running: root.loading || root.warming; triggered => {root.drain-art();} }
    callback open-deck(string);
    callback edit-name(string,bool);
    callback adjust(string,int);
    callback inspect(string);
    callback act(string,int);
    in property <int> cap;
    in property <int> side-count;
    in property <string> status;
    in property <string> folder;
    in property <string> heading;
    in property <string> hint;
    in property <bool> side;
    in property <bool> grid;
    in property <bool> deck-grid;
    in property <image> picture;
    in property <bool> filtered;
    property <bool> can-clear-filters: root.filtered || root.only || root.card-sort != root.default-sort || root.card-trait != "";
    in property <int> print-count;
    in property <int> print-index;
    in property <int> draws;
    in property <int> remaining;
    in property <[Tile]> shields;
    in property <[OptionRow]> options;
    in-out property <bool> reveal;
    in-out property <bool> only;
    in-out property <int> order;
    in-out property <int> choice;
    in-out property <string> first;
    in-out property <string> second;
    in-out property <string> match-opponent;
    in-out property <string> match-note;
    in-out property <string> third;
    in-out property <string> fourth;
    in-out property <string> body;
    in-out property <int> settings-section;
    // Keep choices in the window so Escape, touch dismissal and keyboard selection
    // share one path and can never send the user back to the deck library.
    out property <int> settings-menu;
    property <[string]> setting-options;
    property <int> setting-choice;
    property <int> setting-cursor;
    property <length> setting-x;
    property <length> setting-y;
    function open-setting(which: int, labels: [string], current: int, x: length, y: length) {
        root.setting-options = labels;
        root.setting-choice = current;
        root.setting-cursor = current;
        root.setting-x = x;
        root.setting-y = y;
        root.settings-menu = which;
    }
    function pick-setting(i: int) {
        let which = root.settings-menu;
        root.settings-menu = 0;
        if which == 1 { root.act("pref-sort",[0,6,1,2,4,5,3][i]); }
        else if which == 2 { root.act("pref-style",i); }
        else if which == 3 { root.act("pref-rules",i); }
    }
    changed settings-section => { root.settings-menu = 0; }

    in property <int> start-choice;
    in property <int> default-sort;
    in property <string> device-name;
    in property <bool> renamed;
    in property <bool> sync-shown: true;
    in property <int> theme-choice;
    in property <bool> system-colors;
    in property <bool> pure-black;
    in property <bool> usable-accent;
    in property <int> swatch;
    in-out property <int> swatch-key: -1;
    in property <[color]> swatch-colors;
    in-out property <string> theme-hex;
    in property <string> saved-hex;
    in property <int> color-style;
    in property <int> interface-size;
    in property <int> motion;
    in property <bool> reduce-motion;
    changed reduce-motion => {
        Motion.reduced = root.reduce-motion;
        if (root.reduce-motion) {
            root.show-launch = false;
            if return-clock.running {
                if root.scroll-y == root.return-position { root.scroll-y = 0px; }
                root.cancel-return();
            }
            root.reset-card();
            drawer-cue.finish();
            card-exit.finish();
            exit-cue.finish();
            swap-cue.finish();
        }
    }
    in-out property <bool> show-launch;
    in property <bool> show-artwork;
    in property <bool> auto-colors;
    in property <bool> weekly-checks;
    in property <int> rule-index;
    in property <[string]> rule-names;
    in property <string> app-version;
    in property <bool> daily-updates;
    in property <bool> automatic-updates;
    out property <length> reset-center;
    in property <bool> update-supported;
    in property <bool> update-busy;
    in property <int> update-progress: -1;
    in property <string> update-status;
    in property <string> update-action;
    in property <int> tour-stop;
    in-out property <int> practice-copies: 3;
    property <bool> tour-catalog;
    in property <[Tile]> tour-cards;
    public function dismiss() {
        if root.card-closing { return; }
        if (root.settings-menu != 0) {root.settings-menu = 0;}
        else if (root.card-menu == 5 || root.dialog == 3) {
            root.exiting-art = root.card-menu == 5;
            if root.exiting-art { root.card-menu = 0; } else { root.dialog = 0; }
            card-exit.play();
        }
        else if (root.dialog == 24 || root.dialog == 25) {root.act("choose",0);}
        else if (root.dialog == 29) {root.dialog=18;}
        else if (root.dialog == 50) {root.dialog=51;}
        else if (root.dialog == 31) {root.act("pref-tour",6);}
        else if (root.dialog == 21 && root.tour-catalog) {root.act("pref-tour",1);}
        else if (root.dialog != 0) {root.dialog = 0;}
        else if (root.library-menu) {root.library-menu=false;}
        else if (root.card-menu != 0) {root.card-menu=0;}
        else if (root.show-filters) {root.toggle-filters();}
        else if (root.screen==1 && root.show-detail) {root.show-detail=false;}
        else {root.navigate(0);}
    }
    public function focus-search() {
        root.library-menu = false;
        root.card-menu = 0;
        root.settings-menu = 0;
        if (root.show-library) { search.focus(); }
        else {
            if (!root.catalog-shown) { root.navigate(1); }
            card-search.focus();
        }
    }
    forward-focus: keys;
    keys := FocusScope {
        key-pressed(e) => {
            if (e.text == Key.Escape) { root.dismiss(); return accept; }
            if (e.modifiers.control && root.dialog == 0 && root.card-menu != 5 && !root.card-closing) {
                if (e.text == "f") {root.focus-search(); return accept;}
                if (e.text == "w" && root.screen == 2) {root.act("closeTab",0);return accept;}
                if (e.text == Key.Tab) {root.act("cycle",e.modifiers.shift ? -1 : 1);return accept;}
            }
            return reject;
        }
    }
    // Sync and Settings keep the same sidebar, selection and content column.
    if root.section-rail: Rectangle {
        x: 0px; y: root.rail-top; width: root.rail-width; height: parent.height - self.y;
        property <bool> sync: root.screen == 4;
        property <int> current: self.sync ? (root.sync-sending ? 1 : 0) : root.settings-section;
        property <[image]> icons: self.sync ? [@image-url("../assets/sync.svg"), @image-url("../assets/send.svg")]
            : [@image-url("../assets/sliders.svg"), @image-url("../assets/palette.svg"), @image-url("../assets/decks.svg"), @image-url("../assets/database.svg")];
        Rectangle {
            x: 12px; y: 4px + parent.current * 44px; width: parent.width - 24px; height: 40px;
            background: Palette.selected; border-radius: 8px;
            animate y { duration: Motion.medium; easing: cubic-bezier(0.2,0,0,1); }
        }
        for name[i] in (self.sync ? ["Devices", "Send decks"] : ["General", "Appearance", "Deck editor", "Data & updates"]): Action {
            x: 12px; y: 4px + i * 44px; width: parent.width - 24px; height: 40px;
            label: name; glyph: parent.icons[i]; selected: parent.current == i;
            leading: true; plain: true; background: transparent;
            fire => {
                if parent.sync { root.sync-sending = i == 1; }
                else { root.settings-section = i; }
            }
        }
    }
    if root.screen == 3: Rectangle {
        x: 0px; y: 56px; height: root.height - self.y;
        if !root.section-rail: SettingsSegments {
            x: 12px; y: 8px; width: parent.width - 24px; height: 56px;
            labels: ["General", "Theme", "Editor", "Data"]; index: root.settings-section; reduce: root.reduce-motion;
            pick(i) => {root.settings-section = i;}
        }
        settings-scroll := ScrollView {
            x: root.content-left + 8px; y: root.section-rail ? 0px : 72px;
            width: parent.width - self.x - 8px; height: parent.height - self.y;
            content-width: self.visible-width;
            content-height: settings-body.preferred-height;
            property <int> section: root.settings-section;
            property <int> previous: 0;
            property <int> direction: 1;
            property <float> travel: pow(1 - cue.elapsed / cue.length, 3);
            cue := DeckCue { length: 160ms; }
            init => {self.previous = self.section;}
            changed section => {
                self.content-y = 0px;
                self.direction = self.section < self.previous ? -1 : 1;
                self.previous = self.section;
                cue.play();
            }
            changed content-height => { self.content-y = clamp(self.content-y, min(0px, self.visible-height - self.content-height), 0px); }
            settings-body := VerticalLayout {
                y: Motion.snap(settings-scroll.direction * 8px * settings-scroll.travel);
                opacity: 1 - 0.35 * settings-scroll.travel;
                width: root.section-width;
                x: root.section-x - settings-scroll.x + root.page-drift;
                height: self.preferred-height; alignment: start;
                padding-top: root.section-rail ? 16px : 4px; padding-bottom: 16px; spacing: 16px;
                if root.settings-section == 0: SettingsGroup {
                    heading: "Startup and browsing";
                    SettingRow {
                        title: "Open on"; trailing: 312px;
                        SettingsSegments {
                            x: parent.width - self.width; labels: ["Decks", "Cards", "Last screen"];
                            index: root.start-choice; pick(i) => {root.act("pref-start",i);}
                        }
                    }
                    SettingsMenu {
                        title: "Sort cards by"; detail: "Applies to Cards and open deck tabs.";
                        selected: root.settings-menu == 1;
                        labels: ["Oldest", "Newest", "Level", "Cost", "AP", "HP", "Name"];
                        index: [0,2,3,6,4,5,1][root.default-sort];
                        open(options, current, x, y) => {root.open-setting(1,options,current,x,y);}
                    }
                    SettingAction {
                        title: "Welcome tour"; label: "Show again"; glyph: @image-url("../assets/play.svg");
                        activate => {root.act("pref-tour",0);}
                    }
                }
                if root.settings-section == 0: SettingsGroup {
                    heading: "Sync";
                    SettingAction {
                        title: "Device name";
                        detail: root.renamed ? root.device-name + " (after restart)" : root.device-name;
                        label: "Rename"; glyph: @image-url("../assets/edit.svg");
                        activate => {root.act("pref-rename",0);}
                    }
                    SettingsToggle {
                        title: "Show Sync in navigation"; checked: root.sync-shown;
                        detail: "Hiding the tab keeps sync running.";
                        toggled => {root.act("pref-sync",0);}
                    }
                    if !root.sync-shown: SettingAction {
                        title: "Synced devices"; label: "Open Sync"; glyph: @image-url("../assets/sync.svg");
                        activate => {root.act("sync",0);}
                    }
                }
                if root.settings-section == 1: SettingsGroup {
                    heading: "Theme and colors";
                    SettingRow {
                        title: "Theme"; trailing: 312px;
                        SettingsSegments {
                            x: parent.width - self.width; labels: ["System", "Sky", "Twilight"];
                            index: root.theme-choice; pick(i) => {root.act("pref-theme",i);}
                        }
                    }
                    SettingsToggle {
                        title: "Use Windows accent color"; checked: root.system-colors;
                        detail: root.system-colors && !root.usable-accent ? "Windows accent unavailable. Choose a color below." : "";
                        toggled => {root.act("pref-system-colors",0);}
                    }
                    if !root.system-colors || !root.usable-accent: Rectangle {
                        height: 128px;
                        Label { x: 0px; y: 0px; height: 20px; font-weight: 600; font-size: 15px; text: "Theme color"; }
                        for name[i] in ["Lock On","Purple","Blue","Green","Rose","Red","Gold"]: SettingsColor {
                            width: min(48px, (parent.width - 48px) / 7); height: self.width;
                            x: Motion.snap((parent.width - self.width) * i / 6); y: 28px;
                            chosen: root.swatch == i; name: name;
                            shade: root.swatch-colors[3 * i];
                            shade-secondary: root.swatch-colors[3 * i + 1];
                            shade-pale: root.swatch-colors[3 * i + 2];
                            pick => {root.act("pref-swatch",i);}
                        }
                        Field {
                            x: 0px; y: 88px; height: 40px; width: parent.width - 156px;
                            hint: "Hex color, e.g. #2E86C1"; value <=> root.theme-hex;
                            submit => {root.act("pref-hex",1);}
                        }
                        Action {
                            x: parent.width - self.width; y: 88px; width: 144px; height: 40px;
                            label: root.theme-hex == root.saved-hex && root.theme-hex != "" ? "Applied" : "Apply color";
                            glyph: @image-url("../assets/check.svg");
                            available: root.theme-hex != "" && root.theme-hex != root.saved-hex; fire => {root.act("pref-hex",1);}
                        }
                    }
                    if (root.system-colors && root.usable-accent) || root.swatch != 0: SettingsMenu {
                        title: "Color style"; labels: ["Tonal spot", "Neutral", "Vibrant", "Expressive"];
                        index: root.color-style; selected: root.settings-menu == 2;
                        open(options, current, x, y) => {root.open-setting(2,options,current,x,y);}
                    }
                    if root.theme-choice != 1: SettingsToggle {
                        title: "Pure black in dark mode";
                        checked: root.pure-black; toggled => {root.act("pref-black",0);}
                    }
                }
                if root.settings-section == 1: SettingsGroup {
                    heading: "Display";
                    SettingRow {
                        title: "Interface size"; trailing: 312px;
                        SettingsSegments {
                            x: parent.width - self.width; labels: ["Small", "Default", "Large", "Larger"];
                            index: root.interface-size; pick(i) => {root.act("pref-size",i);}
                        }
                    }
                    SettingRow {
                        title: "Animations"; trailing: 312px;
                        SettingsSegments {
                            x: parent.width - self.width; labels: ["System", "Reduced", "Full"];
                            index: root.motion; pick(i) => {root.act("pref-motion",i);}
                        }
                    }
                    SettingsToggle {
                        title: "Show card artwork"; checked: root.show-artwork;
                        toggled => {root.act("pref-artwork",0);}
                    }
                }
                if root.settings-section == 2: SettingsGroup {
                    heading: "Deck layout and rules";
                    SettingsToggle {
                        title: "Show deck as a grid";
                        checked: root.deck-grid; toggled => {root.act("toggle-view",0);}
                    }
                    SettingsToggle {
                        title: "Deck colors only"; checked: root.auto-colors;
                        detail: "Filter available cards when a deck reaches its color limit.";
                        toggled => {root.act("pref-deck-colors",0);}
                    }
                    SettingAction {
                        title: "Deck pane width";
                        detail: root.editor-width > 0px ? round(root.editor-width / 1px) + " px" : "Default";
                        label: "Reset width"; glyph: @image-url("../assets/undo.svg");
                        available: root.editor-width > 0px; activate => {root.act("pref-reset-divider",0);}
                    }
                    if root.rule-names.length > 1: SettingsMenu {
                        title: "Ruleset"; labels: root.rule-names; index: root.rule-index;
                        selected: root.settings-menu == 3;
                        open(options, current, x, y) => {root.open-setting(3,options,current,x,y);}
                    }
                }
                if root.settings-section == 3: SettingsGroup {
                    heading: "App updates";
                    Rectangle {
                        property <bool> downloading: root.update-progress >= 0;
                        property <length> room: self.downloading ? self.width : self.width - 176px - (root.update-action == "" ? 0px : 188px);
                        height: status.y + status.height + (self.downloading ? 30px : 6px);
                        Heading { x: 0px; y: 2px; width: parent.room; text: root.app-version; font-size: 14px; height: 20px; }
                        status := Label {
                            x: 0px; y: 26px; width: parent.room; height: max(18px, self.preferred-height);
                            text: root.update-status; color: Palette.muted; font-size: 13px; wrap: word-wrap;
                        }
                        if root.update-progress >= 0: Rectangle {
                            x: 0px; y: status.y + status.height + 5px; height: 20px;
                            Rectangle {
                                x: 0px; width: parent.width - 56px; height: 6px;
                                border-radius: 3px; background: Palette.button;
                                Rectangle { x: 0px; border-radius: 3px; width: parent.width * clamp(root.update-progress, 0, 100) / 100;
                                    background: Palette.accent; animate width { duration: Motion.medium; easing: ease-out; } }
                            }
                            Label {
                                x: parent.width - 44px; width: 44px; horizontal-alignment: right;
                                text: root.update-progress + "%"; color: Palette.accent; font-weight: 600;
                            }
                        }
                        if root.update-action != "": Action {
                            x: parent.width - 348px; width: 176px; height: 40px;
                            label: root.update-action; prominent: true; fire => {root.act("app-apply",0);}
                        }
                        if root.update-progress < 0: Action {
                            x: parent.width - self.width; width: 160px; height: 40px; available: !root.update-busy;
                            label: root.update-busy ? "Checking…" : "Check for updates";
                            fire => {root.act("app-check",0);}
                        }
                    }
                    if root.update-supported: Rectangle {
                        height: max(108px, update-help.y + update-help.preferred-height + 8px);
                        Label {x:0px; y:0px; height:48px; width:parent.width - 400px; font-weight:600; text:"Update mode";}
                        SettingsSegments {
                            x:parent.width - self.width; y:2px; width:390px;
                            labels:["Manual","Daily","Automatic"]; reduce:root.reduce-motion;
                            index:root.automatic-updates ? 2 : root.daily-updates ? 1 : 0;
                            pick(i)=>{if i != self.index {root.act(["app-manual","app-daily","app-auto"][i],0);}}
                        }
                        update-help := Label {
                            x:0px; y:58px; width:parent.width; height:self.preferred-height;
                            wrap:word-wrap; color:Palette.muted; font-size:13px;
                            text:"Daily checks while Lock On is open. Automatic also downloads updates and installs them on exit.";
                        }
                    }
                }
                if root.settings-section == 3: SettingsGroup {
                    heading: "Card list";
                    SettingAction {
                        title: root.catalog-count + (root.catalog-count == 1 ? " card" : " cards"); detail: root.catalog-update ? "Update available" : "Updates, artwork and imports";
                        label: "Manage"; glyph: @image-url("../assets/sliders.svg"); activate => {root.act("catalog",0);}
                    }
                    SettingsToggle {
                        title: "Check for card updates weekly"; checked: root.weekly-checks;
                        detail: "Checks gcg-api at startup when you use its list.";
                        toggled => {root.act("pref-weekly",0);}
                    }
                }
                if root.settings-section == 3: SettingsGroup {
                    heading: "Backups";
                    SettingAction {
                        title: "Back up all decks"; label: "Save backup"; glyph: @image-url("../assets/export.svg");
                        activate => {root.act("pref-backup",0);}
                    }
                    SettingAction {
                        title: "Import deck backup"; detail: "Restore decks as new copies.";
                        label: "Import"; glyph: @image-url("../assets/download.svg"); activate => {root.act("import",0);}
                    }
                    SettingAction {
                        title: "Private archive";
                        detail: "Includes history, deleted decks, folders, synced settings and the card list. Keep private.";
                        label: "Save archive"; glyph: @image-url("../assets/export.svg"); activate => {root.act("pref-archive",0);}
                    }
                    SettingAction {
                        title: "Restore private archive"; detail: "Adds its decks, folders and history as copies. Your settings and card list stay the same.";
                        label: "Restore"; glyph: @image-url("../assets/download.svg"); activate => {root.act("restore-archive",0);}
                    }
                }
                if root.settings-section == 3: Rectangle {
                    height: reset-row.height + 32px;
                    reset-row := SettingRow {
                        property <length> center-y: self.absolute-position.y + self.height / 2;
                        init => {root.reset-center = self.center-y;}
                        changed center-y => {root.reset-center = self.center-y;}
                        x: 16px; width: parent.width - 32px; trailing: 160px;
                        title: "Reset Lock On"; detail: "Permanently erase data on this PC. Back up your decks first.";
                        Action {
                            x: parent.width - self.width; width: 160px; height: 40px;
                            label: "Delete all data"; glyph: @image-url("../assets/trash.svg");
                            ink: Palette.danger; background: Palette.danger.with-alpha(12%);
                            fire => {root.act("reset-data",0);}
                        }
                    }
                }
            }
        }
    }
    property <bool> playing: root.shields.length > 0;
    in-out property <int> dragging: -1;
    property <length> drag-x;
    property <length> drag-y;
    property <bool> can-drop: root.dragging >= 0 && root.dragging < root.cards.length &&
        root.cards[root.dragging].count < root.cards[root.dragging].limit;
    property <bool> over-deck: drag-x >= divider-x && drag-x < root.width - 12px && drag-y >= 100px && drag-y < root.height - 12px;
    in-out property <length> editor-width;
    in-out property <length> deck-scroll;
    in property <[Bar]> cost-bars;
    in property <[Bar]> level-bars;
    in property <[Bar]> type-shares;
    in property <[Bar]> color-shares;
    in property <string> average-level;
    in property <string> average-cost;
    in property <[int]> analysis-counts;
    in property <[PilotLink]> analysis-links;
    callback find-pilots(string) -> [OptionRow];
    in property <string> analysis-issues;
    in-out property <int> editor-section;
    property <length> right-width: clamp(editor-width > 0px ? editor-width : self.width * 0.375, 386px, max(386px, self.width - 546px));
    property <length> divider-width: 20px;
    property <length> divider-x: self.width - right-width - 12px - divider-width / 2;
    property <length> margin: 24px + root.page-drift;
    property <length> browser-width: root.screen == 2 ? root.divider-x - root.divider-width / 2 - 36px : root.width - 40px;
    in property <[OptionRow]> open-tabs;
    in property <int> active-tab: -1;
    // A removed tab is only a painting. Commands always target the current
    // model, even while the remaining tabs are moving into its space.
    property <length> retiring-x;
    property <length> retiring-width;
    property <string> retiring-title;
    property <bool> retiring-selected;
    exit-cue := DeckCue { length: 120ms; }
    swap-cue := DeckCue { length: 140ms; }
    out property <float> tab-exit: 1 - exit-cue.elapsed / exit-cue.length;
    out property <float> tab-swap: root.screen == 2 ? 1 - swap-cue.elapsed / swap-cue.length : 0;
    public function retire-tab(index:int, title:string) {
        if !root.show-launch && !root.reduce-motion {
            root.retiring-x = root.tab-offset + index * root.tab-width;
            root.retiring-width = root.tab-width - 4px;
            root.retiring-title = title;
            root.retiring-selected = index == root.active-tab;
            exit-cue.play();
        }
    }
    public function swap-deck() {
        if !root.show-launch && !root.reduce-motion {
            page-cue.finish();
            swap-cue.play();
        }
    }
    property <length> tab-left: sync-shown ? 424px : 337px;
    out property <length> tab-width: clamp((root.width - tab-left - 12px) / max(1, open-tabs.length), 96px, 184px);
    in-out property <length> tab-offset;
    property <length> tab-overflow: max(0px, open-tabs.length * tab-width - (root.width - tab-left - 12px));
    function reveal-tab() {
        root.tab-offset = clamp(root.tab-offset, -root.tab-overflow, 0px);
        if (root.active-tab >= 0) {
            root.tab-offset = clamp(root.tab-offset, -(root.active-tab * root.tab-width), root.width - root.tab-left - 12px - (root.active-tab + 1) * root.tab-width);
        }
    }
    changed active-tab => {root.reveal-tab();}
    changed tab-width => {root.reveal-tab();}
    changed tab-overflow => {root.reveal-tab();}
    Rectangle {
        x:0px; y:0px; height:56px; background:Palette.bar;
        WindowMoveArea { TouchArea { double-clicked => { root.maximized = !root.maximized; } } }
        property <length> settings-x: root.sync-shown ? 288px : 201px;
        if root.screen != 2 && (root.screen != 4 || root.sync-shown): Rectangle {
            x: root.screen == 0 ? 12px : root.screen == 1 ? 108px : root.screen == 4 ? 201px : parent.settings-x;
            width: root.screen == 0 ? 92px : root.screen == 1 ? 89px : root.screen == 4 ? 83px : 112px;
            y: 8px; height:40px; border-radius:8px; background: Palette.selected;
            animate x, width { duration:Motion.medium; easing:cubic-bezier(0.2, 0, 0, 1); }
        }
        for name[i] in ["Decks","Cards","Sync","Settings"]: Action {
            visible: i != 2 || root.sync-shown;
            x: [12px,108px,201px,parent.settings-x][i]; y:8px;
            width:[92px,89px,83px,112px][i]; height:40px;
            label:name; plain:true; quiet:true; selected:root.screen == [0,1,4,3][i]; background: transparent;
            glyph:[@image-url("../assets/decks.svg"),@image-url("../assets/cards.svg"),@image-url("../assets/sync.svg"),@image-url("../assets/settings.svg")][i];
            fire=>{keys.focus(); if (i==2) {root.act("sync",0);} else if (root.screen != (i==3 ? 3 : i)) {root.navigate(i==3 ? 3 : i);}}
        }
        Rectangle {
            x:root.tab-left - 12px; width:1px; height:24px; background:Palette.line;
            opacity:root.open-tabs.length>0 ? 1 : 0;
            animate opacity { duration:Motion.short; }
        }
        // Keep the exit in viewport coordinates. Closing the rightmost tab
        // can clamp the scroll offset before the next frame.
        if root.tab-exit > 0: Rectangle {
            x:root.tab-left; width:root.width - root.tab-left - 12px; clip:true;
            Rectangle {
                x:Motion.snap(root.retiring-x); width:root.retiring-width;
                y:Motion.snap(2px + 6px * root.tab-exit); height:40px; border-radius:8px;
                    opacity:root.tab-exit * root.tab-exit;
                background:root.retiring-selected ? Palette.selected : Palette.control;
                Label {x:12px; width:parent.width - 44px; text:root.retiring-title; font-weight:500;
                    color:root.retiring-selected ? Palette.accent : Palette.muted;}
                Glyph {x:Motion.snap(parent.width - 25px); source:@image-url("../assets/x.svg");colorize:Palette.muted;}
            }
        }
        Flickable {
            x:root.tab-left; y:0px; width:root.width - root.tab-left - 12px; height:56px;
            content-x <=> root.tab-offset;
            content-width:max(self.width,root.tab-width * root.open-tabs.length); content-height:self.height;
            for tab[i] in root.open-tabs: Rectangle {
                property <bool> current:i == root.active-tab;
                property <bool> close: current || tab-touch.has-hover || close-tab.has-hover;
                property <length> slot-x:root.tab-width*i;
                property <length> span:root.tab-width;
                animate slot-x, span {duration:Motion.long; easing:cubic-bezier(0.2,0,0,1);}
                x:Motion.snap(self.slot-x); width:Motion.snap(self.slot-x + self.span) - self.x - 4px;
                y:8px; height:40px;
                tab-enter := DeckCue {length:190ms; on-entry:!root.show-launch && !root.reduce-motion;}
                property <float> arrival: 1 - pow(1 - tab-enter.elapsed/tab-enter.length,3);
                // Only the paint rises. Hit targets stay at the final height.
                Rectangle {
                    property <bool> selected: parent.current;
                    property <bool> show-close: parent.close;
                    y:Motion.snap(7px * (1 - parent.arrival));
                    opacity:parent.arrival;
                    border-radius:8px;
                    background:self.selected ? Palette.selected : tab-touch.has-hover || close-tab.has-hover ? Palette.button : Palette.control;
                    animate background { duration:Motion.medium; easing:ease-out; }
                    Label {x:12px; width:parent.width - 44px; text:tab.label;
                        color:parent.selected ? Palette.accent : Palette.muted; font-weight:500;
                        animate color {duration:Motion.short;}
                    }
                    Glyph {x:Motion.snap(parent.width - 25px); source:@image-url("../assets/x.svg");
                        colorize:close-tab.has-hover ? Palette.ink : Palette.muted;
                        opacity:parent.show-close ? 1 : 0; animate opacity { duration:Motion.short; }}
                }
                tab-touch := TouchArea {mouse-cursor:pointer; clicked=>{if !parent.current {root.open-deck(tab.action);}}
                    pointer-event(e)=>{if(e.kind == PointerEventKind.up && e.button == PointerEventButton.middle){root.act("close-at",i);}} }
                close-tab := TouchArea {x:parent.width - 32px; width:32px; mouse-cursor:pointer;
                    accessible-role: button; accessible-label: "Close " + tab.label;
                    accessible-action-default => {root.act("close-at",i);}
                    Tooltip { IconHint { label: "Close deck tab"; } }
                    clicked=>{root.act("close-at",i);}
                    pointer-event(e)=>{if(e.kind == PointerEventKind.up && e.button == PointerEventButton.middle){root.act("close-at",i);}}
                }
            }
        }
    }
    in property <bool> empty-library;
    in property <int> catalog-count;
    in property <[OptionRow]> library-groups;
    in property <int> library-selection;
    in property <int> library-sort;
    in-out property <bool> library-menu;
    in property <[OptionRow]> folder-choices;
    in property <int> folder-picks;
    in property <int> folder-members;
    in property <string> original-list;
    in property <string> list-problem;
    in property <[HistoryRow]> history-rows;
    in property <[Delta]> version-deltas;
    in property <[Delta]> conflict-deltas;
    in property <bool> conflict-deleted;
    in property <int> version-index: -1;
    in property <string> version-title;
    property <length> menu-left: 196px;
    property <bool> return-to-folder;
    property <length> menu-top: 140px;
    function context-at(ax:length,ay:length){
        root.menu-left=clamp(ax - 195px,8px,root.width - 222px);
        root.menu-top=clamp(ay,60px,root.height - 296px);
    }
    in-out property <length> library-scroll;
    in-out property <string> new-folder;
    property <int> moving: -1;
    property <length> move-x;
    property <length> move-y;
    property <length> rail-offset;
    property <length> rail-width: 218px;
    property <length> library-top: 56px + 16px;
    property <length> rail-top: library-top - 4px;
    property <length> first-folder: 184px;
    property <length> folders-top: rail-top + first-folder + rail-offset;
    function library-row(i: int) -> length {
        return i < 3 ? 4px + 44px * i : root.first-folder + (i - 3) * 44px;
    }
    out property <int> drop-folder: root.move-x >= 0px && root.move-x < root.rail-width &&
        root.move-y >= max(root.folders-top,root.rail-top) && root.move-y < min(root.height,
        root.folders-top + (root.library-groups.length - 2)*44px) ? 3 + floor((root.move-y - root.folders-top)/44px) : -1;
    property <length> library-left: root.rail-width + 16px;
    property <bool> show-library:root.screen == 0 && !root.empty-library;
    callback prepare-editor(string);
    property <string> hovered-deck;
    property <bool> primed;
    // Never start work for each tile as the pointer passes across a row.
    changed hovered-deck => {
        if root.hovered-deck == "" { intent.stop(); }
        else if intent.running { intent.restart(); }
        else { intent.start(); }
    }
    intent := Timer {
        running: false; interval: 95ms;
        triggered => {
            self.stop();
            if root.show-library && root.hovered-deck != "" && root.moving < 0 {
                root.primed = true;
                root.prepare-editor(root.hovered-deck);
            }
        }
    }
    Timer {
        interval: 160ms;
        running: root.show-library && !root.primed && root.library-cards.length > 0 && !root.page-loading;
        triggered => {
            root.primed = true;
            root.prepare-editor(root.library-cards[0].id);
        }
    }
    property <length> lib-sort-width:root.width >= 1070px ? 150px : 40px;
    property <length> sort-x: root.width - 236px - root.lib-sort-width;
    if root.show-library: Rectangle {
        width:root.rail-width; x:0px; y:root.rail-top; height:root.height - self.y;
        folders := ScrollView {
            x:0px; width:parent.width - 8px; content-width:self.visible-width;
            content-height: root.library-row(root.library-groups.length) + 52px;
            property <length> row-width: min(root.rail-width - 24px,
                Layout.row-width(self.visible-width, self.content-height, self.visible-height) - 12px);
            content-y <=> root.rail-offset;
            Label {x:24px; y:root.first-folder - 36px; height:32px; text:"Folders"; font-size:14px; color:Palette.muted; font-weight:600;}
            // Keep the active scope visible while moving between folders.
            if root.library-selection >= 0: Rectangle {
                x: 12px; width: folders.row-width; height: 40px;
                y: root.library-row(root.library-selection);
                border-radius: 8px; background: Palette.selected;
                animate y { duration: Motion.medium; easing: cubic-bezier(0.2,0,0,1); }
            }
            for group[i] in root.library-groups: Rectangle {
                x:12px; y: root.library-row(i); width:folders.row-width; height:40px;
                property <bool> chosen: i==root.library-selection || (root.moving>=0 && root.drop-folder==i);
                property <color> ink:chosen && root.moving < 0 ? Palette.accent : Palette.ink;
                background: root.moving >= 0 && root.drop-folder == i ? Palette.highlight :
                    rail-touch.has-hover && !self.chosen ? Palette.line : transparent;
                animate background { duration: Motion.short; }
                border-radius:8px;
                accessible-role: button; accessible-label: group.label + ", " + group.action;
                accessible-action-default => { root.act("library-select",i); }
                scope-key := ButtonKeys {
                    activate => { root.act("library-select",i); }
                    has-menu: i>=3 && i+1<root.library-groups.length;
                    open-menu => {
                        root.return-to-folder=true;
                        root.context-at(310px, self.absolute-position.y + 28px);
                        root.act("library-select",i);
                        root.act("folders",0);
                    }
                    changed enabled => {
                        if self.enabled && root.return-to-folder && i==root.library-selection {
                            root.return-to-folder=false;
                            self.focus();
                        }
                    }
                    changed has-focus => { if self.has-focus { folders.reveal-row(parent.y, parent.height); } }
                }
                if scope-key.has-focus: FocusLine {}
                Glyph {x:Motion.snap(14px);source:i==0 ? @image-url("../assets/decks.svg") : i==1 ? @image-url("../assets/check.svg") : i==2 ? @image-url("../assets/edit.svg") : @image-url("../assets/folder.svg"); colorize:parent.ink;}
                Label {x:40px;width:parent.width - 86px;text:group.label; color:parent.ink; font-weight:500;}
                Label {visible:!scope-key.has-menu || (!rail-touch.has-hover && !scope-key.has-focus);x:parent.width - 37px;width:25px;text:group.action; color:parent.ink; horizontal-alignment:right; font-size:12px;}
                rail-touch := TouchArea {mouse-cursor:pointer;clicked=>{root.act("library-select",i);}
                    pointer-event(e)=>{if(e.kind==PointerEventKind.down && e.button==PointerEventButton.right && i>=3 && i+1<root.library-groups.length){root.context-at(310px,self.absolute-position.y + 28px);root.act("library-select",i);root.act("folders",0);}}}
                if i>=3 && i+1<root.library-groups.length: Rectangle {
                    x:parent.width - 40px;width:38px;height:38px;visible:rail-touch.has-hover || more-folder.has-hover || scope-key.has-focus;
                    property <color> ink: parent.ink; background:parent.chosen ? Palette.selected : Palette.bar;border-radius:8px;
                    Glyph {x:Motion.snap((parent.width - self.width)/2);source:@image-url("../assets/more.svg");colorize:parent.ink;}
                    more-folder := TouchArea {
                        mouse-cursor: pointer;
                        accessible-role: button; accessible-label: "Folder menu for " + group.label;
                        accessible-action-default => { self.clicked(); }
                        Tooltip { IconHint { label: "Folder menu (Shift+F10)"; } }
                        clicked=>{root.context-at(310px,self.absolute-position.y + 28px);root.act("library-select",i);root.act("folders",0);}
                    }
                }
            }
            Action {x:12px;y:root.library-row(root.library-groups.length); width:folders.row-width; height:40px; leading:true; plain:true; selected:root.moving>=0 && root.drop-folder==root.library-groups.length; ink:Palette.accent; glyph:@image-url("../assets/folderplus.svg");label:"New folder";fire=>{root.act("new-folder",0);}}
        }
    }
    search := Field {visible:root.show-library; x:root.library-left + root.page-drift; y:root.library-top; width:max(80px,root.sort-x - root.library-left - 12px);
        value <=> root.query; hint:root.width >= 1260px ? "Search decks, card names or numbers" : "Search decks or cards"; glyph:@image-url("../assets/search.svg"); shortcut:true;
        change=>{root.library-scroll = 0px;root.refresh();} }
    if root.show-library: Rectangle {
        x: root.page-drift;
        Action {
            x:root.sort-x; y:root.library-top; width:root.lib-sort-width; height:40px;
            label: (self.icon-only ? "Sort by " : "") + ["Last edited","Name","Win rate"][root.library-sort];
            glyph: @image-url("../assets/sort.svg"); icon-only: root.lib-sort-width < 100px;
            dropdown: true; selected: root.library-menu;
            fire=>{root.library-menu = !root.library-menu;}
        }
        ViewChoice { x:root.width - 224px; y:root.library-top; list:root.grid; pick(i)=>{root.act("library-view",i);} }
        Action { x:root.width - 136px; y:root.library-top; width:120px; height:40px; prominent:true; label:"New deck"; glyph:@image-url("../assets/plus.svg"); fire=>{root.act("new",0);}}
        library := ScrollView {
            x:root.library-left; y:root.library-top + 56px; width:root.width - self.x - 8px; height:root.height - self.y - 8px;
            content-width:self.visible-width;
            property <int> cols:max(1,floor((self.visible-width + 4px) / (root.grid ? 332px : 296px)));
            property <length> row-width:min(self.visible-width - 8px, Layout.row-width(self.visible-width,self.content-height,self.visible-height));
            property <length> cw:(self.row-width + 16px)/self.cols;
            property <length> step:root.grid ? 92px : 226px;
            content-y <=> root.library-scroll; content-height:ceil(root.library-cards.length / self.cols)*self.step + 4px;
            mouse-drag-pan-enabled:false;
            for deck[i] in root.library-cards: Rectangle {
                x: Motion.snap(mod(i,library.cols)*library.cw); y:floor(i/library.cols)*library.step;
                width: Motion.snap(library.cw - 16px); height:library.step - 16px; border-radius:14px; clip:true;
                property <bool> targeted: deck-key.has-focus || (deck-touch.has-hover && root.moving < 0);
                opacity: root.moving == i ? 0.55 : 1;
                animate opacity {duration:Motion.short;}
                property <float> emphasis: self.targeted ? 1 : 0;
                animate emphasis { duration: Motion.medium; easing: cubic-bezier(0.2,0,0,1); }
                background: Palette.tile;
                Rectangle {
                    background: Palette.accent.with-alpha(deck-touch.pressed ? 0.14 : parent.emphasis * 0.075);
                }
                accessible-role: button;
                accessible-label: deck.title + ", " + deck.subtitle + ", " + deck.count + " of " + deck.limit;
                accessible-action-default => {root.open-deck(deck.id);}
                deck-key := ButtonKeys {
                    activate => {root.open-deck(deck.id);}
                    changed has-focus => {
                        if self.has-focus {
                            library.reveal-row(parent.y, parent.height);
                        }
                    }
                }
                property <length> tx:root.grid ? 122px : 14px;
                property <length> ty:root.grid ? 0px : 130px;
                frame := Rectangle {
                    property <float> zoom: parent.emphasis;
                    // Dissolve a decoded cover over the deck's tint.
                    property <float> shown: deck.filled ? 1 : 0;
                    animate shown { duration: deck.filled ? Motion.long : 0ms; easing: cubic-bezier(0.4, 0, 0.2, 1); }
                    x:1px; y:1px; width:root.grid ? 108px : parent.width - 2px; height:root.grid ? parent.height - 2px : 129px; clip:true;
                    background:deck.tint.with-alpha(18%);
                    // Read shown while empty. Slint is lazy and would otherwise skip the fade.
                    if frame.shown < 1 && !deck.filled && !root.page-loading: Heading {
                        text: deck.caption; horizontal-alignment: center;
                        font-size: root.grid ? 22px : 32px;
                        y: root.grid ? 4px : (parent.height - self.height) / 2; height: 42px;
                    }
                    if root.grid: Rectangle {
                        if deck.filled: Art {item:deck;cover:true;opacity:frame.shown;}
                        Dots {dots:deck.marks; y:parent.height - 32px;}
                    }
                    if deck.filled && !root.grid: Image {
                        source: deck.art; width: parent.width; height: parent.height;
                        image-fit: cover; opacity: frame.shown;
                        transform-scale-x: Motion.reduced ? 1 : 1 + parent.zoom * 0.035;
                        transform-scale-y: self.transform-scale-x;
                    }
                }
                // Give the artwork its own space. Keep colors on the solid title row.
                badges := Dots {
                    visible: !root.grid;
                    dots: deck.marks;
                    x: parent.width - 50px - self.width; y: parent.ty + 11px;
                }
                Heading {
                    x: parent.tx; y: parent.ty + 6px; height: 30px;
                    width: (badges.visible && badges.width > 0px ? badges.x - 10px : parent.width - 46px) - self.x;
                    text: deck.title; font-size: root.grid ? 17px : 18px;
                }
                // Keep status distinct from stock counts, records and timestamps.
                deck-status := Label {
                    x: parent.tx; y: parent.ty + 41px; height: 23px; width: self.preferred-width;
                    text: deck.subtitle; font-size: 13px; font-weight: 600;
                    color: deck.subtitle == "Review" ? Palette.danger :
                        deck.subtitle == "Legal" ? Palette.positive : Palette.muted;
                }
                stock := Label {
                    x: deck-status.x + deck-status.width + 12px; y: deck-status.y; height: deck-status.height;
                    width: self.preferred-width; font-size: 13px;
                    color: Palette.muted; text: deck.count + "/" + deck.limit;
                }
                Label {
                    x: stock.x + stock.width + 12px; y: deck-status.y; height: deck-status.height;
                    width: max(0px, age.x - self.x - 8px); font-size: 13px;
                    color: Palette.muted; text: deck.info;
                }
                age := Label {
                    x:parent.width - self.width - 14px; width: self.preferred-width;
                    y: deck-status.y; height: deck-status.height; text:deck.tag; color:Palette.muted; font-size:12px;
                }
                Rectangle {
                    border-radius: parent.border-radius;
                    border-color: Palette.accent;
                    border-width: parent.targeted ? 2px : 0px;
                }
                deck-touch := TouchArea {
                    mouse-cursor:pointer;
                    changed has-hover => {
                        if self.has-hover {root.hovered-deck = deck.id;}
                        else if root.hovered-deck == deck.id {root.hovered-deck = "";}
                    }
                    moved=>{if(self.pressed && (abs(self.mouse-x - self.pressed-x)>7px || abs(self.mouse-y - self.pressed-y)>7px)){
                        root.moving=i;root.move-x=self.absolute-position.x+self.mouse-x;root.move-y=self.absolute-position.y+self.mouse-y;
                    }}
                    pointer-event(e)=>{if(e.kind==PointerEventKind.up && e.button==PointerEventButton.left){
                        if(root.moving==i){root.moving=-1;root.act("library-move",i);}
                        else if(self.has-hover){root.open-deck(deck.id);}
                    }else if(e.kind==PointerEventKind.cancel){root.moving=-1;}
                    else if(e.kind==PointerEventKind.down && e.button==PointerEventButton.right){root.context-at(self.absolute-position.x+self.mouse-x+195px,self.absolute-position.y+self.mouse-y);root.act("deck-actions",i);}}
                }
                Action {x:parent.width - 42px;y:parent.ty + 3px;width:36px;height:36px;icon-only:true;plain:true;label:"Deck menu"; accessible-label:self.label + " for " + deck.title; glyph:@image-url("../assets/more.svg"); fire=>{root.context-at(self.absolute-position.x+36px,self.absolute-position.y+38px);root.act("deck-actions",i);}}
            }
        }
        if root.matches == 0: Rectangle {
            x:library.x; y:library.y + min(88px, library.height * 0.14); width:library.width; height:88px;
            Heading {
                y:0px; height:32px; horizontal-alignment:center;
                text:root.query != "" ? "No matching decks" : root.library-selection == 1 ? "No legal decks yet"
                    : root.library-selection == 2 ? "All your decks are legal" : "This folder is empty";
            }
            Action {
                y:44px; width:160px; height:40px;
                label: root.query != "" ? "Clear search" : root.library-selection == 1 ? "View drafts" : "Show all decks";
                fire => {
                    if root.query != "" { search.clear(); }
                    else { root.act("library-select", root.library-selection == 1 ? 2 : 0); }
                }
            }
        }
        if root.moving>=0: Rectangle {
            x:clamp(root.move-x + 12px, 8px, root.width - self.width - 8px);
            y:clamp(root.move-y - self.height/2, 8px, root.height - self.height - 8px);
            width:208px; height:48px; border-radius:10px;
            background:root.drop-folder >= 3 ? Palette.selected : Palette.panel;
            drop-shadow-color:#0005; drop-shadow-blur:14px; drop-shadow-offset-y:4px;
            Glyph {x:12px; source:@image-url("../assets/decks.svg"); colorize:Palette.accent;}
            Label {x:40px; width:156px; text:root.library-cards[root.moving].title; font-weight:600;}
        }
        if root.library-menu: Rectangle {
            TouchArea {clicked=>{root.library-menu=false;}}
            library-sort-menu := MenuSurface {
                x:root.sort-x; y:root.library-top + 46px; width:162px; height:132px;
                count:3; initial:root.library-sort; anchor:root.lib-sort-width / 2;
                dismiss => { root.library-menu = false; }
                choose(i) => { root.act("library-sort", i); }
                for label[i] in ["Last edited","Name","Win rate"]: MenuRow {
                    index:i; cursor <=> library-sort-menu.cursor;
                    x:6px; y:6px+40px*i; width:150px; height:40px;
                    selected:root.library-sort==i; label:label;
                    fire=>{library-sort-menu.choose(i);}
                    if self.selected: Glyph {x:parent.width - 28px; source:@image-url("../assets/check.svg"); colorize:Palette.accent;}
                }
            }
        }
    }
    if root.screen == 0 && root.empty-library: Rectangle {
        x:root.page-drift; y:56px; height:root.height - 56px;
        Rectangle {
            property <int> covers: min(3,root.library-cards.length);
            property <length> start: self.covers > 0 ? 184px : 0px;
            width:368px; height:self.start + 264px;
            fan-cue := DeckCue { length:226ms; on-entry:!root.show-launch; }
            for i in self.covers: Image {
                // Paint the center card last. A partial catalog may supply only one or two.
                property <int> slot: parent.covers == 3 ? [0,2,1][i] : i;
                property <float> side: self.slot - (parent.covers - 1) / 2;
                property <float> remaining: pow(1 - clamp((fan-cue.elapsed - i*18ms) / 190ms, 0, 1), 3);
                width:104px; height:145px;
                x:Motion.snap((parent.width - self.width)/2 + self.side * (76px - 40px * self.remaining));
                y:Motion.snap(4px + abs(self.side)*16px + 8px*self.remaining);
                transform-rotation:self.side * 12deg * (1 - self.remaining);
                source:root.library-cards[self.slot].art;
            }
            Heading { y:parent.start; height:36px; font-size:24px; text:"Your first deck"; horizontal-alignment:center; }
            for title[i] in ["New deck","Paste a list","Get decks from a device"]: Action {
                y:parent.start + 56px + i*52px; width:parent.width; height:44px; label:title; prominent:i==0;
                glyph:[@image-url("../assets/plus.svg"),@image-url("../assets/paste.svg"),@image-url("../assets/sync.svg")][i];
                fire=>{if(i==1){root.act("new",0);root.act("paste",0);}else{root.act(i==0 ? "new" : "sync",0);}}
            }
            Action {
                y:parent.start + 220px; width:parent.width; height:40px; plain:true; ink:Palette.accent;
                label:root.catalog-count > 0 ? "Browse " + root.catalog-count + (root.catalog-count == 1 ? " card" : " cards") : "Browse cards";
                glyph:@image-url("../assets/cards.svg"); fire=>{root.navigate(1);}
            }
        }
    }
    if root.screen==2: Rectangle {
        x:12px + root.page-drift; y:100px; width:root.browser-width + 24px; height:root.height - 112px;
        border-radius:14px; background:Palette.tile;
    }
    property <bool> controls-above: root.screen == 2 && root.narrow-cards;
    out property <length> search-top: root.card-top + (root.controls-above ? 46px : 0px);
    property <length> search-pos: root.margin + (root.screen == 2 && !root.controls-above ? 161px : 0px);
    property <length> card-view-pos: root.margin + root.card-width - 76px;
    // Reserve room for a card number and Clear when the view switch shares this row.
    property <length> search-end: root.controls-above ? root.card-view-pos + 76px : root.card-view-pos - 8px;
    property <bool> compact-sort: root.search-end - root.search-pos < 400px;
    property <length> sort-width: root.compact-sort ? 96px : 124px;
    property <length> sort-pos: root.search-end - root.sort-width;
    out property <length> filter-pos: root.sort-pos - 56px;
    property <length> result-count-width: 44px;
    property <[string]> sort-labels: ["Oldest", "Level", "Cost", "Name", "AP", "HP", "Newest"];
    card-search := Field {
        visible: root.catalog-shown;
        x: root.search-pos; y: root.search-top;
        width: max(72px, root.filter-pos - self.x - 8px - root.result-count-width);
        value <=> root.query; hint: self.width < 144px ? "Search" : "Search cards"; shortcut: true;
        show-glyph: self.width >= 168px;
        glyph: @image-url("../assets/search.svg");
        change => {root.refresh();}
        submit => {
            if results.visible && root.matches > 0 {
                result-keys.focus();
                root.reveal-result(0);
            }
        }
    }
    if root.catalog-shown: Label {
        x: root.filter-pos - self.width - 4px; y: root.search-top; width: root.result-count-width; height: 40px;
        horizontal-alignment: center; font-size: 14px; font-weight: 500; color: Palette.muted; text: root.matches;
        accessible-label: root.matches + (root.matches == 1 ? " card" : " cards");
    }
    if root.screen == 2: Rectangle {
        x: root.margin; y: root.card-top; height: 40px; width: 153px;
        background: Palette.control; border-radius: 10px;
        Rectangle {
            x: root.side ? 76px : 4px; y: 4px; width: 73px; height: 32px;
            border-radius: 6px; background: Palette.thumb;
            animate x { duration: Motion.medium; easing: cubic-bezier(0.2,0,0,1); }
        }
        for label[i] in ["Main", "Side"]: Action {
            x:4px + i*73px;y:4px;height:32px;width:73px;label:label;
            glyph:i==0 ? @image-url("../assets/decks.svg") : @image-url("../assets/side.svg");icon-size:16px;type-size:13px;
            selected: root.side == (i == 1); plain: true;
            background: transparent; ink: self.selected ? Palette.thumb-ink : Palette.ink;
            fire => {if (root.side != (i == 1)) {root.act("side",0);}}
        }
    }
    if root.catalog-shown: FilterButton {
        x: root.filter-pos; y: root.search-top;
        expanded: root.show-filters; selected: root.filtered;
        fire => { root.act("filters",0); }
    }
    if root.catalog-shown: Action {
        x: root.sort-pos; y: root.search-top; width: root.sort-width; height: 40px;
        glyph: @image-url("../assets/sort.svg"); has-icon: !root.compact-sort;
        label: root.sort-labels[root.card-sort]; leading: !root.compact-sort; dropdown: true; selected: root.card-menu == 1;
        fire => { root.card-menu = 1; }
    }
    if root.catalog-shown: ViewChoice {
        x: root.card-view-pos; y: root.card-top; list: root.card-list;
        pick(i) => { root.card-list = i == 1; root.move-grid(-1); }
    }
    property <int> colors-shown: root.color-index;
    // Wrap the whole type group together. Even the smallest supported split
    // has room for the labels once Deck colors moves beside the swatches.
    property <bool> compact-types: root.card-width < 450px;
    property <length> type-span: root.card-width + 4px;
    property <[length]> type-start: root.compact-types ?
        [0px, root.type-span * 0.15, root.type-span * 0.30, root.type-span * 0.565, root.type-span * 0.735, root.type-span] :
        [0px, 78px, 158px, 270px, 350px, 458px];
    property <length> extra-x: root.stacked-types ? 216px : root.screen == 2 ? 566px : 674px;
    property <length> extra-y: root.quick-top + 2px;
    if root.catalog-shown: Rectangle {
        x: root.margin; y: root.quick-top; width: root.card-width; height: root.chip-rows;
        for label[i] in ["B", "G", "R", "W", "P"]: Rectangle {
            x: i * 40px - 4px; y: 0px; width: 36px; height: 36px;
            property <bool> chosen: root.active(root.colors-shown, i + 1);
            accessible-role: checkbox; accessible-label: ["Blue","Green","Red","White","Purple"][i];
            accessible-checked: self.chosen;
            accessible-action-default => {root.act("colors", i + 1);}
            color-key := ButtonKeys { activate => {root.act("colors", i + 1);} }
            if color-key.has-focus: FocusLine { border-radius: 18px; }
            Rectangle {
                width: 32px; height: 32px; border-radius: 16px;
                border-width: 2px; border-color: parent.chosen ? Palette.accent : transparent;
                animate border-color { duration: Motion.short; }
                background: Palette.ink.with-alpha(orb.pressed ? 0.18 : orb.has-hover ? 0.12 : 0);
                animate background { duration: Motion.short; }
                Rectangle {
                    width: 24px; height: 24px; border-radius: 12px;
                    property <color> tint: [#3b7be8,#2e9e5b,#d9443b,#d9dde6,#a36dee][i];
                    background: root.colors-shown == 0 || root.active(root.colors-shown,i + 1) ?
                        self.tint : self.tint.mix(Palette.light ? #e4e6ec : #92969f, 32%);
                    border-width: i == 3 ? 1px : 0px; border-color: Palette.muted;
                    animate background { duration: Motion.medium; easing: ease-out; }
                    ColorInitial { text: label; }
                }
            }
            orb := TouchArea { mouse-cursor: pointer; clicked => { root.act("colors", i + 1); } }
        }
        Rectangle { x: 202px; y: 6px; width: 1px; height: 24px; background: Palette.line; }
        for label[i] in ["Unit", "Pilot", "Command", "Base", "Resource"]: Action {
            visible: root.active(root.card-types, i + 1);
            x: (root.stacked-types ? 0px : 216px) + root.type-start[i];
            y: root.stacked-types ? 42px : 2px;
            width: root.type-start[i + 1] - root.type-start[i] - (root.compact-types ? 4px : 8px); height: 32px;
            has-icon: !root.compact-types;
            label: label; selected: root.active(root.type-index, i + 1); type-size: 13px;
            accessible-checked:self.selected;
            border-color:Palette.accent; border-width:self.selected ? 2px : 0px;
            glyph: [@image-url("../assets/unit.svg"),@image-url("../assets/pilot.svg"),@image-url("../assets/command.svg"),@image-url("../assets/base.svg"),@image-url("../assets/resource.svg")][i];
            fire => {root.act("types", i + 1);}
        }
    }
    if root.screen == 1 && root.card-types >= 64: Action {
        x: root.margin + root.extra-x; y: root.extra-y; height: 32px; width: 105px;
        label: "Tokens"; selected: root.type-index >= 64 || root.card-menu == 2; leading: true; dropdown: true;
        fire => {root.card-menu = 2;}
    }
    if root.screen == 2 && root.deck-colors != 0: Action {
        x: root.margin + root.extra-x; y: root.extra-y; height: 32px; width: min(158px,root.card-width - root.extra-x);
        label: self.width >= 158px ? "Current deck colors" : "Deck colors";
        accessible-label:"Current deck colors"; accessible-checked:self.selected;
        accessible-description:"Show only cards in the colors already in this deck";
        type-size:13px; glyph: @image-url("../assets/check.svg"); has-icon:root.only; selected: root.only; fire => {root.act("deck-colors",0);}
    }
    if root.catalog-shown && (root.show-filters || root.drawer-space > 0px): Rectangle {
        x: root.margin; y: root.filters-top; width: root.card-width;
        height: max(0px, root.drawer-space - 8px); clip: true;
        Rectangle {
            x: 0px; y: parent.height - self.height;
            width: parent.width; height: root.filters-height;
            opacity: min(1, root.drawer-progress * 1.6);
            background: Palette.bar; border-radius: 12px;
            // Keep pointer capture and keyboard focus as results replace the cell models.
            for i in 4: CardRange {
                width: root.stacked-stats ? root.filter-inner : Motion.snap((root.filter-inner - 20px) / 2);
                x: root.filter-pad + (root.stacked-stats ? 0px : mod(i,2) * (root.filter-inner - self.width));
                y: root.filter-pad + (root.stacked-stats ? i : floor(i / 2)) * root.stat-step;
                height: root.stat-step - 6px; strip: root.card-strips[i];
                pick(start,end,dragged) => { root.pick-stat(i,start,end,dragged); }
            }
            Rectangle {
                x: root.filter-pad; y: parent.height - root.filter-pad - self.height;
                width: root.filter-inner; height: root.field-height;
                FilterChoice {
                    x: 0px; width: root.choice-width; category: "Set"; value: root.card-set-caption;
                    expanded: root.card-menu == 3; fire => {root.card-menu = 3;}
                }
                FilterChoice {
                    x: root.choice-step; width: root.choice-width; category: "Rarity"; value: root.card-rarity-caption;
                    expanded: root.card-menu == 4; fire => {root.card-menu = 4;}
                }
                Field {
                    x: 2 * root.choice-step; width: clear-filters.x - self.x - 8px;
                    hint: self.width >= 176px ? "Filter by trait" : "Trait"; type-size: 14px;
                    glyph: @image-url("../assets/search.svg"); show-glyph: self.width >= 176px;
                    value <=> root.card-trait; change => {root.act("card-trait",0);}
                }
                clear-filters := Action {
                    x: parent.width - self.width; width: root.clear-width;
                    height: parent.height; label: "Clear"; accessible-label: "Clear filters";
                    glyph: @image-url("../assets/x.svg"); has-icon: !root.stacked-stats;
                    plain: true; ink: Palette.accent; available: root.can-clear-filters;
                    fire => {root.act("clear",0);}
                }
            }
        }
    }
    if root.catalog-shown && root.filters-cover-results: Action {
        x: root.margin; y: root.results-top - 4px; width: root.card-width; height: 36px;
        label: root.matches == 0 ? "No cards match" : root.matches == 1 ? "Show 1 card" : "Show " + root.matches + " cards";
        available: root.matches > 0; prominent: root.matches > 0;
        fire => { root.act("filters",0); }
    }
    property <bool> inline-section: root.card-list && root.screen == 2 && root.card-span < 450px;
    // Grid slots are recycled. Keep a logical position and one tab stop,
    // independent of how many rows have been materialized by the renderer.
    property <int> result-index: 0;
    function reveal-result(index:int) {
        root.cancel-return();
        root.result-index = clamp(index, 0, max(0, root.matches - 1));
        let row = floor(root.result-index / root.card-columns);
        results.reveal-row(results.inset + row * root.pitch, min(root.pitch, root.card-viewport));
    }
    result-keys := FocusScope {
        width:0px; x:0px;
        enabled: results.visible && root.matches > 0 && root.card-menu == 0 && !Motion.modal;
        changed has-focus => {
            if self.has-focus { root.reveal-result(ceil(-root.scroll-y/root.pitch) * root.card-columns); }
        }
        key-pressed(e) => {
            if !self.enabled || e.modifiers.control || e.modifiers.alt { return reject; }
            let delta = root.screen != 2 ? 0 : e.text == "+" ? 1 : e.text == "-" ? -1 : 0;
            if e.text == Key.Return || e.text == Key.Space || delta != 0 {
                let item = root.cards[mod(root.result-index,max(1,root.cards.length))];
                if item.id != "" && item.row == floor(root.result-index / root.card-columns) {
                    if delta == 0 { root.inspect(item.id); }
                    else if delta > 0 ? item.count < item.limit : item.count > 0 { root.adjust(item.id,delta); }
                }
                return accept;
            }
            if e.text == Key.Home { root.reveal-result(0); return accept; }
            if e.text == Key.End { root.reveal-result(root.matches - 1); return accept; }
            let step = e.text == Key.LeftArrow ? -1 : e.text == Key.RightArrow ? 1 :
                e.text == Key.UpArrow ? -root.card-columns : e.text == Key.DownArrow ? root.card-columns : 0;
            if step == 0 { return reject; }
            root.reveal-result(root.result-index + step);
            return accept;
        }
    }
    results := ScrollView {
        visible: root.catalog-shown && !root.defer-results && !root.filters-cover-results;
        opacity:1 - 0.24 * root.tab-swap * root.tab-swap;
        cache-rendering-hint: root.card-menu == 5 || root.tab-swap > 0;
        property <length> inset: root.card-list ? 0px : root.lift-room;
        x: root.margin; y: root.results-top - self.inset; width: root.card-width; height: root.card-viewport + self.inset;
        content-width: self.visible-width;
        content-height: max(self.visible-height, self.inset + ceil(root.matches / root.card-columns) * root.pitch + 52px);
        content-y <=> root.scroll-y;
        grab-vertical => { root.cancel-return(); }
        mouse-drag-pan-enabled: false;
        // A clipped repeater still creates its children. Wait for the deck
        // paint before instantiating the first batch of catalog controls.
        for item[i] in (root.defer-results ? [] : root.cards): Rectangle {
            x: Motion.snap(mod(i,root.card-columns) * (root.tile-width + 12px));
            y: results.inset + Motion.snap(item.row * root.pitch);
            visible: item.id != "";
            property <bool> focused: result-keys.has-focus && item.row * root.card-columns + mod(i,root.card-columns) == root.result-index;
            width: Motion.snap(root.tile-width); height: root.pitch - (root.card-list ? 0px : 12px);
            property <length> lift: !root.card-list && card-hover.has-hover && !self.focused && !Motion.reduced ?
                clamp(self.y + root.scroll-y, 0px, Motion.snap(3px)) : 0px;
            animate lift { duration: Motion.reduced ? 0ms : 100ms; easing: ease-out; }
            property <bool> can-peek: results.visible && !result-keys.has-focus && !return-clock.running && !root.card-list && root.preview-width > root.tile-width &&
                card-hover.has-hover && !card-hover.pressed &&
                root.dialog == 0 && root.card-menu == 0 && root.dragging < 0 && root.drawer-rest == 0;
            changed can-peek => {
                if (!self.can-peek && root.preview-slot == i) { root.preview-slot = -1; }
            }
            Timer {
                interval: 350ms;
                running: parent.can-peek && root.preview-slot != i;
                triggered => {
                    if (parent.can-peek) { root.request-preview(item.id); root.preview-slot = i; }
                }
            }
            property <length> art-height: root.card-list ? 67px : Motion.snap(root.result-art-width * 88 / 63);
            property <length> art-inset: Motion.snap((self.width - root.result-art-width) / 2);
            background: root.card-list && (card-hover.has-hover || self.focused) ? Palette.ink.with-alpha(0.06) : transparent;
            animate background { duration: Motion.short; }
            border-radius: 8px;
            Art {
                x: root.card-list ? 12px : parent.art-inset; y: root.card-list ? 8px : -parent.lift;
                width: root.card-list ? 48px : Motion.snap(root.result-art-width); height: parent.art-height;
                item: item; thumbnail: true; pending: root.grid-loading;
                Rectangle {
                    border-radius: parent.border-radius; border-color: Palette.accent;
                    border-width: (root.screen == 1 && root.show-detail && item.id == root.detail.id) || (root.screen == 2 && item.count > 0) ? 2px : card-hover.has-hover ? 1px : 0px;
                }
            }
            if root.screen == 2: EditRim {
                item: item; border-radius: 8px;
                x:root.card-list ? 0px : parent.art-inset;
                width:root.card-list ? parent.width : Motion.snap(root.result-art-width);
                height: root.card-list ? parent.height : parent.art-height;
                y: -parent.lift;
            }
            if root.screen == 2 && item.other-section != "" && !root.inline-section: Rectangle {
                x: parent.width - (root.card-list ? 198px : 64px + parent.art-inset);
                y: root.card-list ? (parent.height - self.height) / 2 : 7px - parent.lift;
                width:58px; height:23px; border-radius:7px; background:root.card-list ? Palette.button : #14171de8;
                Label {text:item.other-section;font-size:12px;color:root.card-list ? Palette.ink : white;horizontal-alignment:center;font-weight:600;}
            }
            if root.card-list: Rectangle {
                x: 72px; width: parent.width - self.x - (root.screen != 2 ? (parent.width >= 680px ? 264px : 12px) : item.other-section == "" || root.inline-section ? 140px : 206px);
                height: card-title.height + 22px;
                card-title := Label {
                    y: 0px; width: parent.width; height: min(44px, self.preferred-height);
                    text: item.title; font-size: 16px; wrap: word-wrap;
                }
                Label {
                    x: 0px; y: card-title.height + 2px; width: parent.width; height: 20px;
                    font-size: root.inline-section && item.other-section != "" ? 12px : 13px; color: Palette.muted;
                    text: (root.inline-section && item.other-section != "" ? item.other-section + " · " : "") + item.id;
                }
            }
            if root.card-list && root.screen == 1 && self.width >= 680px: Rectangle {
                x:parent.width - 252px; width:240px;
                Label {x:0px; width:100px; text:item.kind; color:Palette.muted;}
                Label {x:104px; width:62px; text:item.level == "" ? "" : "Lv " + item.level;}
                Label {x:168px; width:72px; text:item.cost == "" ? "" : "Cost " + item.cost;}
            }
            card-hover := TouchArea {
                x: 0px; y: 0px; width: parent.width; height: root.card-list ? parent.height : parent.art-height;
                mouse-cursor: pointer;
                accessible-role: button; accessible-label: item.title + " " + item.id;
                accessible-action-default => { root.inspect(item.id); }
                moved => {
                    if result-keys.has-focus { keys.focus(); }
                    if(self.pressed && root.screen == 2 && (abs(self.mouse-x - self.pressed-x) > 7px || abs(self.mouse-y - self.pressed-y) > 7px)){
                        root.dragging = i;
                        root.drag-x = self.absolute-position.x + self.mouse-x;
                        root.drag-y = self.absolute-position.y + self.mouse-y;
                    }
                }
                pointer-event(e) => {
                    if(e.kind == PointerEventKind.up){
                        if(root.dragging == i){
                            root.dragging = -1;
                            if(root.over-deck && item.count < item.limit){root.adjust(item.id,1);}
                        } else if(e.button == PointerEventButton.left && self.has-hover){root.inspect(item.id);}
                    } else if(e.kind == PointerEventKind.cancel){root.dragging = -1;}
                }
            }
            if root.screen == 2: Stepper {
                item: item; width: root.card-list ? 128px : parent.width; height: 38px;
                x: parent.width - self.width; y: root.card-list ? 22px : parent.art-height + 6px;
                adjust(d) => {root.adjust(item.id,d);}
            }
            if self.focused: FocusLine {
                y:0px; height:root.card-list ? parent.height : parent.art-height;
            }
        }
    }
    if root.catalog-shown && !root.filters-cover-results && root.matches == 0: Rectangle {
        x: root.margin; y: root.results-top + min(56px,max(0px, (root.card-viewport - self.height)/2));
        width: root.card-width; height: 84px;
        property <bool> query: root.query != "";
        property <bool> criteria: root.filtered || root.only;
        Heading {
            y:0px; height:32px; horizontal-alignment:center;
            text:parent.query || parent.criteria ? "No matching cards" : "No cards in the card list";
        }
        Rectangle {
            y:40px; height:40px; width:parent.query && parent.criteria ? 272px : 132px;
            if root.query != "": Action { x:0px; width:132px; height:40px; label:"Clear search"; fire=>{card-search.clear();} }
            if root.filtered || root.only: Action {
                x:parent.width - self.width; width:132px; height:40px; label:"Clear filters";
                fire=>{root.act("clear",0);}
            }
        }
    }
    // Travel at most one viewport. A deep jump should never decode every
    // intervening row. Only this action eases the offset, never the wheel.
    property <length> return-from;
    property <length> return-position;
    property <duration> return-start;
    public function cancel-return() { return-clock.stop(); }
    function back-to-top() {
        root.preview-slot = -1;
        if root.reduce-motion {
            root.scroll-y = 0px;
        } else {
            root.return-from = max(root.scroll-y, -root.card-viewport);
            root.return-position = root.return-from;
            root.scroll-y = root.return-position;
            root.return-start = animation-tick();
            return-clock.start();
        }
    }
    return-clock := Timer {
        interval: 16ms; running: false;
        triggered => {
            // Yield immediately to a wheel, thumb drag or a new set of results.
            if !results.visible || root.scroll-y != root.return-position {
                self.stop();
            } else {
                root.return-position = Motion.snap(root.return-from *
                    pow(max(0, 1 - (animation-tick() - root.return-start) / 230ms), 3));
                root.scroll-y = root.return-position;
                if root.return-position == 0px { self.stop(); }
            }
        }
    }
    // Keep the target fixed while its surface fades. A departing button
    // leaves Tab traversal and pointer hit testing immediately.
    out property <bool> jump-focused: jump.keyboard-focus;
    jump := Action {
        property <bool> offered: results.visible && !return-clock.running && -root.scroll-y >= root.card-viewport / 2;
        property <float> reveal: self.offered ? 1 : 0;
        animate reveal { duration: self.offered ? Motion.medium : Motion.short; easing: cubic-bezier(0.2, 0, 0, 1); }
        visible: results.visible && (self.offered || self.reveal > 0);
        available: self.offered;
        opacity: self.reveal;
        selected: return-clock.running;
        x: root.controls-above ? root.card-view-pos - self.width - 8px : root.margin + root.card-width - self.width;
        y: root.controls-above ? root.card-top : root.quick-top; width: 36px; height: 36px;
        label: "Back to top"; glyph: @image-url("../assets/chevu.svg"); icon-only: true;
        fire => { root.back-to-top(); }
    }
    if root.screen == 1 && root.show-detail && root.matches > 0: BrowserDetails {
        cache-rendering-hint: root.card-menu == 5;
        property <float> reveal: pow(1 - detail-cue.elapsed / detail-cue.length, 3);
        opacity: 1 - self.reveal;
        x: parent.width - self.width - 12px + root.page-drift + Motion.snap(self.reveal * 12px); y: 64px; width: root.detail-width; height: root.height - 76px;
        card: root.detail; thumbnail: root.detail-thumbnail; metadata: root.card-metadata; numbers: root.card-numbers;
        abilities: root.card-abilities; errata: root.card-errata;
        printings: root.card-prints; chosen: root.print-index;
        close => {root.show-detail = false; root.move-grid(-1);}
        inspect => {root.card-menu = 5;}
        select-print(index) => {root.act("card-print",index);}
    }
    if root.catalog-shown && root.card-menu > 0 && root.card-menu < 5: Rectangle {
        TouchArea { clicked => {root.card-menu = 0;} }
        catalog-menu := MenuSurface {
            property <bool> sort: root.card-menu == 1;
            property <bool> tokens: root.card-menu == 2;
            property <[OptionRow]> entries: root.card-menu == 3 ? root.card-sets : root.card-rarities;
            count: self.sort ? 7 : self.tokens ? 4 : self.entries.length;
            property <[int]> order: [0,6,1,2,4,5,3];
            initial: self.sort ? [0,2,3,6,4,5,1][root.card-sort] : -1;
            anchor: self.sort ? root.sort-width / 2 : self.choice ? root.choice-width / 2 : 44px;
            dismiss => { root.card-menu = 0; }
            choose(i) => {
                if !self.tokens || root.active(root.card-types, i + 6) {
                    root.act(["","card-sort","types","card-set","card-rarity"][root.card-menu],
                        self.sort ? self.order[i] : self.tokens ? i + 6 : i);
                    root.card-menu = 0;
                }
            }
            property <bool> choice: root.card-menu == 3 || root.card-menu == 4;
            property <length> trigger-y: root.filters-top + root.drawer-space - 8px - root.filter-pad - root.field-height;
            property <length> below: trigger-y + root.field-height + 6px;
            property <length> desired-height: min(296px, self.count * 36px + 12px);
            above: self.choice && self.below + self.desired-height > root.height - 12px
                && self.trigger-y - 6px > root.height - self.below;
            x: self.sort ? root.sort-pos : self.tokens ? root.margin + root.extra-x :
                root.margin + root.filter-pad + (root.card-menu == 3 ? 0px : root.choice-step);
            y: self.choice ? (self.above ? self.trigger-y - self.height - 6px : self.below) :
                min(root.height - self.height - 12px, self.sort ? root.search-top + 44px : root.extra-y + 35px);
            width: self.choice ? max(175px, root.choice-width) : 175px;
            height: self.choice ? min(self.desired-height, (self.above ? self.trigger-y - 6px : root.height - self.below) - 12px) : self.desired-height;
            changed cursor => {
                if self.cursor >= 0 { menu.reveal-row(self.cursor * 36px, 36px); }
            }
            menu := ScrollView {
                x: 6px; y: 6px; width: parent.width - 12px; height: parent.height - 12px;
                content-height: parent.count * 36px; content-width: self.visible-width;
                property <[OptionRow]> entries: parent.entries;
                for i in parent.count: MenuRow {
                    index: i; cursor <=> catalog-menu.cursor;
                    property <int> value: root.card-menu == 1 ? catalog-menu.order[i] : i;
                    x: 0px; y: i * 36px; width: Layout.row-width(menu.visible-width, menu.content-height, menu.visible-height); height: 35px; leading: true; plain: true;
                    label: root.card-menu == 1 ? root.sort-labels[self.value] :
                        root.card-menu == 2 ? ["Unit token","Base token","EX Base","EX Resource"][i] : menu.entries[i].label;
                    selected: root.card-menu == 1 ? root.card-sort == self.value :
                        root.card-menu == 2 ? root.active(root.type-index,i + 6) : menu.entries[i].action != "";
                    glyph: @image-url("../assets/check.svg"); has-icon: self.selected;
                    available: root.card-menu != 2 || root.active(root.card-types, i + 6);
                    fire => { catalog-menu.choose(i); }
                }
            }
        }
    }
    in property <string> editing-id;
    in property <int> deal-id;
    callback card-edited(string, bool, int);
    card-edited(card,side,delta) => {
        if !root.reduce-motion {
            EditFeedback.card = card;
            EditFeedback.side = side;
            EditFeedback.delta = delta;
            EditFeedback.began = animation-tick();
            if clear-edit.running {clear-edit.restart();} else {clear-edit.start();}
        }
    }
    clear-edit := Timer { interval: 230ms; running:false; triggered => { EditFeedback.card = ""; self.stop(); } }
    changed editing-id => { EditFeedback.card = ""; }
    pure callback deck-positions([DeckGroup],int,float) -> [float];
    pure callback current-group([float],float) -> int;
    in property <[ColorDot]> deck-marks;
    in property <image> deck-cover;
    in property <string> first-issue;
    in property <[DeckGroup]> deck-groups;
    // Keep the layout available while a different editor section is open.
    property <length> deck-span: self.right-width - 16px - Layout.scroll-gutter + (self.deck-grid ? 4px : 0px);
    out property <int> deck-columns: self.deck-grid ? max(2,floor(self.deck-span/116px)) : 1;
    property <length> deck-cell: self.deck-span/self.deck-columns;
    property <length> deck-art-width: Motion.snap(self.deck-cell - 10px);
    property <length> deck-art-height: Motion.snap(self.deck-art-width * 88 / 63);
    out property <length> deck-step: self.deck-grid ? self.deck-art-height + 6px + 40px + 8px : 52px;
    out property <length> side-extra: !self.deck-grid && self.deck-span<456px ? 46px : 0px;
    out property <[float]> deck-offsets: self.deck-positions(self.deck-groups,self.deck-columns,self.deck-step/1px);
    property <int> deck-current: self.deck-limit>0px && -self.deck-scroll>=self.deck-limit - 1px
        ? self.deck-groups.length - 1 : self.current-group(self.deck-offsets,-self.deck-scroll/1px);
    // Side is always last. Its narrow, stacked rows only extend the tail.
    property <length> deck-tail: self.side-extra * self.deck-groups[max(0,self.deck-groups.length - 1)].size;
    property <length> deck-extent: self.deck-offsets[self.deck-groups.length] * 1px + self.deck-tail;
    property <length> deck-viewport: self.height - 112px - 112px - 48px;
    out property <length> deck-limit: max(0px, self.deck-extent - self.deck-viewport);
    in property <[OptionRow]> section-items;
    in property <string> section-caption;
    in property <[string]> recent-results;
    in property <[Bar]> by-order;
    in property <[Bar]> by-opponent;
    in-out property <int> edit-order;
    in-out property <int> edit-result;
    in-out property <string> edit-opponent;
    in-out property <string> edit-notes;
    if root.screen == 2: Rectangle {
        x:0px;y:56px;width:root.width;height:36px;background:Palette.surface;clip:true;
        opacity:1 - 0.55 * root.tab-swap * root.tab-swap;
        if root.deck-cover.width > 0: Image {x:parent.width - 340px; y:-86px;width:340px; height:475px;source:root.deck-cover;opacity:0.45;}
        if root.deck-cover.width > 0: Rectangle {x:parent.width - 340px; width:340px; background:@linear-gradient(90deg, Palette.surface, transparent);}
        deck-name := Heading {x:16px; width:min(self.preferred-width,root.width*0.35);font-size:19px;text:root.current;}
        TouchArea {x:deck-name.x;width:deck-name.width;mouse-cursor:pointer;clicked=>{root.act("rename",0);}}
        Action {x:deck-name.x + deck-name.width; width:34px; height:34px; label:"Rename deck"; glyph:@image-url("../assets/edit.svg"); icon-only:true; plain:true; icon-size:16px;
            fire=>{root.draft-name = root.current;root.dialog=2;}}
        dots := Dots {x:deck-name.x + deck-name.width + 40px;dots:root.deck-marks;}
        // Celebrate only a live transition to legal within this editing tab.
        signature := DeckCue { length: 560ms; }
        stamp := Action {
            x:dots.x + dots.width + 8px; y:5px; height:26px;
            width:root.status=="Needs review" ? 124px : 76px;
            property <string> previous-id;
            property <bool> was-draft;
            property <string> state-id:root.editing-id + "/" + root.status;
            property <color> gold:Palette.light ? #935900 : #ffc34d;
            property <float> heat:min(1,signature.elapsed / 110ms,(signature.length - signature.elapsed) / 230ms);
            property <float> check:1 - pow(1 - clamp((signature.elapsed - 70ms)/190ms,0,1),3);
            init => {self.previous-id = root.editing-id; self.was-draft = root.status == "Draft";}
            changed state-id => {
                if self.previous-id == root.editing-id && self.was-draft && root.status == "Legal" {
                    signature.play();
                } else {signature.finish();}
                self.previous-id = root.editing-id;
                self.was-draft = root.status == "Draft";
            }
            label:root.status; icon-only:true; plain:true;
            ink:self.gold.mix(Palette.ink,self.heat*100%);
            border-color:self.gold.mix(Palette.line,self.heat*100%);
            border-width:1px; background:self.gold.mix(Palette.bar,self.heat*16%);
            Rectangle {
                x:Motion.snap((parent.width - status-label.preferred-width - 20px)/2);
                width:14px*stamp.check; height:14px; clip:true;
                Image {x:0px;width:14px;height:14px; colorize:stamp.ink;
                    source:root.status=="Legal" ? @image-url("../assets/check.svg") : @image-url("../assets/edit.svg");}
            }
            status-label := Label {
                x:Motion.snap((parent.width - self.preferred-width + 20px)/2);
                y:-1px; height:parent.height; width:parent.width - self.x - 2px;
                text:root.status; font-size:13px; font-weight:500; color:stamp.ink;
                transform-scale-y:100% - 18% * sin(180deg * stamp.check);
            }
            if signature.elapsed < 360ms: Rectangle {
                x:16px - self.width/2; width:8px + 46px*signature.elapsed/360ms; height:self.width;
                background:stamp.gold.with-alpha(24% * (1 - signature.elapsed/360ms));
                border-radius:self.width/2;
            }
            fire=>{if(root.status=="Needs review"){root.act("conflict",0);}else{root.act("section",1);}}
        }
        if root.status=="Needs review": Action {x:stamp.x + stamp.width + 8px;height:30px;width:175px; label:"Compare versions";glyph:@image-url("../assets/versions.svg");fire=>{root.act("conflict",0);}}
        if root.first-issue!="" && root.status!="Needs review": Label {x:stamp.x + stamp.width + 14px; width:max(0px,parent.width - self.x - 16px);text:root.first-issue; color:Palette.muted;font-size:13px;
            TouchArea {mouse-cursor:pointer;clicked=>{root.act("section",1);}}}
    }
    if root.screen==2: Rectangle {
        x:root.divider-x - root.divider-width / 2; y:100px; width:root.divider-width; height:parent.height - 112px;
        Rectangle {
            width: 4px; height: 56px; border-radius: 2px;
            background: resize.pressed || resize.has-hover ? Palette.accent : Palette.line;
            animate background { duration: Motion.short; }
        }
        resize := TouchArea {mouse-cursor:col-resize;
            moved=>{if(self.pressed){root.editor-width=clamp(root.width - self.absolute-position.x - self.mouse-x - 12px - root.divider-width / 2,386px,root.width - 546px);}}
            pointer-event(e)=>{if(e.kind==PointerEventKind.up){root.act("editor-width",round(root.right-width/1px));}}
            double-clicked=>{root.editor-width=0px;root.act("editor-width",0);}
        }
    }
    if root.screen == 2: right-panel := Rectangle {
        property <int> section: root.editor-section;
        section-cue := DeckCue {length:150ms;}
        changed section => { if root.tab-swap == 0 {section-cue.play();} }
        opacity:1 - 0.32 * root.tab-swap * root.tab-swap;
        cache-rendering-hint: root.card-menu == 5 || root.tab-swap > 0;
        x:root.divider-x + root.divider-width / 2 + root.page-drift; y:100px; width:root.right-width; height:parent.height - 112px;
        background:Palette.tile; border-radius:14px;
        border-color:Palette.accent; border-width:root.can-drop && root.over-deck ? 2px : 0px;
        Label {x:16px;y:12px;width:34px;height:32px;text:"Main";color:Palette.muted;font-size:12px;}
        RollingCount {
            x:48px;y:12px;width:31px;height:32px;count:root.main-count;trailing:true;
            changing:EditFeedback.card!="" && !EditFeedback.side;
            ink:root.main-count > root.cap ? (Palette.light ? #b32644 : #ff939e)
                : root.main-count == root.cap ? (Palette.light ? #9a6200 : #ffc34d) : Palette.accent;
            animate ink {duration:Motion.medium;}
        }
        Label {x:80px;y:12px;width:36px;height:32px;text:"/" + root.cap;font-size:12px;color:Palette.muted;}
        Rectangle {x:112px; y:24px; width:parent.width - 217px; height:6px; background:Palette.line;border-radius:3px;
            Rectangle {
                // Resize with the track immediately. Only a change in deck fullness should tween.
                property <float> fraction: clamp(root.main-count / max(1, root.cap), 0, 1);
                x:0px; width:parent.width * self.fraction; border-radius:3px;
                background:root.main-count > root.cap ? (Palette.light ? #b32644 : #ff939e)
                    : root.main-count == root.cap ? #ffc34d : Palette.accent;
                animate fraction, background {duration:Motion.medium;easing:ease-out;} }
        }
        Action {x:parent.width - 84px;y:12px;width:32px;height:32px;icon-only:true;label:"Export";glyph:@image-url("../assets/export.svg");fire=>{root.act("export",0);}}
        Action {x:parent.width - 44px;y:12px;width:32px;height:32px;icon-only:true;label:"More";glyph:@image-url("../assets/more.svg");fire=>{root.context-at(root.width - 20px,150px);root.act("tools",0);}}
        Rectangle {
            x:12px;y:52px;width:parent.width - 24px;height:40px;border-radius:10px;background:Palette.control;
            property <length> cell:(self.width - 8px)/5;
            Rectangle {
                x:Motion.snap(4px + root.editor-section * parent.cell);
                width:Motion.snap(parent.cell); height:32px; border-radius:7px; background:Palette.selected;
                animate x { duration:Motion.medium; easing:cubic-bezier(0.2,0,0,1); }
            }
            for name[i] in ["Deck","Analysis","Test","Matches","Versions"]: Action {
                x:Motion.snap(4px + i*parent.cell); width:Motion.snap(4px + (i + 1)*parent.cell) - self.x;
                height:32px; border-radius:5px;
                label:name; selected:root.editor-section==i; type-size:13px;
                background:transparent; ink:self.selected ? Palette.accent : Palette.muted;
                icon-size:16px;
                glyph:[@image-url("../assets/decks.svg"),@image-url("../assets/chart.svg"),@image-url("../assets/play.svg"),@image-url("../assets/trophy.svg"),@image-url("../assets/versions.svg")][i];
                has-icon:parent.width>=468px;
                fire=>{root.act("section",i);}
            }
        }
        if root.editor-section==0: Rectangle {
            x:8px;y:104px;width:parent.width - 16px;height:parent.height - 112px;
            Flickable {
                property <length> section-span:min(100px,max(58px,self.width/max(1,root.deck-groups.length)));
                x:0px;y:0px;height:36px;width:parent.width - 80px;content-height:36px;content-width:max(self.width,root.deck-groups.length*self.section-span);
                if root.deck-groups.length > 0 && root.deck-current >= 0: Rectangle {
                    x:Motion.snap(root.deck-current * parent.section-span); width:Motion.snap(parent.section-span) - 2px;
                    height:34px; border-radius:8px; background:Palette.selected;
                    animate x {duration:Motion.medium; easing:cubic-bezier(0.2,0,0,1);}
                }
                for group[i] in root.deck-groups: Action {
                    x:Motion.snap(parent.section-span*i); width:Motion.snap(parent.section-span*(i+1)) - self.x - 2px;height:34px;
                    label:(group.label=="Commands" && self.width<94px ? "Cmd" : group.label) + " " + group.count;
                    accessible-label:group.label + " " + group.count;
                    type-size:self.width<72px ? 11px : 12px; plain:true;
                    background:transparent; selected:root.deck-current==i; accessible-checked:self.selected;
                    fire=>{root.deck-scroll=-min(deck-list.content-height - deck-list.visible-height,root.deck-offsets[i]*1px);}
                }
            }
            ViewChoice {x:parent.width - 74px; y:0px; height:34px; width:74px; list:!root.deck-grid;
                pick(i)=>{if(root.deck-grid == (i==1)){root.act("toggle-view",0);}}}
            deck-list := ScrollView {
                property <length> inset: root.deck-grid ? root.lift-room : 0px;
                x:0px; y:48px - self.inset; height:root.deck-viewport + self.inset;
                content-y <=> root.deck-scroll;
                content-height:max(self.visible-height,self.inset + root.deck-extent);
                content-width:self.visible-width;
                for group[j] in root.deck-groups: Rectangle {
                    x:0px; y:deck-list.inset + Motion.snap(root.deck-offsets[j]*1px); width:root.deck-span;
                    height:(root.deck-offsets[j+1]-root.deck-offsets[j])*1px + (group.label=="Side" ? root.deck-tail : 0px);
                    if j>0 && group.size>0: Heading {x:6px; y:0px; height:34px; text:group.label+"  "+group.count; font-size:14px;}
                    if group.label=="Side" && group.size==0 && root.rows.length>0: Action {
                        x:6px; y:1px; height:32px; width:156px;
                        label:root.side ? "Search Side cards" : "Add to Side";
                        fire=>{if !root.side {root.act("side",0);} root.focus-search();}
                    }
                    for n in group.size: cell := Rectangle {
                        x:Motion.snap(mod(n,root.deck-columns)*root.deck-cell);
                        property <bool> stacked:group.label=="Side" && root.side-extra>0px;
                        y:Motion.snap((j>0 ? 34px : 0px) + floor(n/root.deck-columns)*self.height);
                        property <length> headroom: parent.y + self.y + root.deck-scroll;
                        width:root.deck-cell; height:root.deck-step + (self.stacked ? root.side-extra : 0px);
                        inspect-key := ButtonKeys {
                            activate => {root.act("deck-inspect",group.start+n);}
                            changed has-focus => {
                                if self.has-focus {deck-list.reveal-row(cell.y + deck-list.inset + root.deck-offsets[j]*1px, cell.height);}
                            }
                        }
                        if !root.deck-grid: Rectangle {
                            background:strip.has-hover || inspect-key.has-focus ? Palette.line : transparent; border-radius:8px;
                            animate background {duration:Motion.short;}
                            EditRim {item:root.rows[group.start+n]; border-radius:8px;}
                            Rectangle {x:6px;y:12px;width:27px; height:27px;border-radius:14px;background:root.rows[group.start+n].tint;
                                Label {text:root.rows[group.start+n].cost;horizontal-alignment:center;color:black; font-weight:600;}}
                            Art {x:41px;y:5px;width:30px; height:42px; item:root.rows[group.start+n];}
                            Label {x:81px;y:4px;height:44px;width:strip.width - 91px;wrap:word-wrap;text:root.rows[group.start+n].title; font-size:14px; font-weight:600;}
                            strip := TouchArea {x:0px;y:0px;height:52px;width:parent.width - (cell.stacked ? 0px : group.label=="Side" ? 206px : 118px);
                                accessible-role:button; accessible-label:root.rows[group.start+n].title;
                                accessible-action-default=>{root.act("deck-inspect",group.start+n);}
                                mouse-cursor:pointer;clicked=>{root.act("deck-inspect",group.start+n);}}
                            if inspect-key.has-focus: FocusLine {x:0px; y:0px; width:strip.width; height:strip.height;}
                            if group.label=="Side": Action {x:cell.stacked ? 81px : parent.width - 206px;y:cell.stacked ? 52px : 6px;
                                width:cell.stacked ? parent.width - 207px : 80px;height:40px;label:"To deck";type-size:13px;fire=>{root.act("to-deck",group.start+n);}}
                            Stepper {x:parent.width - 118px;y:cell.stacked ? 52px : 6px;width:110px; item:root.rows[group.start+n];adjust(d)=>{root.act(d>0 ? "deck-inc" : "deck-dec",group.start+n);}}
                        }
                        if root.deck-grid: Rectangle {
                            face := Art {
                                x:5px; y:grid-hit.has-hover && !root.reduce-motion ? -clamp(cell.headroom, 0px, Motion.snap(3px)) : 0px;
                                width:root.deck-art-width; height:root.deck-art-height; item:root.rows[group.start+n]; pending:root.page-loading;
                                animate y {duration:Motion.short;easing:ease-out;}
                                if grid-hit.has-hover || inspect-key.has-focus: FocusLine {}
                                EditRim {item:root.rows[group.start+n];border-radius:8px;}
                            }
                            grid-hit := TouchArea {
                                x:face.x; y:0px; width:face.width; height:face.height;
                                accessible-role:button; accessible-label:face.item.title + " " + face.item.id;
                                accessible-action-default => { root.act("deck-inspect",group.start+n); }
                                mouse-cursor:pointer;clicked=>{root.act("deck-inspect",group.start+n);}
                            }
                            if group.label=="Side": Action {
                                // Keep the name at the bottom of a card back readable.
                                y:face.item.filled ? face.height - 38px : (face.height - self.height) / 2;
                                width:parent.width - 22px;height:32px;
                                label:"To deck";type-size:13px;fire=>{root.act("to-deck",group.start+n);}
                            }
                            Stepper {x:face.x;y:face.height + 6px;width:face.width;item:face.item;adjust(d)=>{root.act(d>0 ? "deck-inc" : "deck-dec",group.start+n);}}
                        }
                    }
                }
            }
            if root.rows.length==0: Rectangle {
                width:parent.width - 32px; height:116px;
                Heading {y:0px; height:28px; horizontal-alignment:center; text:root.side ? "Side deck" : "Your deck is empty";}
                Label {y:32px; height:24px; horizontal-alignment:center; color:Palette.muted;
                    text:root.side ? "Keep extra cards here for later." : "Choose Add or drag a card here.";}
                Action { x:(parent.width - self.width)/2 - (root.side ? 0px : 72px); y:72px; height:40px; width:136px; label:"Search cards"; glyph:@image-url("../assets/search.svg"); fire=>{root.focus-search();} }
                if !root.side: Action {x:parent.width/2 + 4px; y:72px; height:40px; width:136px; label:"Add to Side"; fire=>{root.act("side",0); root.focus-search();}}
            }
        }
        if root.editor-section==1: chart := ScrollView {
            x:16px;y:108px;width:parent.width - 24px;height:parent.height - 122px;
            content-height:mix.y + mix.height;
            property <bool> level-selected;
            property <bool> show-links;
            property <bool> has-links: root.analysis-links.length > 0;
            property <int> missing: root.analysis-links.length - root.analysis-counts[2];
            property <bool> by-level:root.cost-bars.length==0 || (self.level-selected && root.level-bars.length>0);
            property <[Bar]> bars:self.by-level ? root.level-bars : root.cost-bars;
            graph := DeckCue { length: 190ms; on-entry: true; }
            changed by-level => { graph.play(); }
            issues := Rectangle {
                x:0px;y:0px; width:parent.visible-width - Layout.scroll-gutter;
                height:root.analysis-issues=="" ? 0px : warnings.preferred-height + 24px;
                background:Palette.control;border-radius:12px;clip:true;
                warnings := Label {x:12px;width:parent.width - 24px;text:root.analysis-issues;wrap:word-wrap;color:Palette.light ? #9c331b : #ffb4ab;}
            }
            stats := Rectangle {
                x:0px;y:issues.height>0px ? issues.height + 12px : 0px; width:issues.width;height:chart.missing>0 ? 92px : 76px;
                for title[i] in ["Burst","Blockers","Links"]: Rectangle {
                    x:i*self.width; width:parent.width/3;
                    if i==2 && chart.has-links: Rectangle {
                        border-radius:12px;
                        background:chart.show-links ? Palette.selected : link-hit.has-hover ? Palette.control : transparent;
                        animate background {duration:Motion.short;}
                        Glyph {x:Motion.snap(parent.width - 26px);y:39px;size:16px;height:16px;colorize:Palette.accent;
                            source:@image-url("../assets/chevd.svg");
                            transform-rotation:chart.show-links ? 180deg : 0deg;
                            animate transform-rotation {duration: Motion.medium; easing:ease-out;}
                        }
                        link-hit := TouchArea {
                            accessible-role:button;accessible-label:(chart.show-links ? "Hide links" : "Show links") + ", " + root.analysis-counts[2] + " linked, " + chart.missing + " missing";
                            accessible-action-default=>{chart.show-links=!chart.show-links;}
                            mouse-cursor:pointer;clicked=>{chart.show-links=!chart.show-links;}
                        }
                        link-key := ButtonKeys {activate=>{chart.show-links=!chart.show-links;}}
                        if link-key.has-focus: FocusLine {border-radius:12px;}
                    }
                    Label {x:16px;y:10px;height:22px;text:title;color:Palette.muted;font-size:13px;}
                    Heading {x:16px;y:32px;height:34px;text:root.analysis-counts[i];font-size:22px;}
                    if i==2 && chart.missing>0: Label {
                        x:16px;y:64px;height:20px;width:parent.width - 18px;
                        text:chart.missing + " missing";font-size:13px;color:Palette.accent;
                    }
                }
            }
            links := Rectangle {
                x:0px;y:stats.y + stats.height + 12px;width:issues.width;
                height:chart.show-links && chart.has-links ? link-list.preferred-height : 0px;
                clip:true;
                link-list := VerticalLayout {
                    x:0px;y:0px;width:parent.width;height:self.preferred-height;
                    if chart.show-links && chart.has-links: Label {
                        height:26px;color:Palette.muted;font-size:13px;text:"Select a unit to find matching pilots.";
                    }
                    for link[i] in root.analysis-links: VerticalLayout {
                        if chart.show-links && (i==0 || i==root.analysis-links.length - root.analysis-counts[2]): Label {
                            height:34px;font-weight:600;color:Palette.accent;
                            text:link.pilots=="" ? "Missing matching pilots" : "Matched in this deck";
                        }
                        if chart.show-links: LinkEntry {
                            entry:link;
                            lookup(condition)=>{return root.find-pilots(condition);}
                            inspect(id)=>{root.inspect(id);}
                            reveal(top,h)=>{chart.reveal-row(top - chart.absolute-position.y - chart.content-y,h);}
                        }
                    }
                }
            }
            curve := Rectangle {
                x:0px;y:links.y + links.height + (links.height>0px ? 12px : 0px);width:issues.width;
                height:parent.bars.length==0 ? 0px : 272px;clip:true;
                Label {x:16px;y:12px;height:22px;color:Palette.muted;font-size:13px;text:chart.by-level ? "Average level" : "Average cost";}
                Heading {x:16px;y:34px;height:30px;font-size:24px;text:chart.by-level ? root.average-level : root.average-cost;}
                if root.level-bars.length>0 && root.cost-bars.length>0: SettingsSegments {
                    x:parent.width - self.width - 16px;y:16px;width:min(200px,parent.width * 0.45);
                    labels:["Cost","Level"];index:chart.by-level ? 1 : 0;reduce:root.reduce-motion;pick(i)=>{chart.level-selected=i==1;}
                }
                for b[i] in chart.bars: Rectangle {
                    width:(parent.width - 32px)/max(1,chart.bars.length);x:16px + i*self.width;
                    Label {y:bar.y - 26px;height:20px;width:parent.width;text:b.count;font-size:13px;horizontal-alignment:center;
                        color:Palette.ink;font-weight:600;}
                    bar := Rectangle {
                        property <length> target:134px * b.fraction;
                        animate target {duration:Motion.medium; easing:ease-out;}
                        width:min(52px,parent.width * 0.62);
                        height:self.target * (1 - pow(1 - graph.elapsed / graph.length,3)); y:230px - self.height;
                        border-radius:min(2px,self.height / 2);
                        background:Palette.light ? (b.fraction==1 ? #253461 : #7887a9) : (b.fraction==1 ? #c5cdeb : #6f7ca7);
                        animate background {duration:Motion.medium;}
                    }
                    Label {y:235px;height:20px;width:parent.width;text:b.label;font-size:12px;color:Palette.muted;horizontal-alignment:center;}
                }
                Rectangle {x:16px;y:230px;width:parent.width - 32px;height:1px;background:Palette.line;}
            }
            mix := Rectangle {
                x:0px;y:curve.y + curve.height + 12px;width:issues.width;
                height:types.height + colors.height + (types.height + colors.height>0px ? 32px : 0px);
                types := Distribution {x:16px;y:14px;width:parent.width - 32px;title:"Card types";bars:root.type-shares;}
                colors := Distribution {x:16px;y:types.y + types.height + 6px;width:types.width;title:"Colors";bars:root.color-shares;}
            }
        }
        if root.editor-section==3: matches := ScrollView {
            x:16px;y:108px;width:parent.width - 24px;height:parent.height - 122px;
            content-height:log-items.y + log-items.height;
            summary := Rectangle {
                x:0px;y:0px;width:parent.visible-width - Layout.scroll-gutter;height:root.section-items.length==0 ? 46px : 106px + order.height;
                Heading {x:0px; y:0px;height:32px;text:root.section-items.length==0 ? "Record a match" : root.section-caption;}
                if root.section-items.length>0: Rectangle {
                    y:36px;height:62px;
                    Label {x:0px;y:0px;height:20px;font-size:13px;color:Palette.muted;text:root.section-items.length==1 ? "Last game" : "Last " + min(10,root.section-items.length) + " games";}
                    if root.section-items.length>1: Label {x:parent.width - 60px;y:0px;height:20px;width:60px;text:"Latest";horizontal-alignment:right;color:Palette.muted;font-size:13px;}
                    for result[i] in root.recent-results: Rectangle {
                        visible:result!="";
                        x:i*(self.width + 4px);y:24px;height:28px;width:(parent.width - 36px)/10;border-radius:6px;
                        background:result=="W" ? #8794bb55 : result=="L" ? #de536555 : Palette.control;
                        Label {text:result;font-weight:600;horizontal-alignment:center;}
                    }
                }
                order := RecordBars {x:0px;y:98px;entries:root.by-order;}
            }
            entry := Rectangle {
                property <bool> notes;
                x:0px;y:summary.height;width:summary.width;height:(self.notes ? 146px : 98px);
                animate height {duration:Motion.medium; easing:ease-out;}
                Field {x:0px;y:0px;width:parent.width - 158px;hint:"Opponent";value<=>root.match-opponent;}
                for name[i] in ["1st","2nd"]: Action {
                    x:parent.width - 150px + i*54px;y:0px;height:40px;width:46px;label:name;selected:root.choice==i+1;
                    accessible-label:i==0 ? "Went first" : "Went second";
                    fire=>{root.choice=root.choice==i+1 ? 0 : i+1;}}
                Action {x:parent.width - 42px;y:0px;height:40px;width:42px;label:"Notes";icon-only:true;glyph:@image-url("../assets/note.svg");selected:entry.notes || root.match-note!="";fire=>{entry.notes=!entry.notes;}}
                if self.notes: Field {x:0px;y:48px;width:parent.width;hint:"Notes";value<=>root.match-note;
                    opacity:clamp((parent.height - 103px)/43px,0,1);}
                for name[i] in ["Win","Loss","Draw"]: Action {
                    width:(parent.width - 16px)/3;x:i*(self.width+8px);y:parent.height - 50px;height:40px;label:name;
                    accessible-label:["Record win","Record loss","Record draw"][i];
                    fire=>{root.act("log",i);entry.notes=false;}}
            }
            rivals := Rectangle {
                x:0px;y:entry.y + entry.height;width:summary.width;height:root.by-opponent.length==0 ? 0px : opponent-bars.height + 42px;
                visible:root.by-opponent.length>0;
                Label {x:0px;y:0px;height:30px;font-weight:600;text:"By opponent   " + root.by-opponent.length;}
                opponent-bars := RecordBars {
                    x:0px;y:32px;entries:root.by-opponent;selectable:true;
                    select(name)=>{root.match-opponent=name;matches.reveal-row(entry.y,entry.height);}
                    reveal(top,h)=>{matches.reveal-row(top - matches.absolute-position.y - matches.content-y,h);}
                }
            }
            log-items := Rectangle {
                x:0px;y:rivals.y + rivals.height;width:summary.width;height:root.section-items.length>0 ? 36px + root.section-items.length * 64px : 0px;
                if root.section-items.length>0: Label {x:0px;y:0px;height:30px;font-weight:600;text:"Games   " + root.section-items.length;}
                for game[i] in root.section-items: HistoryEntry {
                    y:36px + i*64px; title:game.label; detail:game.action;
                    open=>{root.act("section-action",i);}
                    reveal(top,h)=>{matches.reveal-row(top - matches.absolute-position.y - matches.content-y,h);}
                }
            }
        }
        if root.editor-section==4: versions := ScrollView {
            x:16px;y:108px;width:parent.width - 24px;height:parent.height - 122px;
            content-height:history.height + 8px;
            property <bool> show-changes;
            property <int> limit:20;
            property <int> next-focus:-1;
            property <bool> restoring;
            property <int> shown:min(self.limit,root.history-rows.length);
            property <length> list-offset;
            property <bool> comparing:root.version-index>=0;
            changed comparing => {
                if self.comparing {
                    restore-list.stop();
                    self.content-y = 0px;
                } else {
                    // Let the repeater restore its rows before clamping to the new extent.
                    restore-list.start();
                }
            }
            restore-list := Timer {
                interval:1ms; running:false;
                triggered => {
                    self.stop();
                    versions.content-y = clamp(versions.list-offset, min(0px,versions.visible-height - versions.content-height),0px);
                    // Focus only after scrolling so Flickable won't also pan to an offscreen row.
                    versions.restoring = false;
                }
            }
            history := VerticalLayout {
                x:0px;y:0px;width:parent.visible-width - Layout.scroll-gutter;height:self.preferred-height;spacing:12px;
                if root.version-index>=0: Action {
                    init => { if versions.next-focus >= 0 { self.focus(); } }
                    height:36px;width:160px;label:"All versions";glyph:@image-url("../assets/back.svg");plain:true;leading:true;
                    fire=>{root.act("versions",0);}
                }
                Rectangle {
                    background:Palette.control;border-radius:12px;
                    property <int> count:root.version-index>=0 || versions.show-changes ? root.version-deltas.length : min(3,root.version-deltas.length);
                    height:72px + self.count*48px + (root.version-index<0 && root.version-deltas.length>3 ? 42px : 0px) + (root.version-deltas.length==0 && root.history-rows.length>0 ? 30px : 0px);
                    Heading {x:14px;y:10px;width:parent.width - (root.version-index<0 ? 182px : 28px);height:28px;font-size:16px;text:root.version-index<0 ? "Current deck" : root.version-title;}
                    Label {x:14px;y:38px;width:parent.width - (root.version-index<0 ? 176px : 28px);height:20px;color:Palette.muted;font-size:13px;text:root.version-index<0 ? root.main-count + " main, " + root.side-count + " side" : "Changes if you restore these cards";}
                    if root.version-index<0: Action {x:parent.width - 152px; y:14px;width:136px;label:"Save version";prominent:true;fire=>{root.act("freeze",0);}}
                    if root.version-deltas.length==0 && root.history-rows.length>0: Label {
                        x:14px;y:64px;height:24px;width:parent.width - 28px;color:Palette.muted;text:root.version-index<0 ? "Same cards as version " + root.history-rows.length : "Same cards as the current deck";
                    }
                    for i in self.count: Rectangle {
                        y:62px + i*48px; x:14px;width:parent.width - 28px;height:48px;
                        Label {x:0px;y:4px;height:22px;width:parent.width - 82px;font-weight:600;text:root.version-deltas[i].title;}
                        Label {x:0px;y:26px;width:parent.width - 88px;height:18px;font-size:12px;color:Palette.muted;text:root.version-deltas[i].sub;}
                        Label {x:parent.width - 80px;width:80px;height:parent.height;horizontal-alignment:right;font-weight:600;text:root.version-deltas[i].change;color:root.version-deltas[i].added ? Palette.accent : Palette.ink;}
                    }
                    if root.version-index<0 && root.version-deltas.length>3: Action {y:parent.height - 46px;width:175px;plain:true;ink:Palette.accent;label:versions.show-changes ? "Show less" : "Show all " + root.version-deltas.length;fire=>{versions.show-changes=!versions.show-changes;}}
                }
                if root.version-index>=0: Action {width:200px;height:40px;prominent:true;available:root.version-deltas.length>0;label:"Restore these cards";glyph:@image-url("../assets/undo.svg");fire=>{root.act("restore",0);}}
                if root.version-index<0 && root.history-rows.length>0: Label {height:30px;font-weight:600;text:"Earlier versions   " + root.history-rows.length;}
                for i in (versions.comparing ? 0 : versions.shown): HistoryEntry {
                    property <bool> take-focus: i == versions.next-focus && !versions.restoring;
                    function focus-row() {
                        if self.take-focus {
                            versions.next-focus = -1;
                            self.focus();
                        }
                    }
                    init => { self.focus-row(); }
                    changed take-focus => { self.focus-row(); }
                    icon:root.history-rows[i].local ? @image-url("../assets/desktop.svg") : @image-url("../assets/phone.svg");
                    title:root.history-rows[i].title; detail:root.history-rows[i].sub;
                    open=>{
                        versions.restoring=true;
                        versions.list-offset=versions.content-y;
                        versions.next-focus=self.keyboard-focus ? i : -1;
                        root.act("section-action",i);
                    }
                    reveal(top,h)=>{versions.reveal-row(top - versions.absolute-position.y - versions.content-y,h);}
                }
                if !versions.comparing && versions.shown<root.history-rows.length: Action {
                    label:"Show more versions"; width:188px; height:40px;
                    changed keyboard-focus=>{if self.keyboard-focus {versions.reveal-row(self.absolute-position.y - versions.absolute-position.y - versions.content-y,self.height);}}
                    fire=>{
                        versions.next-focus = self.keyboard-focus ? versions.shown : -1;
                        versions.limit += 20;
                    }
                }
            }
        }
        if root.editor-section==2: Rectangle {
            x:14px;y:110px;width:parent.width - 28px;height:parent.height - 124px;
            if root.main-count < 11 || root.hand.length==0: Label {
                text:root.main-count < 11 ? "Add at least 11 main deck cards to test your hand." :
                    root.main-count > 5000 ? "Practice supports up to 5,000 main deck cards." : "Card numbers are too large for practice.";
                wrap:word-wrap;horizontal-alignment:center;
            }
            if root.main-count >= 11 && root.hand.length>0: Rectangle {
                if test-area.raised<0: Heading {x:0px;y:0px;height:36px;width:parent.width - 108px;text:root.playing ? "Turn " + (root.draws+1) + "  ·  " + root.remaining + " left" : "Opening hand";}
                if test-area.raised>=0: Label {
                    x:0px;y:0px;height:36px;width:parent.width - 108px;wrap:word-wrap;font-weight:600;
                    text:root.hand[test-area.raised].title + (root.hand[test-area.raised].cost=="" ? "" : "  ·  Cost " + root.hand[test-area.raised].cost);
                }
                Action {x:parent.width - 96px; y:0px;width:96px;height:34px;label:"Restart";fire=>{root.act("section-game",0);}}
                deal-clock := DeckCue { length:360ms; on-entry:true; }
                draw-clock := DeckCue { length:260ms; }
                shield-clock := DeckCue { length:360ms; }
                test-area := ScrollView {
                    x:0px;y:42px;width:parent.width;height:parent.height - (root.playing ? 96px : 178px);
                    property <int> deal:root.deal-id;
                    property <int> draws:root.draws;
                    property <bool> revealed:root.playing && root.reveal;
                    property <int> hovered:-1;
                    property <int> focused-index:-1;
                    property <int> raised:self.hovered >= 0 ? self.hovered : self.focused-index;
                    property <length> play-width:self.visible-width - (root.playing ? Layout.scroll-gutter : 0px);
                    property <length> span:min(540px,self.play-width - 12px);
                    property <length> back-width:min(76px,(self.span - 40px)/6);
                    // On short windows reserve the available space for the hand.
                    // Shields become interactive after Keep and stay in the scroller.
                    property <bool> show-shields:root.playing || self.height >= 216px + self.back-width*88/63;
                    property <length> reserve:self.show-shields ? self.back-width*88/63 + 80px : 24px;
                    property <length> face:Motion.snap(clamp((self.height - self.reserve)/1.7,
                        80px,min(148px,self.span*0.30)));
                    property <length> row-step:self.face*1.84 + 34px;
                    property <length> shield-top:floor((root.hand.length - 1)/10)*self.row-step +
                        (root.hand.length <= 5 ? self.face*1.70 + 20px : self.row-step);
                    content-height:self.shield-top + (self.show-shields ? 56px + self.back-width*88/63 : 0px);
                    content-width:self.visible-width;
                    changed deal => {
                        self.content-y=0px;
                        deal-clock.play(); draw-clock.finish(); shield-clock.finish();
                    }
                    changed draws => {
                        if self.draws > 0 {
                            draw-clock.play();
                            let bottom = self.shield-top - 4px;
                            if bottom + self.content-y > self.visible-height {
                                self.content-y = self.visible-height - bottom;
                            }
                        }
                    }
                    changed revealed => {
                        if root.playing {
                            shield-clock.play();
                            if self.revealed { self.reveal-row(self.shield-top, self.content-height - self.shield-top); }
                        }
                    }
                    for i in root.hand.length: FanSlot {
                        index:i; cards:root.hand.length; width:test-area.face;
                        span:test-area.span; row-height:test-area.row-step; area:test-area.play-width;
                        z:test-area.raised==i ? 1 : 0;
                        PracticeFace {
                            property <bool> lifted:test-area.raised == i;
                            property <duration> time:i < 5 ? deal-clock.elapsed - i*18ms
                                : i==root.hand.length - 1 ? draw-clock.elapsed : draw-clock.length;
                            card:root.hand[i]; drawn:max(0,i - 4);
                            arrival:clamp(self.time/190ms,0,1);
                            turn:clamp((self.time - 70ms)/190ms,0,1);
                            y:self.lifted && !Motion.reduced ? -parent.height*0.08 : 0px;
                            x:Motion.reduced || test-area.raised < 0 || floor(test-area.raised/10) != floor(i/10)
                                ? 0px : clamp(i - test-area.raised,-1,1)*10px;
                            transform-scale:self.lifted && !Motion.reduced ? 104% : 100%;
                            animate x,y,transform-scale {duration:Motion.short; easing:ease-out;}
                            if self.lifted: FocusLine {}
                        }
                    }
                    for i in root.hand.length: FanSlot {
                        index:i; cards:root.hand.length; width:test-area.face;
                        span:test-area.span; row-height:test-area.row-step; area:test-area.play-width;
                        z:2;
                        pick := TouchArea {
                            mouse-cursor:pointer;
                            accessible-role:button; accessible-label:root.hand[i].title;
                            accessible-action-default => { root.act("inspect-hand", i); }
                            changed has-hover => {
                                if self.has-hover { test-area.hovered=i; }
                                else if test-area.hovered==i { test-area.hovered=-1; }
                            }
                            clicked=>{root.act("inspect-hand", i);}
                        }
                        key := ButtonKeys {
                            changed has-focus => {
                                if self.has-focus {
                                    test-area.focused-index=i;
                                    test-area.reveal-row(parent.y, parent.height);
                                }
                                else if test-area.focused-index==i { test-area.focused-index=-1; }
                            }
                            activate => {root.act("inspect-hand", i);}
                        }
                    }
                    if test-area.show-shields: Rectangle {
                        x:0px;y:test-area.shield-top;width:test-area.play-width;height:36px;
                        Label {x:0px; text:"Shields   6";font-weight:600;}
                        if !root.playing: Label {x:parent.width - self.width;color:Palette.muted;text:"Set when you keep";}
                        if root.playing: Action {x:parent.width - 116px;width:116px;height:32px;
                            label:root.reveal ? "Hide shields" : "Reveal shields";fire=>{root.reveal=!root.reveal;}}
                    }
                    for i in (test-area.show-shields ? 6 : 0): PracticeFace {
                        property <float> progress:clamp((shield-clock.elapsed - i*18ms - (root.reveal ? 70ms : 0ms))/190ms,0,1);
                        width:test-area.back-width;height:self.width*88/63;
                        x:Motion.snap((test-area.play-width - 6*self.width - 40px)/2 + i*(self.width + 8px));
                        y:test-area.shield-top + 46px;
                        arrival:clamp((deal-clock.elapsed - i*18ms)/190ms,0,1);
                        card:root.shields[i]; turn: !root.playing ? 0 : root.reveal ? self.progress : 1 - self.progress;
                        if root.playing && root.reveal: Rectangle {
                            accessible-role:button; accessible-label:"Shield " + (i+1) + ", " + root.shields[i].title;
                            accessible-action-default => {root.act("inspect-shield", i);}
                            TouchArea {mouse-cursor:pointer;clicked=>{root.act("inspect-shield", i);}}
                            shield-key := ButtonKeys {
                                property <bool> return-here;
                                activate=>{self.return-here=true; root.act("inspect-shield", i);}
                                changed enabled=>{if self.enabled && self.return-here {self.return-here=false; self.focus();}}
                                changed has-focus=>{if self.has-focus {test-area.reveal-row(test-area.shield-top, test-area.content-height - test-area.shield-top);}}
                            }
                            if shield-key.has-focus: FocusLine {}
                        }
                    }
                }
                if !root.playing: Rectangle {
                    x:0px;width:parent.width;y:parent.height - 132px;height:76px;
                    Rectangle {y:0px;height:1px;background:Palette.line;}
                    Label {x:0px;y:8px;height:24px;font-weight:600;color:Palette.accent;text:root.redrawn ? "Mulligan used" : "One mulligan available";}
                    Label {x:0px;y:34px;height:42px;width:parent.width;wrap:word-wrap;vertical-alignment:top;color:Palette.muted;
                        text:root.redrawn ? "Keep this hand to set six shields and start turn 1." : "Put all 5 cards on the bottom of your deck and draw 5 new cards.";}
                }
                if !root.playing && !root.redrawn: Action {x:0px;y:parent.height - 44px;width:parent.width/2 - 5px;label:"Mulligan";glyph:@image-url("../assets/hand.svg");fire=>{root.act("section-game",1);}}
                Action {x:parent.width - self.width;y:parent.height - 44px;width:!root.playing && !root.redrawn ? parent.width/2 - 5px : parent.width;label:root.playing ? "Draw card" : "Keep hand";glyph:root.playing ? @image-url("../assets/cards.svg") : @image-url("../assets/check.svg");available:!root.playing || root.remaining>0;prominent:true;fire=>{root.act("section-game",root.playing ? 3 : 2);}}
            }
        }
        // Soften only the incoming content. No hit targets move during a switch.
        if section-cue.elapsed < section-cue.length: Rectangle {
            x:2px;y:96px;width:parent.width - 4px;height:parent.height - 98px;border-radius:10px;
            background:Palette.tile.with-alpha(48% * pow(1 - section-cue.elapsed / section-cue.length, 2));
        }
    }
    in-out property <bool> sync-sending;
    in property <[OptionRow]> sync-peers;
    in property <[bool]> sync-wait;
    in property <int> paired-count;
    in property <[SendChoice]> send-choices;
    in property <[int]> send-picked;
    in property <[SendChoice]> send-folders;
    in property <int> send-count;
    in property <string> sync-notice;
    in property <string> sync-detail;
    in property <string> sync-confirm;
    in property <string> sync-name;
    in property <string> check-number;
    in property <[string]> sync-inbox;
    in property <image> pair-image;
    in property <string> pair-address;
    in property <string> pair-code;
    in property <int> address-count;
    property <string> selected-count: root.send-count + (root.send-count==1 ? " deck" : " decks");
    if root.screen==4: sync-page := Rectangle {
        x: root.section-x + root.page-drift;
        y:56px; height:root.height - 56px; width:root.section-width;
        property <bool> sending: root.sync-sending;
        changed sending => { sync-list.content-y = 0px; sync-cue.play(); }
        sync-cue := DeckCue { length: 160ms; }
        property <float> shift: pow(1 - sync-cue.elapsed / sync-cue.length, 3);
        Rectangle {
            y:16px; height:80px;
            Glyph {x:16px; size:28px; source:@image-url("../assets/desktop.svg");colorize:Palette.muted;}
            Heading {x:60px;y:16px;height:28px;width:parent.width - 244px;text:root.device-name;}
            Label {x:60px;y:44px;height:20px;text:"This computer";font-size:13px;color:Palette.muted;}
            Label {x:parent.width - 168px;y:16px;height:28px;width:152px;text:"Local network only";horizontal-alignment:right;font-weight:600;}
            Label {x:parent.width - 168px;y:44px;height:20px;width:152px;text:"No account needed";horizontal-alignment:right;color:Palette.muted;font-size:13px;}
        }
        if !root.section-rail: SettingsSegments {
            y:112px; width:parent.width - 16px; height:40px;
            labels: ["Devices", "Send decks"]; index: root.sync-sending ? 1 : 0; reduce: root.reduce-motion;
            pick(i) => {root.sync-sending = i == 1;}
        }
        sync-selection := Rectangle {
            visible:root.sync-sending;
            y:root.section-rail ? 112px : 168px; height:root.sync-sending ? (root.send-count==0 ? 78px : 138px) : 0px;
            border-radius:12px;background:Palette.tile;clip:true;
            if root.send-choices.length==0: Rectangle {
                Label {x:16px;width:parent.width - 184px;text:"Create a deck to send to another device.";}
                Action {x:parent.width - 144px;width:128px;height:40px;label:"New deck";glyph:@image-url("../assets/plus.svg");prominent:true;
                    fire=>{root.act("new",0);}}
            }
            if root.send-choices.length>0: Rectangle {
                Action {x:16px;y:18px;width:156px;height:42px;label:"Choose decks";glyph:@image-url("../assets/plus.svg");prominent:root.send-count==0;
                    fire=>{root.act("select-decks",0);}}
                if root.send-folders.length>0: Action {
                    x:180px;y:18px;width:min(208px,parent.width - 460px);height:42px;leading:true;
                    selected:root.send-folders.length==1 && root.send-folders[0].selected;
                    glyph:self.selected ? @image-url("../assets/check.svg") : @image-url("../assets/folder.svg");
                    label:root.send-folders.length==1 ? root.send-folders[0].label + " (" + root.send-folders[0].count + ")" : "Folders";
                    fire=>{root.act(root.send-folders.length==1 ? "send-folder" : "sync-folders",0);}
                }
                if root.send-count==0 && root.send-choices.length>1 && root.send-choices.length<=50: Action {
                    x:parent.width - 174px;y:18px;width:158px;height:42px;label:"Select all " + root.send-choices.length;plain:true;ink:Palette.accent;
                    fire=>{root.act("send-all",0);}
                }
                if root.send-count>0: Rectangle {
                    Label {x:parent.width - 272px;width:164px;height:42px;y:18px;text:root.selected-count + " selected";horizontal-alignment:right;}
                    Action {x:parent.width - 96px;y:18px;width:80px;height:42px;label:"Clear";plain:true;ink:Palette.accent;fire=>{root.act("send-clear",0);}}
                    picked := Flickable {
                        x:16px;y:73px;height:54px;width:parent.width - 32px;content-height:self.height;
                        content-width:max(self.width,root.send-picked.length*202px);
                        for j[k] in root.send-picked: Action {
                            x:202px*k;y:0px;height:44px;width:194px;leading:true;label:root.send-choices[j].label;
                            accessible-label:"Remove " + self.label + " from selection";
                            changed keyboard-focus=>{if self.keyboard-focus {picked.content-x=clamp(picked.content-x,-self.x,min(0px,picked.width - self.x - self.width));}}
                            glyph:@image-url("../assets/x.svg");selected:true;fire=>{root.act("send-choice",j);}
                        }
                    }
                }
            }
        }
        sync-list := ScrollView {
            x:0px;
            y:sync-selection.y + sync-selection.height + (root.sync-sending ? 16px : 0px)
                + Motion.snap((root.sync-sending ? 8px : -8px) * sync-page.shift);
            opacity: 1 - 0.30 * sync-page.shift;
            width:parent.width;height:parent.height - sync-footer.height - self.y - 8px;
            property <int> others:root.sync-peers.length - root.paired-count;
            property <bool> pairing:root.sync-peers.length==0 && !root.sync-sending && root.pair-code!="";
            property <length> paired-height:root.paired-count>0 ? 64px + root.paired-count*84px : 0px;
            property <length> nearby-y:self.paired-height + (root.paired-count>0 && self.others>0 ? 16px : 0px);
            property <length> nearby-height:self.others>0 ? 64px + self.others*84px : root.paired-count==0 ? (self.pairing ? 316px : 114px) : 0px;
            content-height:self.nearby-y + self.nearby-height + 62px;
            property <length> row-width: Layout.row-width(self.visible-width, self.content-height, self.visible-height);
            content-width:self.visible-width;
            if root.paired-count>0: Rectangle {
                x:0px;y:0px;width:sync-list.row-width;height:parent.paired-height + (parent.others==0 ? 62px : 0px);
                border-radius:12px;background:Palette.tile;
                Heading {x:16px;y:14px;height:28px;font-size:16px;text:"Paired devices   " + root.paired-count;}
            }
            if self.nearby-height>0px: Rectangle {
                x:0px;y:parent.nearby-y;width:sync-list.row-width;height:parent.nearby-height + 62px;
                border-radius:12px;background:Palette.tile;
                if sync-list.others>0: Heading {x:16px;y:14px;height:28px;font-size:16px;text:"Nearby   " + sync-list.others;}
                if root.sync-peers.length==0: Rectangle {
                    x:24px;y:24px;width:parent.width - 48px;height:60px;
                    Heading {x:0px;y:0px;height:28px;text:root.address-count==0 ? "No local network" : "Looking for devices…";font-size:16px;}
                    Label {x:0px;y:32px;height:48px;width:parent.width;color:Palette.muted;wrap:word-wrap;vertical-alignment:top;
                        text:root.address-count==0 ? "Connect both devices to the same local network. Pairing details will appear here." : "Open Lock On on another device on the same network.";}
                }
                if sync-list.pairing: Rectangle {
                    x:24px;y:100px;width:parent.width - 48px;height:200px;
                    Rectangle {y:0px;height:1px;background:Palette.line;}
                    Rectangle {x:0px;y:20px;width:176px;height:176px;border-radius:8px;background:white;
                        Image {source:root.pair-image;width:164px;height:164px;image-fit:contain;image-rendering:pixelated;}}
                    Heading {x:200px;y:16px;height:28px;width:parent.width - 200px;text:"Pair a phone";font-size:16px;}
                    Label {x:200px;y:48px;height:44px;width:parent.width - 200px;wrap:word-wrap;vertical-alignment:top;color:Palette.muted;
                        text:"In Sync on your phone, scan the QR code or enter these details.";}
                    for field[i] in ["Address","Pairing code"]: Rectangle {
                        x:200px;y:92px + i*24px;width:parent.width - 200px;height:24px;
                        Label {x:0px;width:96px;font-size:13px;color:Palette.muted;text:field;}
                        Label {x:104px;width:parent.width - 104px;font-size:16px;font-weight:600;text:i==0 ? root.pair-address : root.pair-code;}
                    }
                    Action {x:200px;y:156px;width:112px;height:40px;label:"New code";fire=>{root.act("new-code",0);}
                        changed keyboard-focus=>{if self.keyboard-focus {sync-list.reveal-row(parent.y + self.y,self.height);}}}
                    if root.address-count>1: Action {x:320px;y:156px;width:136px;height:40px;label:"Next address";fire=>{root.act("address",0);}
                        changed keyboard-focus=>{if self.keyboard-focus {sync-list.reveal-row(parent.y + self.y,self.height);}}}
                }
            }
            for peer[i] in root.sync-peers: Rectangle {
                property <bool> paired:i<root.paired-count;
                property <bool> busy:root.sync-wait[i];
                property <bool> can-start:!root.sync-sending || root.send-choices.length>0;
                x:16px;y:50px + (self.paired ? i*84px : sync-list.nearby-y + (i - root.paired-count)*84px);
                width:sync-list.row-width - 32px;height:76px;border-radius:8px;
                background:device-hit.pressed ? Palette.selected : device-hit.has-hover ? Palette.control : transparent;
                animate background {duration:device-hit.pressed ? 0ms : Motion.short;}
                Image {x:18px;width:22px;height:22px;source:@image-url("../assets/phone.svg");colorize:Palette.ink;}
                Heading {x:56px;y:12px;height:24px;width:parent.width - 186px;text:peer.label;font-size:16px;}
                Label {x:56px;y:40px;height:24px;width:parent.width - 186px;text:peer.action;color:parent.busy ? Palette.accent : Palette.muted;}
                device-hit := TouchArea {enabled:!parent.busy && parent.can-start;mouse-cursor:pointer;clicked=>{root.act("device",i);}}
                Action {
                    x:parent.width - 118px;width:104px;
                    available:parent.busy || parent.can-start;
                    icon-only:!parent.busy && parent.paired && root.paired-count==1 && !root.sync-sending;
                    label:parent.busy ? "Cancel" : !parent.paired ? "Pair" : root.sync-sending ? "Send" : "Sync";
                    accessible-label:self.label + ", " + peer.label;
                    changed keyboard-focus=>{if self.keyboard-focus {sync-list.reveal-row(parent.y,parent.height);}}
                    glyph:parent.busy ? @image-url("../assets/x.svg") : root.sync-sending && parent.paired ? @image-url("../assets/send.svg") :
                        self.icon-only ? @image-url("../assets/chev.svg") : @image-url("../assets/sync.svg");
                    plain:self.icon-only || parent.busy;
                    selected:!self.plain;
                    fire=>{root.act(parent.busy ? "stop-sync" : "device",i);}
                }
            }
            Rectangle {x:16px;width:sync-list.row-width - 32px;y:parent.content-height - 62px;height:1px;background:Palette.line;}
            Action {x:(sync-list.row-width - self.width)/2;y:parent.content-height - 52px;width:174px;label:"Troubleshoot";glyph:@image-url("../assets/info.svg");plain:true;fire=>{root.act("sync-help",0);}
                changed keyboard-focus=>{if self.keyboard-focus {sync-list.reveal-row(self.y,self.height);}}}
        }
        sync-footer := Rectangle {
            height:sync-list.pairing ? (root.sync-notice=="" ? 0px : 34px) : root.sync-notice=="" ? 68px : 102px;
            y: min(parent.height - self.height, sync-list.y + sync-list.content-height + 12px);
            Label {x:0px;y:0px;width:parent.width;height:30px;text:root.sync-notice;color:Palette.muted;}
            property <bool> quick:root.paired-count==1 && !root.sync-sending;
            if !sync-list.pairing && root.address-count>0: Action {x:parent.width - self.width - (sync-footer.quick ? 148px : 0px);y:parent.height - 60px;width:256px;height:42px; prominent:root.sync-peers.length==0 && (!root.sync-sending || root.send-count>0);
                label:"Show QR code and address";glyph:@image-url("../assets/qr.svg");fire=>{root.act("sync-address",0);}}
            if self.quick: Action {x:parent.width - 140px;y:parent.height - 60px;width:132px;height:42px;
                label:root.sync-wait[0] ? "Cancel" : "Sync now";prominent:true;
                glyph:root.sync-wait[0] ? @image-url("../assets/x.svg") : @image-url("../assets/sync.svg");
                fire=>{root.act(root.sync-wait[0] ? "stop-sync" : "device",0);}}
        }
    }
    // Fade the rail against its own background without compositing the
    // scroll view and every folder into a separate offscreen layer.
    if root.travel > 0 && root.content-left > 0px: Rectangle {
        x: 0px; y: root.rail-top; width: root.content-left; height: parent.height - self.y;
        background: Palette.bar.with-alpha(root.travel * 0.40);
    }
    // A single translucent wash avoids a full-window opacity layer per panel.
    // Keep the navigation bar, dialogs and pointer targets independent of the fade.
    if root.travel > 0: Rectangle {
        x: root.content-left; y: 56px; width: root.width - self.x; height: root.height - self.y;
        border-top-left-radius: 18px; border-top-right-radius: 18px;
        background: Palette.surface.with-alpha(root.travel * 0.20);
    }
    if (root.dialog>=22 && root.dialog<=24) || (root.dialog>=40 && root.dialog<=43): Rectangle {
        background:#00000088;
        TouchArea {clicked=>{if (root.dialog==24) {root.act("choose",0);} else {root.dialog=0;}}}
        sync-modal := Arrival {
            width:560px;
            height:root.dialog==22 ? 460px : root.dialog==23 ? 254px : root.dialog==40 ? 484px : root.dialog==41 ? 308px :
                root.dialog>=42 ? min(540px,root.height - 64px) :
                238px + (root.dialog==24 ? (root.check-number!="" ? 70px : min(212px,root.sync-inbox.length*36px)) : 0px);
            y:(parent.height - self.height)/2 + self.rise;
            background:Palette.panel;border-color:Palette.line;border-width:1px;border-radius:16px;
            TouchArea {}
            Heading {x:24px;y:16px;height:40px;width:parent.width - 48px;text:root.heading;}
            if root.dialog==22: Rectangle {
                Label {x:24px;y:56px;width:parent.width - 48px;height:60px;vertical-alignment:top;wrap:word-wrap;text:"With " + root.sync-name;}
                for title[i] in ["Replace this computer’s library","Replace the other device’s library","Merge both ways"]: Rectangle {
                    x:24px;y:120px + i*82px + (i==2 ? 32px : 0px);width:parent.width - 48px;height:74px;
                    background:mode-touch.has-hover ? Palette.selected : Palette.control;border-radius:12px;
                    animate background { duration: Motion.short; }
                    Label {x:16px;y:12px;width:parent.width - 54px;height:24px;font-weight:600;text:title;}
                    Label {x:16px;y:38px;width:parent.width - 54px;height:24px;color:Palette.muted;
                        text:i==0 ? "Replace everything here with the other library." : i==1 ? "Replace everything there with this library." : "Combine both libraries. Both devices keep their settings.";}
                    Glyph {x:Motion.snap(parent.width - 26px);size:16px;source:@image-url("../assets/chev.svg");colorize:Palette.muted;}
                    accessible-role:button;accessible-label:title + ", " + root.sync-name;
                    function choose() { root.act("choose",i==2 ? 1 : i+2); }
                    accessible-action-default=>{self.choose();}
                    mode-touch := TouchArea {mouse-cursor:pointer;clicked=>{parent.choose();}}
                    mode-key := ButtonKeys {in-modal:true;activate=>{parent.choose();}}
                    if mode-key.has-focus: FocusLine {border-radius:parent.border-radius;}
                }
                Label {x:24px;y:280px;height:32px;text:"Or keep both";color:Palette.muted;}
                Action {in-modal:true;x:24px;y:parent.height - 58px;width:156px;label:"Forget device";glyph:@image-url("../assets/trash.svg");plain:true;fire=>{root.act("choose",4);}}
            }
            if root.dialog==23 || root.dialog==24: Rectangle {
                Label {x:24px;y:56px;width:parent.width - 48px;height:root.dialog==23 ? 124px : 104px;text:root.sync-detail;wrap:word-wrap;vertical-alignment:top;}
                if root.dialog==24 && root.check-number!="": Rectangle {
                    x:24px;y:158px;height:70px;width:parent.width - 48px;border-radius:10px;background:Palette.control;
                    Heading {text:root.check-number;color:Palette.accent;font-size:30px;horizontal-alignment:center;}
                }
                if root.dialog==24 && root.sync-inbox.length>0: ListView {
                    x:24px;y:158px;width:parent.width - 48px;height:parent.height - 238px;
                    for name in root.sync-inbox: Label {x:0px;width:parent.visible-width - Layout.scroll-gutter;height:36px;text:name;}
                }
                Action {in-modal:true;x:parent.width - 306px;y:parent.height - 60px;width:118px;label:root.dialog==24 ? "Decline" : "Cancel";plain:true;fire=>{root.act("choose",0);}}
                Action {in-modal:true;x:parent.width - 180px;y:parent.height - 60px;width:156px;label:root.sync-confirm;prominent:true;fire=>{root.act("choose",1);}}
            }
            if root.dialog==40: Rectangle {
                Label {x:24px;y:54px;width:parent.width - 48px;height:48px;wrap:word-wrap;text:"On your phone, open Sync and scan this code, or enter the address and pairing code below.";color:Palette.muted;}
                Rectangle {y:112px;width:232px;height:232px;border-radius:8px;background:white;
                    Image {source:root.pair-image;width:220px;height:220px;image-fit:contain;image-rendering:pixelated;}}
                Heading {y:356px;height:40px;width:parent.width - 48px;text:root.pair-address + "     ·     " + root.pair-code;horizontal-alignment:center;}
                if root.address-count>1: Action {in-modal:true;x:24px;y:parent.height - 58px;width:144px;label:"Next address";fire=>{root.act("address",0);}}
                Action {in-modal:true;x:root.address-count>1 ? 180px : 24px;y:parent.height - 58px;width:136px;label:"New code";fire=>{root.act("new-code",0);}}
            }
            if root.dialog==41: Rectangle {
                for advice[i] in ["Open Lock On on both devices and connect to the same Wi-Fi network.","Guest networks can block connections between devices. Try your main network.","Allow Lock On through Windows Firewall on private networks."]: Label {
                    x:24px;y:60px + i*58px;height:52px;width:parent.width - 48px;wrap:word-wrap;text:advice;
                }
                if root.address-count>0: Action {in-modal:true;x:24px;y:parent.height - 58px;width:252px;glyph:@image-url("../assets/qr.svg");label:"Show QR code and address";fire=>{root.act("sync-address",0);}}
            }
            if root.dialog==22 || root.dialog==40 || root.dialog==41: Action {
                in-modal:true;
                x:parent.width - 124px;y:parent.height - 58px;label:"Close";plain:true;ink:Palette.accent;fire=>{root.dialog=0;}
            }
            if root.dialog==42 || root.dialog==43: Rectangle {
                Label {x:24px;y:52px;height:36px;text:root.selected-count + (root.send-count>50 ? " selected · Choose at most 50" : " selected");color:Palette.muted;}
                send-list := ListView {
                    x:24px;y:94px;width:parent.width - 48px;height:parent.height - 172px;
                    for entry[i] in (root.dialog==42 ? root.send-choices : root.send-folders): Rectangle {
                        x:0px;width:parent.visible-width - Layout.scroll-gutter;height:52px;
                        Action {in-modal:true;width:parent.width;x:0px;height:46px;leading:true;
                            changed keyboard-focus=>{if self.keyboard-focus {send-list.reveal-row(parent.y,parent.height);}}
                            selected:entry.selected;
                            label:entry.label + (root.dialog==43 ? "   ·   " + entry.count : "");
                            glyph:self.selected ? @image-url("../assets/check.svg") : root.dialog==43 ? @image-url("../assets/folder.svg") : @image-url("../assets/decks.svg");
                            fire=>{root.act(root.dialog==42 ? "send-choice" : "send-folder",i);}
                        }
                    }
                }
                Action {in-modal:true;x:24px;y:parent.height - 60px;plain:true;label:"Clear";fire=>{root.act("send-clear",0);}}
                Action {in-modal:true;x:parent.width - 124px;y:parent.height - 60px;label:"Done";prominent:true;available:root.send-count<=50;fire=>{root.act("send-picked",0);}}
            }
        }
    }
    // No pointer target here. Hover stays on the original card, even at a window edge.
    if root.catalog-shown && !root.card-list && root.card-menu == 0 && root.dialog == 0 &&
        root.preview-slot >= 0 && root.preview-slot < root.cards.length &&
        root.preview-item.id == root.cards[root.preview-slot].id: Art {
        item: root.preview-item;
        peek := DeckCue {length:120ms; on-entry:true;}
        opacity: 1 - pow(1 - peek.elapsed/peek.length,3);
        width: root.preview-width; height: self.width * 88 / 63;
        property <length> anchor: root.margin + mod(root.preview-slot, root.card-columns) * (root.tile-width + 12px);
        property <length> top: root.results-top + root.scroll-y + root.cards[root.preview-slot].row * root.pitch;
        x: self.anchor + root.tile-width + self.width + 12px <= root.width ?
            self.anchor + root.tile-width + 12px : max(0px, self.anchor - self.width - 12px);
        y: clamp(self.top + (root.tile-width - self.width) * 44 / 63, root.results-top, root.height - self.height - 8px);
    }
    if root.dragging >= 0 && root.dragging < root.cards.length: Rectangle {
        lift := DeckCue {length:Motion.reduced ? 1ms : 140ms; on-entry:true;}
        x:root.drag-x - 43px;y:root.drag-y - 58px;width:86px;height:116px;
        transform-scale:1 - 0.12*pow(1 - lift.elapsed/lift.length,3);
        background:root.over-deck && root.can-drop ? Palette.accent : Palette.control; border-radius:12px;
        drop-shadow-color:#0006; drop-shadow-blur:16px; drop-shadow-offset-y:6px;
        Art {x:4px;y:4px;width:78px;height:108px;item:root.cards[root.dragging];}
        if !root.can-drop: Rectangle {
            height:32px; background:Palette.panel;
            Label {text:"At limit"; horizontal-alignment:center;}
        }
    }
    if root.settings-menu != 0: Rectangle {
        TouchArea { clicked => {root.settings-menu = 0;} }
        MenuSurface {
            count: root.setting-options.length; cursor <=> root.setting-cursor;
            choose(i) => {root.pick-setting(i);}
            dismiss => {root.settings-menu = 0;}
            width: 216px; height: min(8,root.setting-options.length) * 40px + 12px;
            x: clamp(root.setting-x + 176px - self.width, 8px, parent.width - self.width - 8px);
            above: root.setting-y + 46px + self.height > parent.height - 8px;
            anchor: root.setting-x + 156px - self.x;
            y: clamp(self.above ? root.setting-y - self.height - 6px : root.setting-y + 46px,
                     8px, parent.height - self.height - 8px);
            ScrollView {
                x: 6px; y: 6px; width: parent.width - 12px; height: parent.height - 12px;
                content-height: root.setting-options.length * 40px; content-width: self.visible-width;
                property <int> cursor: root.setting-cursor;
                init => {self.reveal-row(self.cursor * 40px, 40px);}
                changed cursor => {self.reveal-row(self.cursor * 40px, 40px);}
                for label[i] in root.setting-options: Rectangle {
                    x: 0px; y: i * 40px; height: 40px; border-radius: 7px;
                    width: Layout.row-width(parent.visible-width, parent.content-height, parent.visible-height);
                    accessible-role: button; accessible-label: label; accessible-checked: root.setting-choice == i;
                    accessible-action-default => {root.pick-setting(i);}
                    background: root.setting-cursor == i ? Palette.selected : transparent;
                    Label { x: 12px; width: parent.width - 44px; text: label; color: root.setting-choice == i ? Palette.accent : Palette.ink; }
                    if root.setting-choice == i: Glyph { x: parent.width - 28px; source: @image-url("../assets/check.svg"); colorize: Palette.accent; }
                    TouchArea { mouse-cursor: pointer; moved => {root.setting-cursor = i;} clicked => {root.pick-setting(i);} }
                }
            }
        }
    }
    if root.dialog==18 || root.dialog==29: Rectangle {
        background:#00000088;
        TouchArea {clicked=>{root.dialog=0;}}
        Arrival {
            width:root.pasting-list ? 520px : 560px;height:min(root.height - 48px,root.pasting-list ? 616px : 506px);
            y:(root.height - self.height)/2 + self.rise;
            background:Palette.light ? #fff : Palette.panel;border-radius:24px;
            TouchArea {}
            Heading {x:24px;y:16px;height:44px;font-size:24px;
                text:root.dialog==29 ? (root.import-archive ? "Restore archive" : "Review import") : root.pasting-list ? "New deck" : "Import decks";}
            if root.dialog==18: Rectangle {
                x:24px;y:70px;width:parent.width - 48px;height:parent.height - 94px;
                property <length> form-height:root.import-backup ? 0px : root.pasting-list ? 154px : 56px;
                if !root.import-backup: Field { in-modal: true;
                    x:0px;y:0px;width:parent.width;height:44px;hint:"Deck name";value<=>root.first;
                }
                if root.pasting-list && !root.import-backup: Rectangle {
                    y:54px;height:92px;
                    Flickable {
                        x:0px;y:0px;width:parent.width;height:40px;content-height:40px;
                        content-width:max(self.width,(root.library-groups.length - 3)*132px);
                        for n in max(0,root.library-groups.length - 3): Action { in-modal: true;
                            property <string> folder: n+4==root.library-groups.length ? "" : root.library-groups[n+3].label;
                            x:n*132px;width:126px;height:34px;label:root.library-groups[n+3].label;
                            glyph:@image-url("../assets/folder.svg");selected:root.new-folder==self.folder;
                            fire=>{root.new-folder=self.folder;}
                        }
                    }
                    Field { in-modal: true; x:0px;y:48px;width:parent.width;hint:"New or existing folder";value<=>root.new-folder;}
                }
                if root.pasting-list: SettingsSegments { in-modal: true;
                    y:parent.form-height;width:parent.width;labels:["Empty","Paste a list"];index:1;reduce:root.reduce-motion;
                    pick(i)=>{if(i==0){root.draft-name=root.first;root.dialog=1;}}
                }
                Label {x:0px;y:parent.form-height + (root.pasting-list ? 52px : 0px);
                    height:26px;font-weight:600;text:root.import-backup ? "Lock On backup" : "Deck list or code";}
                TextEdit {
                    x:0px;y:parent.form-height + (root.pasting-list ? 84px : 32px);
                    width:parent.width;height:parent.height - self.y - 108px;
                    text<=>root.body;font-family:"Consolas";font-size:14px;init=>{self.focus();}
                    placeholder-text:root.import-example;
                }
                Label {x:0px;y:parent.height - 104px;width:parent.width;height:54px;wrap:word-wrap;
                    color:Palette.muted;text:root.import-summary!="" ? root.import-summary :
                        "Paste a list or deck code, or open a deck file or Lock On backup.";}
                Action { in-modal: true; x:0px;y:parent.height - 42px;width:114px;height:42px;label:"Open file";fire=>{root.act("file",0);}}
                Action { in-modal: true; x:parent.width - 250px;y:parent.height - 42px;width:92px;height:42px;plain:true;label:"Cancel";fire=>{root.dialog=0;}}
                Action { in-modal: true; x:parent.width - 150px;y:parent.height - 42px;width:150px;height:42px;
                    label:root.pasting-list && !root.import-backup ? "Create" : "Review import";
                    prominent:true;available:root.body!="";fire=>{root.act("preview",0);}}
            }
            if root.dialog==29: Rectangle {
                x:24px;y:68px;width:parent.width - 48px;height:parent.height - 92px;
                Label {x:0px;y:0px;height:24px;text:root.options[0].label;color:Palette.muted;}
                ScrollView {
                    y:38px;height:parent.height - 98px;content-width:self.visible-width;
                    content-height:max(0,root.options.length - 2)*56px;
                    for n in max(0,root.options.length - 2): Rectangle {
                        x:0px;y:n*56px;width:Layout.row-width(parent.visible-width,parent.content-height,parent.visible-height);height:52px;background:Palette.control;border-radius:8px;
                        Label {x:12px;width:parent.width - 24px;wrap:word-wrap;text:root.options[n+2].label;}
                    }
                }
                Action { in-modal: true; x:parent.width - 250px;y:parent.height - 42px;width:92px;height:42px;plain:true;label:root.import-archive ? "Cancel" : "Back";fire=>{root.act("choose",1);}}
                Action { in-modal: true; x:parent.width - 150px;y:parent.height - 42px;width:150px;height:42px;
                    prominent:true;label:root.import-archive ? "Restore copies" : "Import copies";fire=>{root.act("choose",0);}}
            }
        }
    }
    if root.dialog==21 || root.dialog==25: Rectangle {
        background:#00000088;
        TouchArea {clicked=>{root.dismiss();}}
        Arrival {
            property <length> link-space: root.catalog-link-open ? 56px : 0px;
            width:560px;height:min(root.height - 24px, root.dialog==25 ? 472px : 544px + self.link-space);
            y:(root.height - self.height)/2 + self.rise;
            animate height {duration:Motion.medium;easing:ease-in-out;}
            background:Palette.light ? #fff : Palette.panel;border-radius:24px;clip:true;
            TouchArea {}
            Heading {x:24px;y:16px;height:44px;font-size:20px;text:root.dialog==25 ? "Review card list" : "Card list";}
            if root.dialog==21: ScrollView {
                x:24px;y:68px;width:parent.width - 34px;height:parent.height - 144px;
                content-height: 400px + parent.link-space;
                content-width: self.visible-width;
                changed content-height => { self.content-y = 0px; }
                Rectangle {
                    x:0px;y:0px;width:parent.visible-width - 14px;height:parent.content-height;
                    Heading {x:0px;y:0px;width:parent.width - 130px;height:26px;text:root.catalog-title;font-size:16px;}
                    Label {x:parent.width - 130px;y:0px;width:130px;height:26px;text:root.catalog-count+" cards";
                        horizontal-alignment:right;font-weight:600;}
                    Label {x:0px;y:28px;width:parent.width;height:22px;font-size:13px;color:Palette.muted;
                        text:root.catalog-version + " · " + root.catalog-installed;}
                    Label {x:0px;y:52px;width:parent.width;height:22px;color:root.catalog-update ? Palette.accent : Palette.muted;
                        text:root.catalog-official ? root.hint : "Source · " + root.catalog-source;}
                    Action {in-modal:true;x:0px;y:86px;width:root.catalog-official ? (parent.width - 8px)/2 : parent.width;height:42px;prominent:true;
                        glyph:root.catalog-official && !root.catalog-update ? @image-url("../assets/sync.svg") : @image-url("../assets/download.svg");
                        label:root.catalog-official ? (root.catalog-update ? "Download update" : "Check for updates") : "Get card list from gcg-api";
                        available:root.hint!="Checking…";fire=>{root.act("download",0);}}
                    if root.catalog-official: Action {in-modal:true;x:parent.width - self.width;y:86px;width:(parent.width - 8px)/2;height:42px;
                        label:"Download artwork";glyph:@image-url("../assets/download.svg");fire=>{root.act("install-art",0);}}
                    Label {x:0px;y:144px;height:24px;color:Palette.muted;font-size:13px;
                        text:"Review a different card list before replacing yours.";}
                    Action {in-modal:true;x:0px;y:176px;width:parent.width;height:44px;plain:true;leading:true;
                        glyph:@image-url("../assets/folder.svg");label:"Import from file (.json)";fire=>{root.act("local",0);}}
                    Action {in-modal:true;x:0px;y:224px;width:parent.width;height:44px;plain:true;leading:true;
                        glyph:@image-url("../assets/paste.svg");label:"Import from link";fire=>{root.catalog-link-open=!root.catalog-link-open;}}
                    DownArrow {x:Motion.snap(parent.width - 30px);y:224px;height:44px;
                        colorize:Palette.muted;transform-rotation:root.catalog-link-open ? 180deg : 0deg;
                        animate transform-rotation {duration:Motion.short;}
                    }
                    if root.catalog-link-open: Rectangle {
                        x:0px;y:276px;width:parent.width;height:40px;
                        Field {in-modal:true;x:0px;width:parent.width - 112px;height:40px;hint:"HTTPS card list link";value<=>root.first;
                            border-width:1px;border-color:Palette.line;}
                        Action {in-modal:true;x:parent.width - 104px;width:104px;height:40px;label:"Preview";available:root.first!="";fire=>{root.act("download",1);}}
                    }
                    Action {in-modal:true;x:0px;y:parent.height - 128px;width:parent.width;height:44px;plain:true;leading:true;
                        glyph:@image-url("../assets/cards.svg");label:"Use included sample";fire=>{root.act("sample-catalog",0);}}
                    Label {x:0px;y:parent.height - 68px;width:parent.width;height:68px;color:Palette.muted;
                        font-size:12px;wrap:word-wrap;vertical-alignment:top;
                        text:"Contains data from gcg-api (https://gcgapi.com), made available under the Open Database License (ODbL) v1.0. Not affiliated with Bandai. Gundam, card text and card images are copyright Bandai.";}
                }
            }
            if root.dialog==21: Action {in-modal:true;x:parent.width - 112px;y:parent.height - 64px;width:88px;height:40px;
                label:"Close";fire=>{root.dismiss();}}
            if root.dialog==25: Rectangle {
                x:24px;y:74px;width:parent.width - 48px;height:parent.height - 98px;
                ListView {
                    y:0px;height:parent.height - 62px;
                    for item[i] in root.options: Rectangle {
                        height:max(36px,catalog-line.preferred-height + 12px);
                        catalog-line := Label {
                            x:0px;width:parent.width - Layout.scroll-gutter;wrap:word-wrap;text:item.label;
                            color:item.action=="warning" ? (Palette.light ? #ad4016 : #ffb49c) : i==1 ? Palette.muted : Palette.ink;
                            font-weight:i==0 ? 700 : 400;font-size:i==0 ? 18px : 14px;
                        }
                    }
                }
                Action {in-modal: true; x:parent.width - 266px;y:parent.height - 42px;width:92px;height:42px;plain:true;label:"Cancel";fire=>{root.act("choose",0);}}
                Action {in-modal: true; x:parent.width - 166px;y:parent.height - 42px;width:166px;height:42px;
                    prominent:true;label:root.catalog-is-update ? "Update" : "Replace card list";fire=>{root.act("choose",1);}}
            }
        }
    }
    in property <string> export-title;
    in property <string> export-file;
    in property <[Tile]> export-cards;
    in property <image> export-picture;
    in property <image> export-preview;
    in property <bool> export-busy;
    in property <bool> pasting-list;
    in property <bool> import-backup;
    in property <string> import-summary;
    in property <string> import-example;
    in property <bool> import-archive;
    in property <string> catalog-title;
    in property <string> catalog-version;
    in property <string> catalog-installed;
    in property <string> catalog-source;
    in property <bool> catalog-official;
    in property <bool> catalog-is-update;
    in property <bool> catalog-update;
    in-out property <bool> catalog-link-open;
    changed body => { if (self.dialog == 18) {import-reader.restart();} }
    import-reader := Timer {
        running:false;interval:180ms;
        triggered=>{self.stop();if(root.dialog==18){root.act("read-import",0);}}
    }

    if root.dialog==19 || root.dialog==20 || root.dialog==30 || root.dialog==51: Rectangle {
        background:#00000088;
        TouchArea {clicked=>{root.dialog=0;}}
        export-box := Arrival {
            y:(root.height - self.height)/2 + self.rise;width:min(root.width - 48px,928px);height:min(root.height - 48px,760px);
            background:Palette.light ? #fff : Palette.panel;border-radius:24px;
            border-width:1px;border-color:Palette.line;
            TouchArea {}
            Image {x:24px;y:23px;width:24px;height:24px;source:@image-url("../assets/export.svg");colorize:Palette.accent;}
            Label {x:60px;y:11px;height:20px;font-size:12px;font-weight:600;text:"Export deck";color:Palette.accent;}
            Heading {x:60px;y:30px;width:parent.width - 190px;height:29px;font-size:22px;text:root.export-title;}
            Action { in-modal:true; x:parent.width - 100px;y:16px;width:76px;height:40px;label:"Close";fire=>{root.dialog=0;}}
            export-preview := Rectangle {
                x:24px;y:72px;width:parent.width - 388px;height:parent.height - 96px;
                background:Palette.light ? Palette.control : Palette.surface;clip:true;border-radius:12px;
                if root.dialog==19: TextEdit {
                    x:8px;y:8px;width:parent.width - 16px;height:parent.height - 16px;
                    read-only:true;text:root.body;font-family:"Consolas";font-size:14px;
                }
                if root.dialog==30: ListView {
                    x:12px;y:8px;width:parent.width - 18px;height:parent.height - 16px;
                    for card in root.export-cards: Rectangle {
                        x:0px;width:parent.visible-width - Layout.scroll-gutter;height:card.tag!="" ? 94px : 62px;
                        if card.tag!="": Heading {x:4px;y:0px;height:32px;font-size:15px;color:Palette.accent;text:card.tag;}
                        Rectangle {
                            y:parent.height - 62px;height:62px;
                            Label {x:4px;width:43px;font-weight:600;text:card.count+"×";}
                            Art {x:48px;width:36px;height:50px;item:card;}
                            Label {x:100px;width:112px;text:card.id;color:Palette.muted;font-size:13px;}
                            Label {x:216px;width:parent.width - 228px;wrap:word-wrap;text:card.title;}
                            Rectangle {y:parent.height - 1px;height:1px;background:Palette.line;}
                        }
                    }
                }
                if root.dialog==20: Image {width:parent.width - 24px;height:parent.height - 24px;source:root.picture;image-fit:contain;}
                if root.dialog==51 && root.export-picture.width>0: Image {
                    source:root.export-preview;image-fit:contain;width:parent.width - 16px;height:parent.height - 16px;
                    TouchArea {mouse-cursor:pointer;clicked=>{root.dialog=50;}}
                }
                if root.dialog==51 && root.export-picture.width==0: Label {
                    text:root.export-busy ? "Preparing image…" : "Image unavailable";horizontal-alignment:center;color:Palette.muted;
                }
            }
            export-controls := Rectangle {
                x:export-preview.x + export-preview.width + 24px;y:72px;height:export-preview.height;width:316px;
                // Put each heading beside its choices on short screens so the
                // filename, status and save controls retain their own space.
                property <bool> compact: self.height < 500px;
                property <length> indent: self.compact ? 72px : 0px;
                Label {x:0px;y:parent.compact ? 12px : 0px;height:20px;font-weight:600;text:"Format";}
                SettingsSegments { in-modal:true; x:parent.indent;y:parent.compact ? 0px : 28px;width:parent.width - self.x;labels:["List","Image"];reduce:root.reduce-motion;
                    index:root.dialog==51 ? 1 : 0;
                    pick(i)=>{if(i==0){root.act("text-export",0);}else if(!root.export-busy && root.dialog!=51){root.act("image-preview",0);}}}
                if root.dialog!=20: Rectangle {
                    y:parent.compact ? 54px : 88px;height:108px;
                    Label {x:0px;y:0px;height:20px;font-weight:600;text:"Sort within each type";}
                    for title[i] in ["Level","Cost","Card number","Name","Copies"]: Action { in-modal:true;
                        x:[0px,82px,160px,0px,86px][i];width:[74px,70px,126px,78px,82px][i];
                        y:i<3 ? 28px : 66px;height:34px;label:title;selected:root.order==i;
                        available:!root.export-busy;
                        border-width:self.selected ? 1px : 0px;border-color:Palette.accent;
                        fire=>{if(root.order!=i){root.act("sort-export",i);}}
                    }
                }
                if root.dialog==19 || root.dialog==30: Rectangle {
                    y:parent.compact ? 166px : 208px;height:parent.compact ? 88px : 148px;
                    Label {x:0px;y:export-controls.compact ? 12px : 0px;height:20px;font-weight:600;text:"Preview";}
                    SettingsSegments { in-modal:true; x:export-controls.indent;y:export-controls.compact ? 0px : 28px;width:parent.width - self.x;labels:["Plain text","Card list"];
                        reduce:root.reduce-motion;index:root.dialog==30 ? 1 : 0;
                        pick(i)=>{root.act(i==1 ? "list-export" : "text-export",0);}}
                    Action { in-modal:true; x:0px;y:export-controls.compact ? 48px : 92px;width:146px;plain:true;glyph:@image-url("../assets/qr.svg");label:"QR code";fire=>{root.act("qr",0);}}
                    Action { in-modal:true; x:154px;y:export-controls.compact ? 48px : 92px;width:162px;plain:true;glyph:@image-url("../assets/print.svg");label:"Print sheet";fire=>{root.act("sheet",0);}}
                }
                if root.dialog==51: Action { in-modal:true;
                    x:0px;y:210px;width:parent.width;height:40px;label:"View full size";available:root.export-picture.width>0;fire=>{root.dialog=50;}
                }
                if root.dialog==20: Action { in-modal:true; y:92px;width:parent.width;label:"Back to list";fire=>{root.act("text-export",0);}}
                if root.toast-active && (root.toast-kind == ToastKind.success || root.toast-kind == ToastKind.info): Label {x:0px;y:parent.height - 146px;height:28px;text:root.toast-text;color:Palette.accent;}
                Label {x:0px;y:parent.height - 104px;width:parent.width;height:22px;font-weight:600;
                    text:root.export-file + (root.dialog==51 ? ".png" : root.dialog==20 ? " QR.png" : ".txt");}
                Label {x:0px;y:parent.height - 80px;width:parent.width;height:22px;font-size:13px;color:Palette.muted;
                    text:root.dialog==51 ? "Main deck with QR code · 2160 px wide" : root.dialog==20 ? "Main and resource decks" : "Plain text with all deck sections";}
                if root.dialog==19 || root.dialog==30: Action { in-modal:true; x:0px;y:parent.height - 42px;height:42px;width:152px;label:"Copy";fire=>{root.act("copy-text",0);}}
                Action { in-modal:true; x:parent.width - self.width;y:parent.height - 42px;height:42px;width:root.dialog==19 || root.dialog==30 ? 152px : parent.width;
                    prominent:true;label:root.dialog==51 ? "Save PNG" : root.dialog==20 ? "Save QR code" : "Save file";
                    available:root.dialog!=51 || root.export-picture.width>0;
                    fire=>{root.act(root.dialog==51 ? "image" : root.dialog==20 ? "save-qr" : "save-text",0);}}
            }
        }
    }
    in-out property <float> image-zoom:1;
    if root.dialog==50: FullImage {
        picture:root.export-picture;fitted:root.export-preview;zoom<=>root.image-zoom;
        init=>{root.image-zoom=1;}
        close=>{root.dialog=51;}
    }
    if root.dialog==27 || root.dialog==28: Rectangle {
        background:#00000070;
        TouchArea {clicked=>{root.dialog=0;}}
        Arrival {
            y:(parent.height - self.height)/2 + self.rise;
            width:560px;height:root.dialog==27 ? min(552px,166px + root.options.length*90px) : min(552px,212px + max(1,root.conflict-deltas.length)*48px);
            border-radius:16px;background:Palette.panel;border-width:1px;border-color:Palette.line;
            TouchArea {}
            Heading {x:24px;y:18px;width:parent.width - 50px;height:36px;text:root.heading;}
            if root.dialog==27: Label {x:24px;y:54px;height:26px;text:"This deck changed on two devices. Select a version to review.";}
            if root.dialog==27: ListView {
                x:24px;y:92px;width:parent.width - 48px;height:parent.height - 162px;
                for branch[i] in root.options: Rectangle {
                    x:0px;width:parent.visible-width - Layout.scroll-gutter;height:90px;
                    Rectangle {
                        y:0px;height:82px;background:Palette.control;border-radius:10px;
                        Label {x:16px;y:9px;height:26px;width:parent.width - 140px;font-weight:600;text:branch.label;}
                        Label {x:16px;y:38px;height:34px;width:parent.width - 138px;text:branch.action;color:Palette.muted;font-size:13px;wrap:word-wrap;}
                        Action {x:parent.width - 116px;label:"Compare";fire=>{root.act("choose",i);}}
                    }
                }
            }
            if root.dialog==28: Label {x:24px;y:55px;width:parent.width - 48px;height:52px;wrap:word-wrap;
                text:root.conflict-deleted ? "This version removes the deck from the library. Its history is kept." : "Using this version combines the match logs. Other versions stay in history.";}
            if root.dialog==28: ListView {
                x:24px;y:112px;width:parent.width - 48px;height:parent.height - 190px;
                for diff in root.conflict-deltas: Rectangle {
                    x:0px;width:parent.visible-width - Layout.scroll-gutter;height:48px;
                    Label {x:0px;y:2px;height:23px;width:parent.width - 84px;text:diff.title;font-weight:600;}
                    Label {x:0px;y:25px;height:18px;color:Palette.muted;font-size:12px;text:diff.sub;}
                    Label {x:parent.width - 80px;width:76px;text:diff.change;horizontal-alignment:right;color:diff.added ? Palette.accent : Palette.ink;}
                }
            }
            if root.dialog==28 && root.conflict-deltas.length==0: Label {x:24px;y:114px;height:40px;color:Palette.muted;text:"Same cards as the other version";}
            Action {x:24px;y:parent.height - 60px;plain:true;label:root.dialog==27 ? "Cancel" : "Back";fire=>{if(root.dialog==27){root.dialog=0;}else{root.act("conflict",0);}}}
            if root.dialog==28: Action {x:parent.width - 196px;y:parent.height - 60px;width:172px;prominent:true;label:root.conflict-deleted ? "Remove deck" : "Use this version";fire=>{root.act("choose",0);}}
        }
    }
    if root.dialog==5 || root.dialog==8: Rectangle {
        TouchArea {clicked=>{root.dialog=0;}}
        context-menu := MenuSurface {
            property <bool> folders: root.dialog==8;
            x:root.menu-left; y:min(root.menu-top,root.height - self.height - 8px);
            count: self.folders ? 2 : root.options.length;
            width:214px; height:12px + self.count*44px; anchor:self.width - 20px;
            dismiss => {root.dialog=0;}
            choose(i) => {
                if !self.folders {root.act("menu-pick",i);}
                else if i==0 {root.dialog=36;} else {root.act("removeFolder",0);}
            }
            for i in self.count: MenuRow {
                index:i; cursor <=> context-menu.cursor;
                property <string> key: parent.folders ? (i==0 ? "rename" : "delete") : root.options[i].action;
                x:6px;y:6px + i*44px;height:44px;width:parent.width - 12px;leading:true;plain:true;
                label:parent.folders ? (i==0 ? "Rename" : "Remove folder") : root.options[i].label;
                ink:self.key=="delete" ? Palette.danger : Palette.ink;
                glyph:self.key=="rename" || self.key=="organize" ? @image-url("../assets/edit.svg") : self.key=="move-folder" ? @image-url("../assets/folder.svg")
                    : self.key=="duplicate" ? @image-url("../assets/copy.svg") : self.key=="export" ? @image-url("../assets/export.svg")
                    : self.key=="delete" ? @image-url("../assets/trash.svg") : self.key=="text" ? @image-url("../assets/text.svg") : @image-url("../assets/versions.svg");
                fire=>{context-menu.choose(i);}
            }
        }
    }
    if root.dialog>=33 && root.dialog<=36: Rectangle {
        background:#00000070;
        TouchArea {clicked=>{root.dialog=0;}}
        Arrival {
            y:(parent.height - self.height)/2 + self.rise;
            width:460px;height:root.dialog==33 ? min(540px,248px + root.folder-choices.length*44px) : root.dialog==34 ? min(510px,228px + max(0,root.library-groups.length - 3)*44px) : 212px;
            border-radius:16px;background:Palette.panel;border-color:Palette.line;border-width:1px;
            TouchArea {}
            Heading {x:24px;y:19px;height:36px;text:root.dialog==33 ? "New folder" : root.dialog==34 ? "Move to folder" : root.dialog==35 ? "Remove folder?" : "Rename folder";}
            if root.dialog!=35: Field {
                in-modal:true;
                x:24px;y:68px;width:parent.width - 48px;value<=>root.first;
                hint:root.dialog==34 ? "New or existing folder" : "Folder name";init=>{self.focus();}
                submit=>{if root.dialog!=34 || !root.same-folder(root.first, root.move-origin) {root.act(root.dialog==33 ? "folder" : root.dialog==34 ? "move-here" : "renameFolder",0);}}
            }
            if root.dialog==33: Label {x:24px;y:121px;height:30px;text:"Add decks   " + root.folder-picks + " selected";color:Palette.muted;}
            if root.dialog==33: ListView {
                x:16px;y:156px;width:parent.width - 32px;height:parent.height - 236px;
                for d[i] in root.folder-choices: Action {
                    in-modal:true;
                    x:0px;width:parent.visible-width - Layout.scroll-gutter;height:44px;plain:true;leading:true;label:d.label;selected:d.action=="selected";
                    glyph:self.selected ? @image-url("../assets/check.svg") : @image-url("../assets/decks.svg");
                    fire=>{root.act("folder-pick",i);}
                }
            }
            if root.dialog==34: ListView {
                x:16px;y:128px;width:parent.width - 32px;height:parent.height - 206px;
                for i in max(0,root.library-groups.length - 3): Action {
                    in-modal:true;
                    property <string> dest: i+4==root.library-groups.length ? "" : root.library-groups[i+3].label;
                    x:0px;width:parent.visible-width - Layout.scroll-gutter;height:44px;plain:true;leading:true;label:root.library-groups[i+3].label;selected:root.first==self.dest;
                    glyph:self.selected ? @image-url("../assets/check.svg") : @image-url("../assets/folder.svg");
                    fire=>{root.first=self.dest;}
                }
            }
            if root.dialog==35: Label {
                x:24px;y:60px;width:parent.width - 48px;height:76px;wrap:word-wrap;
                text:root.folder-members==0 ? "“" + root.folder + "” is empty." : (root.folder-members==1 ? "The deck" : "All " + root.folder-members + " decks") + " in “" + root.folder + "” will move to No folder.";
            }
            Action {in-modal:true; x:parent.width - 255px;y:parent.height - 62px;label:"Cancel";plain:true;fire=>{root.dialog=0;}}
            Action {
                in-modal:true;
                x:parent.width - 148px;y:parent.height - 62px;width:124px;prominent:true;
                available:root.dialog==34 ? !root.same-folder(root.first, root.move-origin) : root.dialog==35 || root.first!="";
                label:root.dialog==33 ? "Create folder" : root.dialog==34 ? "Move" : root.dialog==35 ? "Remove" : "Rename";
                fire=>{root.act(root.dialog==33 ? "folder" : root.dialog==34 ? "move-here" : root.dialog==35 ? "removeFolder" : "renameFolder",0);}
            }
        }
    }
    if root.dialog == 52: Rectangle {
        background: Palette.light ? #15213a77 : #060b15bc;
        TouchArea { clicked => {root.dismiss();} }
        Arrival {
            y: Motion.snap((parent.height - self.height) / 2 + self.rise);
            width: 512px; height: 336px; border-radius: 16px;
            background: Palette.panel; border-color: Palette.line; border-width: 1px;
            TouchArea {}
            Rectangle {
                x: 24px; y: 22px; width: 36px; height: self.width; border-radius: 18px;
                background: Palette.danger.with-alpha(12%);
                Image { width: 20px; height: 20px; source: @image-url("../assets/trash.svg"); colorize: Palette.danger; }
            }
            Heading { x: 72px; y: 22px; height: 36px; font-size: 20px; text: "Delete all data on this PC?"; }
            Label {
                x: 24px; y: 74px; width: parent.width - 48px; height: 44px; wrap: word-wrap;
                text: "This permanently deletes your decks, folders, version and match history, settings, downloads and sync pairings from this installation.";
            }
            Label {
                x: 24px; y: 122px; width: parent.width - 48px; height: 44px; wrap: word-wrap; color: Palette.muted;
                text: "Saved backups and other devices are unaffected. Lock On will close and start fresh the next time you open it.";
            }
            Label { x: 24px; y: 181px; height: 22px; font-weight: 600; text: "Type DELETE to confirm. This can’t be undone."; }
            Field {
                x: 24px; y: 210px; width: parent.width - 48px; hint: "DELETE";
                value <=> root.reset-code; init => {self.focus();}
            }
            Action {
                x: parent.width - 278px; y: parent.height - 64px; width: 96px; height: 40px;
                in-modal: true; label: "Cancel"; fire => {root.dismiss();}
            }
            Action {
                x: parent.width - 172px; y: parent.height - 64px; width: 148px; height: 40px;
                in-modal: true; label: "Delete all data"; available: root.reset-code == "DELETE";
                background: Palette.danger; ink: Palette.light ? white : #561620;
                fire => {root.act("confirm-reset",0);}
            }
        }
    }
    if root.dialog == 31: Rectangle {
        background: Palette.light ? #15213a77 : #060b15bc;
        TouchArea {}
        WelcomeTour {
            y: Motion.snap((parent.height - self.height) / 2 + self.rise);
            x: Motion.snap((parent.width - self.width) / 2);
            step: root.tour-stop; cards: root.tour-cards; count: root.catalog-count;
            copies <=> root.practice-copies; theme: root.theme-choice;
            go(i) => {if (i != root.tour-stop) {root.act("pref-tour",i);}}
            database => {root.act("catalog",0); root.tour-catalog = root.dialog == 21;}
            pick(i) => {root.act("pref-theme",i);}
        }
    }
    out property <length> inspector-width: min(root.width - 24px, root.card-prints.length > 1 ? 944px : 840px);
    out property <length> inspector-height: min(root.height - 24px, 575px);
    if root.dialog==1 || root.dialog==2 || root.inspector-shown || root.dialog==6 || root.dialog==7 || root.dialog==11 || root.dialog==32: Rectangle {
        property <float> exit-progress: root.exiting-art ? 0 : root.card-exit-progress;
        opacity: 1 - self.exit-progress;
        background: #00000088;
        TouchArea {clicked => {root.dismiss();}}
        Arrival {
            exit-progress: parent.exit-progress;
            y:(parent.height - self.height)/2 + self.rise + self.exit-progress * 12px;
            cache-rendering-hint: root.viewer-shown;
            property <bool> adding-folder;
            width: root.dialog == 1 ? 520px : root.dialog == 32 ? 440px : root.inspector-shown ? root.inspector-width : root.dialog >= 5 ? 660px : 420px;
            height: root.dialog == 1 ? (self.adding-folder ? 334px : 282px) : root.dialog == 32 ? 210px : root.dialog == 11 ? 310px : root.inspector-shown ? root.inspector-height : root.dialog >= 5 ? min(560px, root.height - 24px) : 205px;
            border-radius: 16px; background:Palette.panel; border-width:1px; border-color:Palette.line;
            TouchArea {}
            Heading {x:24px; y:18px; height:40px; width:parent.width - 145px; font-size:19px;
                text: root.dialog == 1 ? "New deck" : root.dialog == 2 ? "Rename deck" : root.inspector-shown ? root.detail.title : root.heading; }
            if root.dialog!=1: Action {in-modal:true; x: parent.width - 95px; y: 20px; width: 73px; label: "Close"; fire => {root.dismiss();}}
            if root.dialog == 1 || root.dialog == 2: Field { in-modal:true; x: 24px; y: 77px; width: parent.width - 48px; hint: "Deck name"; value <=> root.draft-name;
                init => {self.focus();}
                submit => {root.edit-name(root.draft-name,root.dialog == 1);} }
            if root.dialog == 2: Action {in-modal:true; x:24px;y:143px;width:parent.width - 48px;prominent:true; label:"Save name";fire=>{root.edit-name(root.draft-name,false);}}
            if root.dialog == 1: new-pane := Rectangle {
                in-out property <bool> adding <=> parent.adding-folder;
                Label { x:24px; y:130px; height:22px; text:"Folder"; font-weight:600; color:Palette.muted; }
                choices := ScrollView {
                    x:24px; y:158px; width:472px; height:34px + Layout.scroll-gutter; content-height:34px;
                    content-width:max(self.visible-width,(root.library-groups.length - 3)*132px + 134px);
                    for n in max(0,root.library-groups.length - 3): Action {
                        in-modal:true;
                        property <string> name: n+4==root.library-groups.length ? "" : root.library-groups[n+3].label;
                        x:n*132px; width:126px; height:34px; label:root.library-groups[n+3].label;
                        glyph:@image-url("../assets/folder.svg");selected:!new-pane.adding && root.new-folder==self.name;
                        fire=>{new-pane.adding=false;root.new-folder=self.name;}
                    }
                    Action { in-modal:true; x:max(0,root.library-groups.length - 3)*132px; width:134px; height:34px;
                        label:"New folder";glyph:@image-url("../assets/folderplus.svg");
                        selected:new-pane.adding; fire=>{new-pane.adding=true;root.new-folder="";}}
                }
                if self.adding: Field {in-modal:true; x:24px;y:212px;width:472px;value<=>root.new-folder;hint:"New folder name";init=>{self.focus();}}
                Action {in-modal:true; x:24px;y:parent.height - 62px; width:134px; label:"Paste a list";glyph:@image-url("../assets/paste.svg");plain:true;
                    fire=>{root.act("paste",0);}}
                Action {in-modal:true; x:282px;y:parent.height - 62px;width:94px;label:"Cancel";fire=>{root.dialog=0;}}
                Action {in-modal:true; x:386px;y:parent.height - 62px;width:110px;label:"Create";prominent:true;fire=>{root.edit-name(root.draft-name,true);}}
            }
            if root.inspector-shown: Rectangle {
                x: 24px; y: 76px; width: parent.width - 48px; height: parent.height - 100px;
                // The print selector shares the artwork column, never the rules viewport.
                if root.card-prints.length > 1: printing-strip := ScrollView {
                    x: 0px; width: 100px; content-width: self.visible-width;
                    content-height: root.card-prints.length * 120px - 8px;
                    init => { self.reveal-row(root.print-index * 120px, 112px); }
                    for print[i] in root.card-prints: Rectangle {
                        x: 0px; y: i * 120px; width: 82px; height: 112px; border-radius: 10px;
                        background: root.print-index == i ? Palette.selected : print-touch.has-hover ? Palette.control : transparent;
                        animate background { duration: Motion.short; }
                        accessible-role: button; accessible-label: print.caption; accessible-checked: root.print-index == i;
                        accessible-action-default => {root.act("printing",i);}
                        print-key := ButtonKeys {
                            in-modal: true; activate => {root.act("printing",i);}
                            changed has-focus => {
                                if self.has-focus { printing-strip.reveal-row(parent.y, parent.height); }
                            }
                        }
                        if print-key.has-focus: FocusLine {}
                        border-color: root.print-index == i ? Palette.accent : Palette.line;
                        border-width: root.print-index == i ? 2px : 1px;
                        Art {y: 6px; width: 58px; height: 81px; item: print;}
                        Label {y: 87px; height: 21px; x: 4px; width: 74px; font-size: 11px; horizontal-alignment: center; text: print.tag;}
                        print-touch := TouchArea {mouse-cursor: pointer; clicked => {root.act("printing",i);}}
                    }
                }
                inspector-face := Art {
                    // Reserve room for both actions and keep the artwork proportional.
                    x: root.card-prints.length > 1 ? 104px : 0px; y: 0px;
                    width: min(340px, parent.height * 63 / 88, parent.width - self.x - 24px - 344px);
                    height: self.width * 88 / 63; item: root.detail;
                    TouchArea {mouse-cursor: pointer; clicked => {root.card-menu = 5;}}
                }
                Rectangle {
                    x: inspector-face.x + inspector-face.width + 24px; y: 0px; width: parent.width - self.x;
                    Rectangle {
                        y: 0px; height: 32px;
                        Rectangle { x: 0px; width: 12px; height: 12px; border-radius: 6px; background: root.detail.tint; border-color: Palette.line; border-width: 1px; }
                        Label { x: 20px; width: parent.width - code.width - 32px; font-size: 16px; font-weight: 600;
                            text: root.detail.colors + (root.detail.colors == "" ? "" : " ") + root.detail.kind; }
                        code := Label { x: parent.width - self.width; width: min(190px, self.preferred-width);
                            text: root.detail.info; color: Palette.accent; font-weight: 600; }
                    }
                    inspector-stats := CardStats { y: 42px; numbers: root.card-numbers; }
                    ScrollView {
                        x: 0px; width: parent.width + 16px; y: inspector-stats.y + inspector-stats.height + 6px;
                        height: actions.y - self.y - 18px;
                        content-width: self.visible-width; content-height: facts.preferred-height;
                        facts := CardFacts {
                            x: 0px; y: 0px; width: parent.visible-width - Layout.scroll-gutter;
                            height: self.preferred-height;
                            metadata: root.card-metadata; abilities: root.card-abilities; errata: root.card-errata;
                        }
                    }
                    actions := Rectangle {
                        y: parent.height - self.height; height: root.practice-inspect ? 0px : 86px;
                        if !root.practice-inspect: Rectangle {
                            Label {x:0px;y:0px;height:38px;width:parent.width - 152px;text:root.detail.in-side ? "Side deck" : "Main deck";}
                            Stepper {
                                x:parent.width - self.width; y:0px; width:144px; height:38px;
                                item:root.detail; in-modal:true; adjust(d)=>{root.act(d>0 ? "detail-inc" : "detail-dec",0);}
                            }
                            Action {x: 0px; y:48px; height:38px; width: root.detail.count > 0 ? (parent.width - 10px)/2 : parent.width; in-modal: true; label: "Use as deck cover"; fire => {root.act("cover",0);}}
                            if root.detail.count > 0: Action {x: parent.width - self.width; y:48px; height:38px; width: (parent.width - 10px)/2; in-modal: true; label: root.detail.in-side ? "Move 1 to deck" : "Move 1 to side deck";
                                fire => {root.act("move",0);}}
                        }
                    }
                }
            }
            if root.dialog >= 5: Rectangle {x:24px;y:78px;width:parent.width - 48px;height:parent.height - self.y - 20px;
                if root.dialog == 32: Rectangle {
                    x: 0px; y: 0px; width: 392px; height: 108px;
                    Field { in-modal: true;
                        y: 0px; value <=> root.first; hint: "Device name"; init => {self.focus();}
                        submit => {root.act("pref-rename",1);}
                    }
                    Action { in-modal: true; x: 212px; y: 70px; width: 80px; plain: true; label: "Cancel"; fire => {root.dialog = 0;}}
                    Action { in-modal: true; x: 300px; y: 70px; width: 92px; prominent: true; label: "Rename"; available: root.first != ""; fire => {root.act("pref-rename",1);}}
                }
                if root.dialog == 6: Rectangle {
                    Label {x:0px;y:0px;height:24px;text:"Deck name";}
                    Field { in-modal:true; y:30px;value<=>root.first; hint:"Deck name"; init=>{self.focus();}}
                    Label {x:0px;width:parent.width;y:88px;height:24px;text:"Folder    " + root.hint;}
                    Field { in-modal:true; y:116px;value<=>root.second;hint:"New or existing folder, blank for none";}
                    Label {x:0px;y:174px;height:24px;text:"Tags";}
                    Field { in-modal:true; y:202px;value<=>root.third;hint:"Separate tags with commas";}
                    Label {x:0px;y:260px;height:24px;text:"Notes";}
                    TextEdit {x:0px;width:parent.width;y:288px;height:save-details.y - self.y - 20px;placeholder-text:"Deck notes";text<=>root.body;}
                    save-details := Action { in-modal:true; x:431px;y:parent.height - self.height;width:181px;prominent:true;label:"Save details";fire=>{root.act("apply",0);}}
                }
                if root.dialog == 7: Rectangle {
                    property <bool> dirty:root.body!=root.original-list;
                    TextEdit {x:0px;y:0px;width:parent.width;height:parent.height - 114px;text<=>root.body; font-family:"Consolas";edited=>{root.act("validate-list",0);}}
                    Label {x:0px;y:parent.height - 110px;height:52px;width:parent.width;wrap:word-wrap;
                        color:root.list-problem!="" ? (Palette.light ? #a42937 : #ffb4ab) : Palette.muted;
                        text:root.list-problem!="" ? root.list-problem : "One card per line, with quantity and card number. Put side deck cards below [Side deck].";}
                    Action { in-modal:true; x:0px;y:parent.height - 42px;width:136px;plain:true;glyph:@image-url("../assets/undo.svg");label:"Undo edits";available:parent.dirty;fire=>{root.body=root.original-list;root.act("validate-list",0);}}
                    Action { in-modal:true; x:parent.width - 160px;y:parent.height - 42px;width:160px;prominent:true;label:"Apply to deck";available:parent.dirty && root.list-problem=="";fire=>{root.act("parse",0);}}
                }
                if root.dialog == 11: Rectangle {
                    Field { in-modal:true; x:0px;y:0px;width:300px;hint:"Opponent";value<=>root.edit-opponent;}
                    Field { in-modal:true; x:312px;y:0px;width:300px;hint:"Notes";value<=>root.edit-notes;}
                    SettingsSegments { in-modal:true; x:0px;y:62px;width:300px;labels:["Any order","1st","2nd"];index:root.edit-order;pick(i)=>{root.edit-order=i;}}
                    SettingsSegments { in-modal:true; x:312px;y:62px;width:300px;labels:["Win","Loss","Draw"];index:root.edit-result;pick(i)=>{root.edit-result=i;}}
                    Action { in-modal:true; x:0px;y:160px;width:150px;label:"Remove game";glyph:@image-url("../assets/trash.svg");fire=>{root.act("edit-game",1);}}
                    Action { in-modal:true; x:504px;y:160px;width:108px;label:"Save";prominent:true;fire=>{root.act("edit-game",0);}}
                }

            }
        }
    }
    if root.viewer-shown: CardViewer {
        exit-progress: root.card-exit-progress;
        card: root.detail; projection: root.projected-card; size: root.viewer-size; rim: root.viewer-rim;
        tilt-x: root.tilt-x; tilt-y: root.tilt-y;
        aim(x, y) => { root.aim-card(x, y); }
        close => { root.dismiss(); }
    }
    if root.card-closing: TouchArea { scroll-event(e) => { return accept; } }
    // Each notification is an event, even when the text is identical.
    out property <string> toast-text;
    out property <ToastKind> toast-kind;
    out property <bool> toast-active: toast-clock.running;
    out property <bool> undoable: toast-active && toast-kind == ToastKind.undo;
    out property <string> error: toast-active && toast-kind == ToastKind.error ? toast-text : "";
    public function show-toast(message: string, kind: ToastKind) {
        root.toast-text = message;
        root.toast-kind = kind;
        if toast-clock.running { toast-clock.restart(); } else { toast-clock.start(); }
    }
    public function dismiss-toast() { toast-clock.stop(); }
    toast-clock := Timer {
        running: false;
        interval: root.toast-kind == ToastKind.error ? 6000ms
            : root.toast-kind == ToastKind.undo ? 5000ms
            : root.toast-kind == ToastKind.success ? 2200ms : 3400ms;
        triggered => { self.stop(); }
    }
    out property <float> toast-opacity: toast-active ? 1 : 0;
    animate toast-opacity { duration: root.toast-active ? Motion.medium : Motion.short; easing: ease-out; }
    if root.toast-opacity > 0 && (root.toast-kind == ToastKind.error || (root.dialog == 0 && root.card-menu != 5 && !root.card-closing)): Toast {
        message: root.toast-text; kind: root.toast-kind; max-width-hint: root.width - 48px;
        x: Motion.snap((root.width - self.width) / 2);
        y: Motion.snap(root.height - self.height - 24px + (1 - root.toast-opacity) * 6px);
        opacity: root.toast-opacity;
        dismiss => { root.dismiss-toast(); }
        undo => {
            if root.undoable {
                root.dismiss-toast();
                root.act("undo", 0);
            }
        }
    }
    if root.show-launch && !root.reduce-motion: Launch {
        painted: root.launch-painted;
        done => { root.show-launch = false; }
    }
}
}
