package com.pvzhe.hybrid;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.Insets;

import com.winlator.R;

/** Drag anywhere on the strip. A drag cancels the child click or long press. */
final class ModifierToolbar extends LinearLayout {
    final TextView menu, pause, speed, shortcut;
    private final TextView fold;
    private final FrameLayout root;
    private final java.util.List<android.view.View> tools;
    private final SharedPreferences prefs;
    private final int slop;
    private Insets safe = Insets.NONE;
    private boolean folded, dragging, paused, boosted, active;
    private float downX, downY, startX, startY;
    private float horizontal, vertical;

    ModifierToolbar(Activity activity, FrameLayout root, java.util.List<android.view.View> tools, SharedPreferences prefs) {
        super(activity);
        this.root = root;
        this.tools = tools;
        this.prefs = prefs;
        slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        setElevation(dp(5));
        setGravity(Gravity.CENTER_VERTICAL);
        setClickable(true);
        menu = key("修改");
        menu.setCompoundDrawablesWithIntrinsicBounds(R.drawable.modifier_leaf, 0, 0, 0);
        menu.setCompoundDrawablePadding(dp(2));
        pause = key("暂停");
        speed = key("1×");
        shortcut = key("");
        fold = key("−");
        fold.setOnClickListener(v -> {
            folded = !folded;
            applyOptions();
        });
        horizontal = prefs.getFloat("barX", 1f);
        vertical = prefs.getFloat("barY", -1f);
        root.addView(this, new FrameLayout.LayoutParams(-2, -2));
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> place());
        addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> place());
        applyOptions();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView key(String label) {
        TextView key = new TextView(getContext());
        key.setText(label);
        key.setGravity(Gravity.CENTER);
        key.setSingleLine(true);
        addView(key, new LayoutParams(-2, -2));
        return key;
    }

    void applyOptions() {
        int size = prefs.getInt("size", 1);
        setAlpha(prefs.getInt("barAlpha", 75) / 100f);
        int h = dp(36 + size * 6);
        for (int i = 0; i < getChildCount(); i++) {
            TextView key = (TextView) getChildAt(i);
            key.setHeight(h);
            key.setMinWidth(key == fold ? dp(32) : h + dp(4));
            key.setPadding(dp(6 + size), 0, dp(6 + size), 0);
            key.setTextSize(TypedValue.COMPLEX_UNIT_DIP, key == fold ? 21 : 12 + size);
        }
        pause.setVisibility(!folded && prefs.getBoolean("showPause", true) ? VISIBLE : GONE);
        speed.setVisibility(!folded && prefs.getBoolean("showSpeed", true) ? VISIBLE : GONE);
        shortcut.setVisibility(!folded && prefs.getInt("shortcut", 0) != 0 ? VISIBLE : GONE);
        fold.setText(folded ? "+" : "−");
        fold.setContentDescription(folded ? "展开快捷栏" : "折叠快捷栏");
        paintKeys();
        place();
    }

    void state(boolean paused, String rate, String custom, boolean active) {
        this.paused = paused;
        this.boosted = !rate.equals("1×") && !rate.equals("—");
        this.active = active;
        pause.setText(paused ? "继续" : "暂停");
        speed.setText(rate);
        shortcut.setText(custom);
        paintKeys();
    }

    void disconnected() {
        paused = boosted = active = false;
        menu.setText("已断开");
        pause.setVisibility(GONE);
        speed.setVisibility(GONE);
        shortcut.setVisibility(GONE);
        fold.setVisibility(GONE);
        paintKeys();
    }

    private void paintKeys() {
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(14));
        background.setColor(0xff162e2b);
        background.setStroke(dp(1), 0xff70cdac);
        setBackground(background);
        for (int i = 0; i < getChildCount(); i++) {
            TextView key = (TextView) getChildAt(i);
            boolean orange = (paused && (key == pause || (key == menu && pause.getVisibility() == GONE)))
                    || (key == shortcut && active && prefs.getInt("shortcut", 0) == 8);
            boolean green = (key == speed && boosted) || (key == shortcut && active);
            int color = orange ? 0xffffa249 : 0xff71e1ac;
            key.setTextColor(orange || green ? 0xff102822 : 0xfff0fff8);
            if (orange || green) {
                GradientDrawable selected = new GradientDrawable();
                selected.setCornerRadius(dp(12));
                selected.setColor(color);
                key.setBackground(selected);
            } else key.setBackground(null);
        }
    }

    void insets(Insets insets) {
        safe = insets;
        place();
    }

    void resetPosition() {
        horizontal = 1f;
        vertical = -1f;
        folded = false;
        applyOptions();
    }

    private int roomX() {
        return Math.max(0, root.getWidth() - safe.left - safe.right - getWidth());
    }

    private int roomY() {
        return Math.max(0, root.getHeight() - safe.top - safe.bottom - getHeight());
    }

    private void place() {
        if (dragging || getWidth() == 0) return;
        float x = prefs.getBoolean("snap", true) ? (horizontal < .5f ? 0f : 1f) : horizontal;
        setX(safe.left + roomX() * x);
        float bottom = 0;
        if (vertical < 0) {
            for (android.view.View tool : tools) {
                if (tool.getVisibility() == VISIBLE && tool.getScaleY() > 0)
                    bottom = Math.max(bottom, tool.getY() + tool.getHeight() * tool.getScaleY());
            }
        }
        setY(vertical < 0 ? Math.min(safe.top + roomY(), Math.max(safe.top, bottom + dp(8)))
                : safe.top + roomY() * vertical);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            dragging = false;
            downX = event.getRawX();
            downY = event.getRawY();
            startX = getX();
            startY = getY();
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE &&
                (Math.abs(event.getRawX() - downX) > slop || Math.abs(event.getRawY() - downY) > slop)) {
            dragging = true;
        }
        return dragging;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            dragging = false;
            place();
        } else if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            float x = startX + event.getRawX() - downX;
            float y = startY + event.getRawY() - downY;
            setX(Math.max(safe.left, Math.min(x, safe.left + roomX())));
            setY(Math.max(safe.top, Math.min(y, safe.top + roomY())));
            if (action == MotionEvent.ACTION_UP) {
                dragging = false;
                horizontal = (getX() - safe.left) / Math.max(1f, roomX());
                vertical = (getY() - safe.top) / Math.max(1f, roomY());
                if (prefs.getBoolean("snap", true)) horizontal = horizontal < .5f ? 0f : 1f;
                place();
                rememberPosition();
            }
        }
        return true;
    }

    void rememberPosition() {
        if (prefs.getBoolean("rememberPosition", true))
            prefs.edit().putFloat("barX", horizontal).putFloat("barY", vertical).apply();
        else prefs.edit().remove("barX").remove("barY").apply();
    }
}
