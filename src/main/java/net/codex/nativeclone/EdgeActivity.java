package net.codex.nativeclone;

import net.codex.pixel.edgedual.Keys;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Insets;
import android.os.Bundle;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class EdgeActivity extends Activity {
    private static final String[] NAMES = {"关闭", "底部延伸", "取色填充"};
    private static final String[] NOTES = {
            "保持系统默认效果。",
            "应用内容真正画到屏幕最底部，顶部和小白条不动。底部按钮可能与小白条重叠，把应用加入例外后会改用取色填充。",
            "应用布局不变，用上方相邻的主色填充底部黑边，并随页面和键盘渐变。这不是真实内容延伸。"};
    private final Ui.Segment[] seg = new Ui.Segment[3];
    private Ui.Cookie cookie; private Ui.Preview preview; private TextView title, detail, note, exSub;
    private View exRow, resetRow, state; private int shown = -1;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); Ui.bars(this);
        LinearLayout root = column();
        root.setPadding(dp(16), dp(8), dp(16), dp(24));
        ImageView back = new ImageView(this);
        back.setImageDrawable(Ui.icon(this, R.drawable.ic_back, "on_surface_variant")); back.setScaleType(ImageView.ScaleType.CENTER);
        back.setContentDescription("返回"); back.setBackground(Ui.shape(this, Ui.color(this, "surface_bright"), 24, 24, 24, 24));
        back.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(48), dp(48)); bp.bottomMargin = dp(12); root.addView(back, bp);
        TextView head = Ui.text(this, "底部沉浸", "display-small-emphasized", 36, "on_surface");
        head.setAccessibilityHeading(true); root.addView(head, lp(8, 0, 8, 20));

        LinearLayout st = row();
        st.setPadding(dp(16), dp(16), dp(20), dp(16)); st.setBackground(Ui.card(this));
        cookie = new Ui.Cookie(this); st.addView(cookie, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout sc = column();
        title = Ui.text(this, "正在检查", "title-large-emphasized", 22, "on_surface");
        detail = Ui.text(this, "", "body-medium", 14, "on_surface_variant");
        sc.addView(title); sc.addView(detail); st.addView(sc, rest());
        st.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(st, lp(0, 0, 0, 12)); st.setVisibility(View.GONE); state = st;

        LinearLayout card = column();
        card.setBackground(Ui.card(this)); card.setClipToOutline(true);
        preview = new Ui.Preview(this); card.addView(preview, new LinearLayout.LayoutParams(-1, dp(216)));
        LinearLayout group = row(); group.setPadding(dp(16), 0, dp(16), 0);
        for (int i = 0; i < 3; i++) {
            int m = i;
            seg[i] = new Ui.Segment(this, NAMES[i], i == 0, i == 2);
            seg[i].setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK);
                send(new Intent().putExtra(Keys.MODE, m));
            });
            LinearLayout.LayoutParams g = new LinearLayout.LayoutParams(0, -1, i == 0 ? .8f : 1.1f);
            if (i > 0) g.leftMargin = dp(2);
            group.addView(seg[i], g);
        }
        card.addView(group);
        note = Ui.text(this, "", "body-medium", 14, "on_surface_variant");
        note.setLineSpacing(dp(2), 1); note.setMinLines(3); card.addView(note, lp(20, 14, 20, 18));
        root.addView(card, lp(0, 0, 0, 12));

        exSub = Ui.text(this, "", "body-medium", 14, "on_surface_variant");
        exRow = item("应用例外", exSub, R.drawable.ic_apps, true, v -> startActivity(new Intent(this, ExceptionsActivity.class)));
        resetRow = item("恢复默认", Ui.text(this, "关闭效果，并还原两份例外名单", "body-medium", 14, "on_surface_variant"), R.drawable.ic_reset, false, v ->
                send(new Intent().putExtra(Keys.MODE, Keys.OFF).putExtra(Keys.EX_EXTEND, Keys.DEFAULT_EX).putExtra(Keys.EX_FILL, Keys.DEFAULT_EX)));
        root.addView(exRow, lp(0, 0, 0, 2)); root.addView(resetRow, lp(0, 0, 0, 0));
        root.addView(Ui.text(this, "对机主和分身空间的普通应用生效，不需要 Root 授权。", "body-small", 12, "on_surface_variant"), lp(20, 16, 20, 0));

        ScrollView sv = new ScrollView(this);
        sv.setClipToPadding(false); sv.setVerticalScrollBarEnabled(false); sv.addView(root);
        sv.setOnApplyWindowInsetsListener((v, in) -> {
            Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(i.left, i.top, i.right, i.bottom); return WindowInsets.CONSUMED;
        });
        setContentView(sv);
        cookie.set(0, "secondary_container", "on_secondary_container");
        render(Client.mode(this), false);
    }
    @Override protected void onResume() { super.onResume(); send(new Intent()); }

    private void send(Intent i) {
        Client.send(this, i, (code, data) -> {
            boolean live = code == 1;
            String t = live ? "模块已生效" : code == 2 ? "和当前系统不兼容" : "模块未生效";
            if (!t.contentEquals(title.getText())) cookie.set(live ? R.drawable.ic_check : R.drawable.ic_alert,
                    live ? "primary" : "error_container", live ? "on_primary" : "on_error_container");
            title.setText(t); state.setVisibility(live ? View.GONE : View.VISIBLE);
            detail.setText(live ? "版本 " + data : code == 2 ? "模块已经加载，不用再重启。请把下面的内容和系统版本发给开发者：\n" + data : "请在 LSPosed 启用“Pixel 工具箱”并勾选“系统框架”。勾选后要重启才生效：\n· 临时 Root：只能软重启，不能整机重启\n· 刷 boot 的 Root：正常重启即可\n需要 Android 15 或更高版本。");
            fill = data == null || !data.contains(Keys.NO_FILL);
            if (live && !fill) { state.setVisibility(View.VISIBLE); detail.setText("当前系统不支持取色填充，底部延伸可以使用。"); }
            render(Client.mode(this), live);
        });
    }
    private boolean fill = true;
    private void render(int mode, boolean live) {
        int m = mode < 0 || mode > 2 ? 0 : mode;
        for (int i = 0; i < 3; i++) { if (shown != m) seg[i].set(i == m, shown >= 0); seg[i].setEnabled(live && (i != Keys.FILL || fill)); }
        if (shown != m) { preview.set(m, shown >= 0); note.setText(NOTES[m]); }
        shown = m;
        int n = Client.exceptions(this, m).size();
        exSub.setText(m == Keys.OFF ? "先选择一种模式" : n == 0 ? "未设置" : n + (m == Keys.EXTEND ? " 个应用改用取色填充" : " 个应用保持系统原样"));
        enable(exRow, live && m != Keys.OFF); enable(resetRow, live);
    }
    private static void enable(View v, boolean e) { v.setEnabled(e); v.setAlpha(e ? 1 : .38f); }

    private View item(String name, TextView sub, int icon, boolean first, View.OnClickListener c) {
        LinearLayout r = row();
        r.setMinimumHeight(dp(76)); r.setPadding(dp(16), dp(12), dp(16), dp(12));
        r.setBackground(Ui.segment(this, first, !first)); r.setOnClickListener(c);
        ImageView i = new ImageView(this);
        i.setImageDrawable(Ui.icon(this, icon, "on_secondary_container")); i.setScaleType(ImageView.ScaleType.CENTER);
        i.setBackground(Ui.shape(this, Ui.color(this, "secondary_container"), Ui.FULL, Ui.FULL, Ui.FULL, Ui.FULL));
        r.addView(i, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout t = column();
        t.addView(Ui.text(this, name, "title-medium-emphasized", 16, "on_surface")); t.addView(sub);
        r.addView(t, rest());
        if (first) { ImageView n = new ImageView(this); n.setImageDrawable(Ui.icon(this, R.drawable.ic_next, "on_surface_variant")); r.addView(n); }
        return r;
    }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    private LinearLayout.LayoutParams rest() { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.leftMargin = dp(16); return p; }
    private LinearLayout.LayoutParams lp(int l, int t, int r, int b) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.setMargins(dp(l), dp(t), dp(r), dp(b)); return p; }
    private int dp(float v) { return Ui.dp(this, v); }
}
