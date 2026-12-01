package io.github.igorcv88.oneuiliquidglass.ui;

import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.igorcv88.oneuiliquidglass.R;
import io.github.igorcv88.oneuiliquidglass.config.*;
import io.github.igorcv88.oneuiliquidglass.ui.kit.*;

/**
 * Clock: every lock-screen clock control in one place. Style (Samsung or Apple-style figures; the
 * native Samsung stretch editor keeps manual expansion), the depth effect (the wallpaper subject
 * occludes the figures), Liquid Glass with its three levels, and the diagnostics under Advanced.
 */
final class ClockSheet extends Sheet {
    private final Host host;

    ClockSheet(Host host) {
        super(host.activity(), host.theme(), host.activity().getString(R.string.clock_title));
        this.host = host;
        AppModel m = host.model();
        ControlState st = m.state();

        body().addView(Ui.section(activity, t, activity.getString(R.string.clock_style)));
        LinearLayout style = Ui.card(activity, t);
        style.setPadding(t.dp(16), t.dp(14), t.dp(16), t.dp(10));
        boolean apple = "1".equals(st.shown(ProductFlags.CLOCK_ADAPTIVE));
        Segmented styles = new Segmented(activity, t, new String[] {
                activity.getString(R.string.clock_style_samsung), activity.getString(R.string.clock_style_apple)},
                apple ? 1 : 0);
        styles.listener(i -> {
            m.flag(ProductFlags.CLOCK_ADAPTIVE, i == 1);
            host.feedback(activity.getString(i == 1 ? R.string.clock_style_apple_on : R.string.clock_style_samsung_on));
        });
        style.addView(styles, Ui.match());
        TextView styleNote = Ui.text(activity, t, activity.getString(R.string.clock_style_note), Theme.CAPTION, t.inkMuted, false);
        styleNote.setPadding(t.dp(4), t.dp(10), t.dp(4), 0);
        style.addView(styleNote);
        style.addView(Ui.divider(activity, t, 0));
        Toggle depthToggle = new Toggle(activity, t);
        depthToggle.set("1".equals(st.shown(ProductFlags.CLOCK_DEPTH)), true);
        depthToggle.listener((x, on) -> {
            m.flag(ProductFlags.CLOCK_DEPTH, on);
            host.feedback(activity.getString(on ? R.string.clock_depth_on : R.string.clock_depth_off));
        });
        LinearLayout depth = Ui.listRow(activity, t, Icon.LAYERS, activity.getString(R.string.clock_depth),
                activity.getString(R.string.clock_depth_desc), depthToggle);
        depth.setOnClickListener(v -> depthToggle.toggleByUser());
        style.addView(depth);
        body().addView(style, Ui.match());

        body().addView(Ui.section(activity, t, activity.getString(R.string.clock_glass)));
        LinearLayout glass = Ui.card(activity, t);
        Toggle glassToggle = new Toggle(activity, t);
        glassToggle.set("1".equals(st.shown(ProductFlags.CLOCK_GLASS)), true);
        glassToggle.listener((x, on) -> {
            m.flag(ProductFlags.CLOCK_GLASS, on);
            host.feedback(activity.getString(on ? R.string.clock_glass_on : R.string.clock_glass_off));
        });
        glass.addView(Ui.switchRow(activity, t, Icon.LOCK, activity.getString(R.string.home_clock_glass),
                activity.getString(R.string.home_clock_glass_desc), glassToggle));
        level(glass, m, ClockSettings.REFRACTION, R.string.clock_glass_refraction);
        level(glass, m, ClockSettings.BLUR, R.string.clock_glass_blur);
        level(glass, m, ClockSettings.LIGHT, R.string.clock_glass_light);
        body().addView(glass, Ui.match());

        android.view.View[] advanced = Ui.disclosure(activity, t, Icon.INFO, activity.getString(R.string.clock_advanced),
                activity.getString(R.string.clock_advanced_desc), false, null);
        LinearLayout advancedCard = Ui.card(activity, t);
        advancedCard.addView(advanced[0]);
        LinearLayout diagnostics = (LinearLayout) advanced[1];
        flagRow(diagnostics, m, st, ProductFlags.CLOCK_FILL, R.string.home_clock_fill, R.string.home_clock_fill_desc);
        flagRow(diagnostics, m, st, ProductFlags.CLOCK_GEOMETRY, R.string.home_clock_geometry, R.string.home_clock_geometry_desc);
        advancedCard.addView(diagnostics);
        body().addView(advancedCard, Ui.match(t.dp(16), 0));
    }

    private void level(LinearLayout card, AppModel m, String key, int label) {
        card.addView(Ui.divider(activity, t, t.dp(16)));
        int current = ClockSettings.DEFAULT;
        String saved = m.repo.preferences().getString(key, null);
        if (saved != null) {
            try { current = Integer.parseInt(ClockSettings.validate(key, saved)); }
            catch (IllegalArgumentException ignored) { }
        }
        TextView title = Ui.text(activity, t, activity.getString(label), Theme.LABEL, t.ink, true);
        title.setPadding(t.dp(16), t.dp(12), t.dp(16), 0);
        card.addView(title);
        Slider slider = new Slider(activity, t);
        slider.configure(ClockSettings.MAX / ClockSettings.STEP, ClockSettings.DEFAULT / ClockSettings.STEP, true);
        slider.set(current / ClockSettings.STEP);
        String name = activity.getString(label);
        slider.describe(name, i -> (i * ClockSettings.STEP) + "%");
        slider.listener(new Slider.Listener() {
            @Override public void start() {}
            @Override public void change(int index, boolean fromUser) {}
            @Override public void stop(int index) {
                int percent = index * ClockSettings.STEP;
                if (m.clockLevel(key, percent)) host.feedback(name + " · " + percent + "%");
            }
        });
        LinearLayout.LayoutParams lp = Ui.match();
        lp.setMarginStart(t.dp(12));
        lp.setMarginEnd(t.dp(12));
        card.addView(slider, lp);
    }

    private void flagRow(LinearLayout container, AppModel m, ControlState st, String key, int label, int description) {
        Toggle toggle = new Toggle(activity, t);
        toggle.set("1".equals(st.shown(key)), true);
        toggle.listener((x, on) -> {
            m.flag(key, on);
            host.feedback(activity.getString(on ? R.string.home_surface_enabled : R.string.home_surface_disabled,
                    activity.getString(label)));
        });
        LinearLayout row = Ui.listRow(activity, t, Icon.INFO, activity.getString(label), activity.getString(description), toggle);
        row.setOnClickListener(v -> toggle.toggleByUser());
        container.addView(Ui.divider(activity, t, t.dp(72)));
        container.addView(row);
    }
}
