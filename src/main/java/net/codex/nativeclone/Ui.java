package net.codex.nativeclone;

import net.codex.pixel.edgedual.Keys;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Material 3 Expressive tokens on plain framework views: system dynamic colour, type, shape and motion. */
final class Ui {
    /** M3 Expressive "default spatial" spring as its cubic equivalent (overshoots slightly). */
    static final Interpolator SPATIAL = new PathInterpolator(0.38f, 1.21f, 0.22f, 1f);
    static final Interpolator EFFECTS = new PathInterpolator(0.34f, 0.8f, 0.34f, 1f);
    static final int FULL = 999;

    static boolean night(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }
    static int color(Context c, String role) {
        int id = c.getResources().getIdentifier("system_" + role + (night(c) ? "_dark" : "_light"), "color", "android");
        return id != 0 ? c.getColor(id) : fallback(role, night(c));
    }
    /** Static scheme for versions without dynamic role colours (before Android 14). */
    private static int fallback(String role, boolean n) {
        switch (role) {
            case "primary": return n ? 0xffb1c5ff : 0xff495d92;
            case "on_primary": return n ? 0xff182e60 : 0xffffffff;
            case "primary_container": case "secondary_container": return n ? 0xff404659 : 0xffdce2f9;
            case "on_primary_container": case "on_secondary_container": return n ? 0xffdce2f9 : 0xff404659;
            case "surface_bright": return n ? 0xff2c2c31 : 0xfffdfbff;
            case "surface_container_highest": return n ? 0xff242428 : 0xffe3e2e6;
            case "error_container": return n ? 0xff93000a : 0xffffdad6;
            case "on_error_container": return n ? 0xffffdad6 : 0xff93000a;
            case "tertiary": return n ? 0xffe0bbdd : 0xff745470;
            case "outline_variant": return n ? 0xff45464f : 0xffc5c6d0;
            case "outline": return n ? 0xff8f9099 : 0xff757780;
            case "on_surface_variant": return n ? 0xffc5c6d0 : 0xff45464f;
            default: return n ? 0xffe3e2e6 : 0xff1b1b1f;
        }
    }
    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    static TextView text(Context c, String s, String style, int sp, String role) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color(c, role));
        t.setTypeface(Typeface.create("variable-" + style, Typeface.NORMAL));
        return t;
    }
    static Drawable shape(Context c, int fill, float tl, float tr, float br, float bl) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        float a = dp(c, tl), b = dp(c, tr), d = dp(c, br), e = dp(c, bl);
        g.setCornerRadii(new float[]{a, a, b, b, d, d, e, e});
        return g;
    }
    static Drawable card(Context c) { return shape(c, color(c, "surface_bright"), 28, 28, 28, 28); }
    /** One row of a segmented list: large outer corners, small inner ones. */
    static Drawable segment(Context c, boolean first, boolean last) {
        float t = first ? 28 : 4, b = last ? 28 : 4;
        Drawable g = shape(c, color(c, "surface_bright"), t, t, b, b);
        return new RippleDrawable(ColorStateList.valueOf(color(c, "on_surface") & 0xffffff | 0x1f000000), g, g);
    }
    static Drawable icon(Context c, int id, String role) {
        Drawable d = c.getDrawable(id).mutate();
        d.setTint(color(c, role));
        return d;
    }
    static void bars(Activity a) {
        int f = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        a.getWindow().getDecorView();
        a.getWindow().getInsetsController().setSystemBarsAppearance(night(a) ? 0 : f, f);
        a.getWindow().setNavigationBarContrastEnforced(false);
    }

    /** "Cookie" shape with an icon; keeps turning while there is no icon (busy). */
    static final class Cookie extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private Drawable icon; private float turn; private ValueAnimator spin;
        Cookie(Context c) { super(c); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        void set(int iconId, String bg, String fg) {
            boolean wait = iconId == 0;
            p.setColor(color(getContext(), bg));
            icon = wait ? null : Ui.icon(getContext(), iconId, fg);
            if (spin != null) spin.cancel();
            spin = wait ? ValueAnimator.ofFloat(0, 360) : ValueAnimator.ofFloat(turn % 40 - 120, 0);
            spin.setDuration(wait ? 4000 : 600);
            spin.setInterpolator(wait ? null : SPATIAL);
            if (wait) spin.setRepeatCount(ValueAnimator.INFINITE);
            spin.addUpdateListener(a -> { turn = (float) a.getAnimatedValue(); invalidate(); });
            spin.start();
        }
        @Override public void setVisibility(int v) { super.setVisibility(v); if (v != VISIBLE && spin != null) spin.cancel(); }
        @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); if (spin != null) spin.cancel(); }
        @Override protected void onDraw(Canvas c) {
            float x = getWidth() / 2f, y = getHeight() / 2f, r = Math.min(x, y) * 0.93f;
            path.rewind();
            for (int i = 0; i < 180; i++) {
                double t = Math.PI * i / 90;
                float q = r * (1 + 0.065f * (float) Math.cos(9 * t)), px = x + q * (float) Math.cos(t), py = y + q * (float) Math.sin(t);
                if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
            }
            path.close();
            c.save(); c.rotate(turn, x, y); c.drawPath(path, p); c.restore();
            if (icon == null) return;
            int s = dp(getContext(), 14);
            icon.setBounds((int) x - s, (int) y - s, (int) x + s, (int) y + s);
            icon.draw(c);
        }
    }

    /** M3 switch. The whole row is the touch target, so this only draws. */
    static final class Toggle extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Drawable check; private float v; private boolean on; private ValueAnimator a;
        Toggle(Context c) {
            super(c);
            check = Ui.icon(c, R.drawable.ic_check, "primary");
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        void set(boolean b, boolean animate) {
            on = b;
            if (a != null) a.cancel();
            if (!animate) { v = b ? 1 : 0; invalidate(); return; }
            a = ValueAnimator.ofFloat(v, b ? 1 : 0).setDuration(350);
            a.setInterpolator(SPATIAL);
            a.addUpdateListener(x -> { v = (float) x.getAnimatedValue(); invalidate(); });
            a.start();
        }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(dp(getContext(), 52), dp(getContext(), 32)); }
        @Override protected void onDraw(Canvas c) {
            Context x = getContext();
            float d = x.getResources().getDisplayMetrics().density, h = getHeight(), w = getWidth();
            p.setStyle(Paint.Style.FILL);
            p.setColor(color(x, on ? "primary" : "surface_container_highest"));
            c.drawRoundRect(0, 0, w, h, h / 2, h / 2, p);
            if (!on) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2 * d); p.setColor(color(x, "outline"));
                c.drawRoundRect(d, d, w - d, h - d, h / 2, h / 2, p);
                p.setStyle(Paint.Style.FILL);
            }
            float k = Math.min(1, Math.max(0, v)), cx = h / 2 + (w - h) * k;
            p.setColor(color(x, on ? "on_primary" : "outline"));
            c.drawCircle(cx, h / 2, (8 + 4 * k) * d, p);
            if (on && k > .5f) {
                int s = (int) (8 * d);
                check.setBounds((int) cx - s, (int) (h / 2) - s, (int) cx + s, (int) (h / 2) + s);
                check.draw(c);
            }
        }
    }

    /** Button of a connected group: the chosen one morphs to a pill, pressing squeezes its corners. */
    static final class Segment extends TextView {
        private final GradientDrawable g = new GradientDrawable();
        private final float l, r; private final float[] now; private ValueAnimator a; private boolean on;
        Segment(Context c, String s, boolean first, boolean last) {
            super(c);
            l = first ? 28 : 8; r = last ? 28 : 8; now = new float[]{l, r};
            setText(s); setTextSize(16); setGravity(Gravity.CENTER); setMinHeight(dp(c, 56));
            setPadding(dp(c, 4), dp(c, 12), dp(c, 4), dp(c, 12));
            setBackground(new RippleDrawable(ColorStateList.valueOf(0x1f808080), g, null));
            setClickable(true); setFocusable(true); set(false, false);
        }
        void set(boolean b, boolean animate) {
            on = b; setSelected(b);
            Context c = getContext();
            g.setColor(color(c, b ? "primary" : "surface_container_highest"));
            setTextColor(color(c, b ? "on_primary" : "on_surface_variant"));
            setTypeface(Typeface.create(b ? "variable-title-medium-emphasized" : "variable-title-medium", Typeface.NORMAL));
            rest(animate ? 450 : 0);
        }
        private void rest(int ms) { morph(on ? 28 : l, on ? 28 : r, ms); }
        @Override public void setPressed(boolean p) {
            boolean was = isPressed();
            super.setPressed(p);
            if (now == null || was == p) return;
            if (p) morph(14, 14, 150); else rest(450);
        }
        @Override public void setEnabled(boolean e) { super.setEnabled(e); setAlpha(e ? 1 : .38f); }
        private void morph(float x, float y, int ms) {
            if (a != null) a.cancel();
            float x0 = now[0], y0 = now[1];
            if (ms == 0) { now[0] = x; now[1] = y; apply(); return; }
            a = ValueAnimator.ofFloat(0, 1).setDuration(ms);
            a.setInterpolator(SPATIAL);
            a.addUpdateListener(v -> {
                float t = (float) v.getAnimatedValue();
                now[0] = Math.max(0, x0 + (x - x0) * t); now[1] = Math.max(0, y0 + (y - y0) * t); apply();
            });
            a.start();
        }
        private void apply() {
            float p = dp(getContext(), now[0]), q = dp(getContext(), now[1]);
            g.setCornerRadii(new float[]{p, p, q, q, q, q, p, p});
        }
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo i) {
            super.onInitializeAccessibilityNodeInfo(i);
            i.setClassName("android.widget.RadioButton"); i.setCheckable(true); i.setChecked(on);
        }
    }

    /** Lower part of a phone showing what the selected mode does to the bottom edge. */
    static final class Preview extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private float ext, fill; private ValueAnimator a;
        Preview(Context c) { super(c); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        void set(int mode, boolean animate) {
            float e = mode == Keys.EXTEND ? 1 : 0, f = mode == Keys.FILL ? 1 : 0, e0 = ext, f0 = fill;
            if (a != null) a.cancel();
            if (!animate) { ext = e; fill = f; invalidate(); return; }
            a = ValueAnimator.ofFloat(0, 1).setDuration(600);
            a.setInterpolator(EFFECTS);
            a.addUpdateListener(v -> {
                float t = (float) v.getAnimatedValue();
                ext = e0 + (e - e0) * t; fill = f0 + (f - f0) * t; invalidate();
            });
            a.start();
        }
        private void box(Canvas c, float l, float t, float r, float b, float rad, int col) {
            p.setColor(col); c.drawRoundRect(l, t, r, b, rad, rad, p);
        }
        @Override protected void onDraw(Canvas c) {
            Context x = getContext();
            float d = x.getResources().getDisplayMetrics().density, h = getHeight();
            float w = Math.min(getWidth() - 48 * d, 250 * d), l = (getWidth() - w) / 2, r = l + w, b = h - 26 * d;
            box(c, l - 7 * d, -60 * d, r + 7 * d, b + 7 * d, 41 * d, color(x, "outline"));
            clip.rewind();
            clip.addRoundRect(l, -60 * d, r, b, 34 * d, 34 * d, Path.Direction.CW);
            c.save(); c.clipPath(clip); c.drawColor(0xff000000);
            float end = b - 26 * d * (1 - ext), tab = end - 50 * d, gap = 10 * d, cw = (w - 3 * gap) / 2;
            int bar = color(x, "surface_bright");
            p.setColor(color(x, "primary_container")); c.drawRect(l, 0, r, end, p);
            for (int i = 0; i < 3; i++) for (int j = 0; j < 2; j++) {
                float cx = l + gap + j * (cw + gap), cy = -24 * d + i * 74 * d + j * 18 * d;
                box(c, cx, cy, cx + cw, cy + 64 * d, 14 * d, color(x, (i + j) % 2 == 0 ? "primary" : "tertiary"));
            }
            p.setColor(bar); c.drawRect(l, tab, r, end, p);
            for (int i = 0; i < 4; i++) {
                float cx = l + w * (i + .5f) / 4;
                box(c, cx - 9 * d, tab + 9 * d, cx + 9 * d, tab + 27 * d, (i == 0 ? 6 : 9) * d, color(x, i == 0 ? "primary" : "outline"));
                box(c, cx - 11 * d, tab + 33 * d, cx + 11 * d, tab + 37 * d, 2 * d, color(x, "outline_variant"));
            }
            if (fill > 0) {
                p.setColor(bar); p.setAlpha((int) (255 * Math.min(1, fill)));
                c.drawRect(l, end - 1, r, b, p); p.setAlpha(255);
            }
            float m = getWidth() / 2f;
            box(c, m - 36 * d, b - 13 * d, m + 36 * d, b - 9 * d, 2 * d, ext + fill < .5f || night(x) ? 0xfff2f2f2 : 0xff404040);
            c.restore();
        }
    }

    /** Pill button whose corners tighten while pressed. */
    static final class Pill extends TextView {
        private final GradientDrawable g = new GradientDrawable();
        private final float full; private float now; private ValueAnimator a;
        Pill(Context c, String s, int height, String bg, String fg) {
            super(c);
            full = now = height / 2f;
            setText(s); setTextSize(height > 44 ? 15 : 14); setGravity(Gravity.CENTER); setSingleLine(true);
            setTextColor(color(c, fg)); setTypeface(Typeface.create("variable-title-small-emphasized", Typeface.NORMAL));
            setMinHeight(dp(c, height)); setPadding(dp(c, 16), 0, dp(c, 16), 0);
            g.setColor(color(c, bg)); g.setCornerRadius(dp(c, full));
            setBackground(new RippleDrawable(ColorStateList.valueOf(0x1f808080), g, null));
            setFocusable(true);
        }
        @Override public CharSequence getAccessibilityClassName() { return "android.widget.Button"; }
        @Override public void setPressed(boolean p) {
            boolean was = isPressed();
            super.setPressed(p);
            if (g == null || was == p) return;
            if (a != null) a.cancel();
            a = ValueAnimator.ofFloat(now, p ? 10 : full).setDuration(p ? 150 : 450);
            a.setInterpolator(SPATIAL);
            a.addUpdateListener(v -> { now = Math.max(0, (float) v.getAnimatedValue()); g.setCornerRadius(dp(getContext(), now)); });
            a.start();
        }
    }

    /** Alert with a springy entrance. */
    static void ask(Activity c, int icon, boolean bad, String title, String body, String no, String yes, Runnable run) {
        if (c.isFinishing()) return;
        Dialog d = new Dialog(c);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL); box.setPadding(dp(c, 24), dp(c, 24), dp(c, 24), dp(c, 24));
        box.setBackground(shape(c, color(c, "surface_bright"), 32, 32, 32, 32));
        Cookie k = new Cookie(c); k.set(icon, bad ? "error_container" : "primary", bad ? "on_error_container" : "on_primary");
        box.addView(k, new LinearLayout.LayoutParams(dp(c, 56), dp(c, 56)));
        TextView t = text(c, title, "headline-small-emphasized", 24, "on_surface");
        t.setPadding(0, dp(c, 16), 0, dp(c, 12)); t.setAccessibilityHeading(true); box.addView(t);
        TextView b = text(c, body, "body-medium", 14, "on_surface_variant"); b.setLineSpacing(dp(c, 2), 1);
        ScrollView sv = new ScrollView(c); sv.addView(b); box.addView(sv, new LinearLayout.LayoutParams(-1, -2, 1));
        LinearLayout r = new LinearLayout(c); r.setPadding(0, dp(c, 24), 0, 0);
        if (no != null) {
            Pill n = new Pill(c, no, 48, "secondary_container", "on_secondary_container"); n.setOnClickListener(v -> d.dismiss());
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.rightMargin = dp(c, 8); r.addView(n, p);
        }
        Pill y = new Pill(c, yes, 48, bad ? "error_container" : "primary", bad ? "on_error_container" : "on_primary");
        y.setOnClickListener(v -> { d.dismiss(); if (run != null) run.run(); });
        r.addView(y, new LinearLayout.LayoutParams(0, -2, 1)); box.addView(r);
        d.setContentView(box);
        Window w = d.getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0)); w.setWindowAnimations(0);
        w.setLayout(Math.min(c.getResources().getDisplayMetrics().widthPixels - dp(c, 56), dp(c, 420)), -2);
        box.setScaleX(.8f); box.setScaleY(.8f); box.setAlpha(0);
        d.show();
        box.animate().scaleX(1).scaleY(1).setDuration(450).setInterpolator(SPATIAL).start();
        box.animate().alpha(1);
    }
}
