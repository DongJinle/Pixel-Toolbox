package net.codex.nativeclone;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shared page: large title, status card, search field and a segmented list of apps. */
abstract class ListPage extends Activity {
    static class Item {
        final ApplicationInfo info; final String label; final boolean system, cloned, launchable;
        Item(ApplicationInfo info, String label, boolean system, boolean cloned, boolean launchable) {
            this.info = info; this.label = label; this.system = system; this.cloned = cloned; this.launchable = launchable;
        }
    }

    final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService iconLoader = Executors.newSingleThreadExecutor();
    private final Map<String, Drawable> icons = new HashMap<>();
    final List<Item> all = new ArrayList<>();
    private final List<Item> shown = new ArrayList<>();
    private ListView list; private Ui.Cookie cookie; private TextView title, detail, empty; private EditText search;
    private final BaseAdapter adapter = new Adapter();
    LinearLayout header;

    /** Whether the item belongs to the current view, before the search text is applied. */
    abstract boolean accepts(Item item);
    abstract String emptyText();
    /** Fills the changeable parts of a row. */
    abstract void bind(Row row, Item item);
    abstract void click(Row row, Item item);

    final void build(String name, String sub, View end) {
        Ui.bars(this);
        header = new LinearLayout(this); header.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = new LinearLayout(this);
        top.addView(round(R.drawable.ic_back, "返回", this::finish), new LinearLayout.LayoutParams(dp(48), dp(48)));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        if (end != null) top.addView(end, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(top, lp(0, 8, 0, 12));
        TextView h = Ui.text(this, name, "display-small-emphasized", 34, "on_surface");
        h.setAccessibilityHeading(true); header.addView(h, lp(8, 0, 8, 0));
        header.addView(Ui.text(this, sub, "body-medium", 14, "on_surface_variant"), lp(8, 4, 8, 20));

        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL); card.setPadding(dp(16), dp(16), dp(20), dp(16)); card.setBackground(Ui.card(this));
        card.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        cookie = new Ui.Cookie(this); card.addView(cookie, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout col = new LinearLayout(this); col.setOrientation(LinearLayout.VERTICAL);
        title = Ui.text(this, "", "title-large-emphasized", 22, "on_surface"); detail = Ui.text(this, "", "body-medium", 14, "on_surface_variant");
        col.addView(title); col.addView(detail);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1); cp.leftMargin = dp(16); card.addView(col, cp);
        header.addView(card, lp(0, 0, 0, 12));

        search = new EditText(this);
        search.setHint("搜索名称或包名"); search.setTextSize(16);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); search.setSingleLine(true);
        search.setTextColor(Ui.color(this, "on_surface")); search.setHintTextColor(Ui.color(this, "on_surface_variant"));
        search.setBackground(Ui.card(this)); search.setPadding(dp(20), 0, dp(20), 0); search.setCompoundDrawablePadding(dp(12));
        search.setCompoundDrawablesRelativeWithIntrinsicBounds(Ui.icon(this, R.drawable.ic_search, "on_surface_variant"), null, null, null);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable e) { filter(); }
        });

        list = new ListView(this);
        list.setDivider(null); list.setSelector(android.R.color.transparent); list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false); list.setItemsCanFocus(true); list.setHeaderDividersEnabled(false);
        list.addHeaderView(header, null, false);
        empty = Ui.text(this, "", "body-large", 16, "on_surface_variant"); empty.setGravity(Gravity.CENTER); empty.setPadding(dp(24), dp(32), dp(24), dp(32));
        FrameLayout foot = new FrameLayout(this); foot.addView(empty); list.addFooterView(foot, null, false);
        list.setAdapter(adapter);
        // Keeps scrolled rows from colliding with the status bar.
        int bg = getColor(R.color.bg);
        View fade = new View(this);
        fade.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{bg, bg, bg & 0xffffff}));
        FrameLayout root = new FrameLayout(this); root.addView(list); root.addView(fade, new FrameLayout.LayoutParams(-1, 0));
        root.setOnApplyWindowInsetsListener((v, in) -> {
            Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            fade.getLayoutParams().height = i.top; fade.requestLayout();
            list.setPadding(i.left + dp(16), i.top, i.right + dp(16), i.bottom + dp(12)); return WindowInsets.CONSUMED;
        });
        getWindow().setDecorFitsSystemWindows(false);
        setContentView(root);
        list.setFocusableInTouchMode(true); list.requestFocus();
    }
    /** Adds the search field; called after the page has put its own controls into the header. */
    final void addSearch() { LinearLayout.LayoutParams p = lp(0, 0, 0, 12); p.height = dp(56); header.addView(search, p); }

    /** @param kind 0 working, 1 fine, 2 failed */
    final void status(int kind, String head, String text) {
        title.setText(head); detail.setText(text); detail.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        if (kind == 0) cookie.set(0, "primary", "on_primary");
        else cookie.set(kind == 1 ? R.drawable.ic_check : R.drawable.ic_alert, kind == 1 ? "primary" : "error_container", kind == 1 ? "on_primary" : "on_error_container");
    }

    final void filter() {
        String q = search.getText().toString().toLowerCase(Locale.ROOT).trim();
        shown.clear();
        for (Item i : all) if (accepts(i) && (i.label.toLowerCase(Locale.ROOT).contains(q) || i.info.packageName.toLowerCase(Locale.ROOT).contains(q))) shown.add(i);
        empty.setText(shown.isEmpty() ? emptyText() : ""); empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }
    /** Lets the visible rows rise into place one after another. */
    final void enter() {
        list.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                list.getViewTreeObserver().removeOnPreDrawListener(this);
                int n = 0;
                for (int i = 0; i < list.getChildCount(); i++) {
                    View v = list.getChildAt(i);
                    if (!(v instanceof FrameLayout) || !(((FrameLayout) v).getChildAt(0) instanceof Row)) continue;
                    v.animate().cancel(); v.setTranslationY(dp(32)); v.setAlpha(0);
                    v.animate().translationY(0).alpha(1).setStartDelay(25L * n++).setDuration(450).setInterpolator(Ui.SPATIAL).start();
                }
                return true;
            }
        });
    }
    @Override protected void onDestroy() { super.onDestroy(); worker.shutdown(); iconLoader.shutdownNow(); }

    /** App row with an optional trailing button and a panel of further actions that unfolds below. */
    final class Row extends LinearLayout {
        final ImageView icon, chevron; final TextView name, pkg; final FrameLayout trail; final LinearLayout panel; Item item;
        private android.animation.ValueAnimator fold;
        Row() {
            super(ListPage.this);
            setOrientation(VERTICAL);
            LinearLayout top = new LinearLayout(getContext());
            top.setGravity(Gravity.CENTER_VERTICAL); top.setMinimumHeight(dp(76)); top.setPadding(dp(16), dp(10), dp(16), dp(10));
            icon = new ImageView(getContext()); top.addView(icon, new LayoutParams(dp(44), dp(44)));
            LinearLayout t = new LinearLayout(getContext()); t.setOrientation(VERTICAL);
            name = Ui.text(getContext(), "", "title-medium-emphasized", 16, "on_surface");
            pkg = Ui.text(getContext(), "", "body-small", 12, "on_surface_variant");
            for (TextView v : new TextView[]{name, pkg}) { v.setSingleLine(true); v.setEllipsize(TextUtils.TruncateAt.END); t.addView(v); }
            LayoutParams w = new LayoutParams(0, -2, 1); w.setMargins(dp(16), 0, dp(12), 0); top.addView(t, w);
            trail = new FrameLayout(getContext()); top.addView(trail);
            chevron = new ImageView(getContext()); chevron.setImageDrawable(Ui.icon(getContext(), R.drawable.ic_next, "on_surface_variant"));
            LayoutParams c = new LayoutParams(dp(24), dp(24)); c.leftMargin = dp(8); top.addView(chevron, c);
            addView(top);
            panel = new LinearLayout(getContext()); panel.setPadding(dp(16), 0, dp(16), dp(14)); addView(panel, new LayoutParams(-1, 0));
            setOnClickListener(v -> click(this, item));
        }
        void button(String text, String bg, String fg, Runnable run) {
            Ui.Pill p = new Ui.Pill(getContext(), text, 40, bg, fg); p.setOnClickListener(v -> run.run()); trail.addView(p);
        }
        void action(String text, boolean bad, Runnable run) {
            Ui.Pill p = new Ui.Pill(getContext(), text, 44, bad ? "error_container" : "secondary_container", bad ? "on_error_container" : "on_secondary_container");
            p.setOnClickListener(v -> run.run());
            LayoutParams l = new LayoutParams(0, -2, 1); if (panel.getChildCount() > 0) l.leftMargin = dp(8); panel.addView(p, l);
        }
        void open(boolean on, boolean animate) {
            if (fold != null) fold.cancel();
            int from = panel.getLayoutParams().height, to = on ? dp(58) : 0;
            setStateDescription(chevron.getVisibility() != VISIBLE ? null : on ? "已展开" : "已收起");
            panel.setVisibility(on || animate ? VISIBLE : INVISIBLE);
            if (!animate) { size(to); chevron.setRotation(on ? 90 : 0); panel.setAlpha(on ? 1 : 0); return; }
            chevron.animate().rotation(on ? 90 : 0).setDuration(400).setInterpolator(Ui.SPATIAL).start();
            panel.animate().alpha(on ? 1 : 0).setDuration(200).start();
            fold = android.animation.ValueAnimator.ofInt(from, to).setDuration(on ? 450 : 250);
            fold.setInterpolator(on ? Ui.SPATIAL : Ui.EFFECTS);
            fold.addUpdateListener(a -> size(Math.max(0, (int) a.getAnimatedValue())));
            if (!on) fold.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) { if (panel.getLayoutParams().height == 0) panel.setVisibility(INVISIBLE); }
            });
            fold.start();
        }
        private void size(int h) { panel.getLayoutParams().height = h; panel.requestLayout(); }
    }
    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i, View v, ViewGroup g) {
            FrameLayout box; Row r;
            if (v == null) { box = new FrameLayout(ListPage.this); r = new Row(); box.addView(r); box.setPadding(0, 0, 0, dp(2)); }
            else { box = (FrameLayout) v; r = (Row) box.getChildAt(0); }
            Item a = shown.get(i); r.item = a;
            r.setBackground(Ui.segment(ListPage.this, i == 0, i == shown.size() - 1)); r.setClipToOutline(true);
            r.name.setText(a.label); r.trail.removeAllViews(); r.panel.removeAllViews(); r.chevron.setVisibility(View.GONE);
            bind(r, a);
            Drawable d = icons.get(a.info.packageName); r.icon.setImageDrawable(d);
            if (d == null && !iconLoader.isShutdown()) iconLoader.execute(() -> {
                Drawable x = a.info.loadIcon(getPackageManager());
                runOnUiThread(() -> { icons.put(a.info.packageName, x); if (r.item == a) r.icon.setImageDrawable(x); });
            });
            return box;
        }
    }
    final LinearLayout.LayoutParams lp(int l, int t, int r, int b) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(dp(l), dp(t), dp(r), dp(b)); return p; }
    final int dp(float v) { return Ui.dp(this, v); }
    final ImageView round(int icon, String label, Runnable run) {
        ImageView v = new ImageView(this);
        v.setImageDrawable(Ui.icon(this, icon, "on_surface_variant")); v.setScaleType(ImageView.ScaleType.CENTER); v.setContentDescription(label);
        Drawable g = Ui.shape(this, Ui.color(this, "surface_bright"), 24, 24, 24, 24);
        v.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x1f808080), g, g));
        v.setOnClickListener(x -> run.run());
        return v;
    }
}
