package com.pvzhe.hybrid;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.graphics.Insets;
import com.winlator.R;
import android.app.AlertDialog;
import android.text.InputType;
import android.util.Log;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.winlator.core.EnvVars;

import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One private loopback connection to the in-process 3.21 DLL. */
final class ModifierPanel {
    // Operation numbers match Sun321.cpp. READ is the argument for a query.
    private static final int READ = -1, PAUSE = 20, SUN = 21, GOLD = 22, SILVER = 23, DIAMOND = 24,
            KILL = 25, CLEAR = 26, WIN = 27, LEVELS = 28, SPEED = 29, ROUND = 30,
            RESTORE_CARS = 31, START_CARS = 32;
    private static final String[] RESOURCES = {"阳光", "金币", "银币", "钻石", "无尽轮数"};
    private static final int[] DURATIONS = {20, 10, 5, 2, 1};
    private static final String[] RATES = {"0.5×", "1×", "2×", "5×", "10×"};
    private static final int[] QUICK_OPS = {0, KILL, 4, 6, 8, 1, 2, 3, 5, 7, 9, 10, 11, 12, 13, 15, 16, 17, 18, 19};
    private static final String[] SIZES = {"小号", "标准", "大号"};
    private final SharedPreferences prefs;
    private final ModifierToolbar toolbar;
    private boolean gameReady, linked;
    private int duration;
    private int shortcut;
    private TextView customButton, sizeButton;
    private final ScrollView options;
    private final int settingsStart;
    private final Activity activity;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private ServerSocket listener;
    private Socket client;
    private DataInputStream input;
    private DataOutputStream output;
    private AlertDialog dialog;
    private boolean connected;
    private String connectionMessage = "等待 3.21 辅助程序连接";

    private final FrameLayout root;
    private final LinearLayout panel;
    private final TextView[] tabs = new TextView[5], amounts = new TextView[RESOURCES.length];
    private final LinearLayout[] pages = new LinearLayout[tabs.length];
    private final SwitchCompat[] toggles = new SwitchCompat[PAUSE];
    private final TextView[] speeds = new TextView[DURATIONS.length];
    private final java.util.List<View> controls = new java.util.ArrayList<>();
    private int page;
    private Insets safe = Insets.NONE;
    private boolean busy;

    ModifierPanel(Activity activity, FrameLayout root, java.util.List<android.view.View> tools, Runnable closeOthers) {
        this.activity = activity;
        this.root = root;
        prefs = activity.getSharedPreferences("modifier321", Activity.MODE_PRIVATE);
        shortcut = prefs.getInt("shortcut", 0);
        toolbar = new ModifierToolbar(activity, root, tools, prefs);
        controls.add(toolbar.pause);
        controls.add(toolbar.speed);
        controls.add(toolbar.shortcut);
        toolbar.pause.setOnClickListener(v -> flip(PAUSE));
        toolbar.speed.setOnClickListener(v -> request(SPEED, duration == 10 ? 5 : duration == 5 ? 2 : 10));
        toolbar.speed.setOnLongClickListener(v -> {
            choose("游戏倍速", RATES, rateIndex(), index -> request(SPEED, DURATIONS[index]));
            return true;
        });
        toolbar.shortcut.setOnClickListener(v -> {
            if (shortcut == KILL) request(KILL, 0);
            else if (shortcut != 0) flip(shortcut);
        });

        panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(3), dp(14), dp(5));
        panel.setBackground(shape(0xff1a2d2e, 18, 0xff486660));
        panel.getBackground().setAlpha(prefs.getInt("panelAlpha", 95) * 255 / 100);
        panel.setElevation(dp(6));
        panel.setClickable(true);
        panel.setVisibility(View.GONE);
        root.addView(panel, new FrameLayout.LayoutParams(dp(320), -2));

        LinearLayout header = row(panel, 32);
        TextView title = text("杂交助手", 17, 0xfff4fff9);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setCompoundDrawablesWithIntrinsicBounds(R.drawable.modifier_leaf, 0, 0, 0);
        title.setCompoundDrawablePadding(dp(6));
        title.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
        header.addView(text("3.21", 12, 0xffa1c5b9), dp(46), -1);
        TextView hide = text("−", 25, 0xffd7ede5);
        hide.setContentDescription("收起修改器");
        hide.setOnClickListener(v -> collapse());
        header.addView(hide, dp(36), -1);
        draggable(header, panel);
        TextView disclaimer = text("本修改器完全免费，请勿付费购买。", 13, 0xffffdd89);
        disclaimer.setTypeface(Typeface.DEFAULT_BOLD);
        panel.addView(disclaimer, -1, dp(22));

        LinearLayout bar = row(panel, 36);
        bar.setBackground(shape(0xff102321, 10, 0));
        String[] names = {"常用", "战斗", "进阶", "资源", "设置"};
        options = new ScrollView(activity);
        options.setScrollbarFadingEnabled(false);
        for (int i = 0; i < pages.length; i++) {
            final int index = i;
            tabs[i] = button(bar, names[i], v -> showPage(index));
            pages[i] = new LinearLayout(activity);
            pages[i].setOrientation(LinearLayout.VERTICAL);
            pages[i].setPadding(0, dp(5), 0, 0);
            if (i == 4) {
                options.addView(pages[i], -1, -2);
                panel.addView(options, -1, dp(205));
            } else panel.addView(pages[i], -1, -2);
        }

        resourceRow(pages[0], SUN);
        switches(pages[0], 1, "免费种植", "无冷却", "随意种植", "柱子模式",
                "植物无敌", "自动收集", "植物不睡", "暂停出怪");

        LinearLayout speed = row(pages[1], 40);
        speed.addView(text("倍速", 13, 0xffb5d4c9), dp(42), -1);
        for (int i = 0; i < speeds.length; ++i) {
            final int ms = DURATIONS[i];
            speeds[i] = button(speed, RATES[i], v -> request(SPEED, ms));
        }
        switches(pages[1], 9, "随机子弹", "超级攻速", "无限小推车", "迷雾透视");
        LinearLayout last = row(pages[1], 40);
        last.setBackground(shape(0xff233a39, 9, 0));
        addSwitch(last, 13, "传送带无冷却");
        addSwitch(last, PAUSE, "高级暂停");
        LinearLayout actions = row(pages[1], 40);
        button(actions, "清空僵尸", v -> request(KILL, 0));
        button(actions, "清空植物", v -> request(CLEAR, 0)).setTextColor(0xffffbc9f);
        button(actions, "直接过关", v -> request(WIN, 0)).setTextColor(0xffffdc83);

        switches(pages[2], 15, "英雄无限种植", "罐子透视", "不留坑", "超级铲子", "一击必杀");
        LinearLayout cars = row(pages[2], 40);
        button(cars, "恢复小推车", v -> request(RESTORE_CARS, 0));
        button(cars, "启动全部小车", v -> request(START_CARS, 0));
        resourceRow(pages[2], ROUND);

        resourceRow(pages[3], GOLD);
        resourceRow(pages[3], SILVER);
        resourceRow(pages[3], DIAMOND);
        switches(pages[3], 14, "解锁全部植物");
        button(row(pages[3], 40), "解锁全部关卡", v -> confirmLevels()).setTextColor(0xffffdc83);
        settingsStart = controls.size();
        settings();
        syncToolbar();
        showPage(0);
        toolbar.menu.setOnClickListener(v -> {
            closeOthers.run();
            toolbar.setVisibility(View.INVISIBLE);
            panel.setVisibility(View.VISIBLE);
            panel.post(this::placePanel);
            if (connected && !busy) refreshPage();
            else if (!connected) notice(connectionMessage);
        });
        enableControls(false);
    }

    private int dp(int n) {
        return Math.round(n * activity.getResources().getDisplayMetrics().density);
    }

    private TextView text(String label, int size, int color) {
        TextView view = new TextView(activity);
        view.setText(label);
        view.setGravity(Gravity.CENTER);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setTextColor(color);
        return view;
    }

    private LinearLayout row(LinearLayout parent, int height) {
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row, -1, dp(height));
        return row;
    }

    private TextView button(LinearLayout parent, String label, View.OnClickListener click) {
        TextView button = text(label, 14, 0xffe7f6ed);
        button.setBackground(shape(0xff314b46, 8, 0));
        button.setOnClickListener(click);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
        params.setMargins(dp(2), dp(3), dp(2), dp(3));
        parent.addView(button, params);
        controls.add(button);
        return button;
    }

    private static int resourceIndex(int op) {
        return op == ROUND ? 4 : op - SUN;
    }

    private void resourceRow(LinearLayout parent, int op) {
        LinearLayout line = row(parent, 40);
        TextView amount = text(RESOURCES[resourceIndex(op)] + "  —", op == ROUND ? 13 : 15, 0xffffdd89);
        amounts[resourceIndex(op)] = amount;
        amount.setGravity(Gravity.CENTER_VERTICAL);
        amount.setPadding(dp(6), 0, 0, 0);
        amount.setTypeface(Typeface.DEFAULT_BOLD);
        amount.setOnClickListener(v -> editResource(op));
        controls.add(amount);
        line.addView(amount, new LinearLayout.LayoutParams(0, -1, 3));
        button(line, "刷新", v -> request(op, READ));
        TextView edit = button(line, "修改", v -> editResource(op));
        edit.setTextColor(0xff22332c);
        edit.setBackground(shape(0xffffd677, 8, 0));
    }

    private void switches(LinearLayout parent, int first, String... labels) {
        LinearLayout pair = null;
        for (int i = 0; i < labels.length; i++) {
            if (i % 2 == 0) {
                pair = row(parent, 40);
                if (i % 4 == 0) pair.setBackground(shape(0xff233a39, 9, 0));
            }
            addSwitch(pair, first + i, labels[i]);
        }
    }

    private void addSwitch(LinearLayout line, int op, String label) {
        SwitchCompat toggle = switchView(line, label, op == PAUSE || op == 8);
        toggle.setOnCheckedChangeListener((view, enabled) -> {
            if (busy) return;
            view.setChecked(!enabled);
            request(op, enabled ? 1 : 0);
        });
        toggles[op - 1] = toggle;
        controls.add(toggle);
    }

    private SwitchCompat switchView(LinearLayout line, String label, boolean orange) {
        int[][] states = {{android.R.attr.state_checked}, {}};
        SwitchCompat toggle = new SwitchCompat(activity);
        toggle.setText(label);
        toggle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, label.length() >= 6 ? 13 : 14);
        toggle.setTextColor(0xfff4fff9);
        toggle.setThumbTintList(new ColorStateList(states, new int[]{orange ? 0xffffb269 : 0xff7df2b6, 0xffbacbc7}));
        toggle.setTrackTintList(new ColorStateList(states, new int[]{orange ? 0xffb36322 : 0xff25855e, 0xff526665}));
        toggle.setPadding(dp(5), 0, dp(5), 0);
        line.addView(toggle, new LinearLayout.LayoutParams(0, -1, 1));
        return toggle;
    }

    private void flip(int op) {
        request(op, toggles[op - 1].isChecked() ? 0 : 1);
    }

    private String shortcutName(int op) {
        if (op == 0) return "未设置";
        if (op == KILL) return "清空僵尸";
        return toggles[op - 1].getText().toString();
    }

    private int rateIndex() {
        for (int i = 0; i < DURATIONS.length; i++) if (duration == DURATIONS[i]) return i;
        return -1;
    }

    private void syncToolbar() {
        int index = rateIndex();
        toolbar.state(toggles[PAUSE - 1].isChecked(), index < 0 ? "—" : RATES[index],
                shortcutName(shortcut), shortcut > 0 && shortcut != KILL && toggles[shortcut - 1].isChecked());
    }

    private void choose(String title, String[] labels, int selected, java.util.function.IntConsumer apply) {
        dialog = new AlertDialog.Builder(activity, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle(title)
                .setSingleChoiceItems(labels, selected, (d, index) -> {
                    d.dismiss();
                    apply.accept(index);
                })
                .setNegativeButton("取消", null)
                .setOnDismissListener(d -> { if (dialog == d) dialog = null; })
                .show();
    }

    private void settings() {
        LinearLayout body = pages[4];
        LinearLayout show = row(body, 42);
        setting(show, "暂停按钮", "showPause", true);
        setting(show, "倍速按钮", "showSpeed", true);
        customButton = button(row(body, 42), "快捷按钮 · " + shortcutName(shortcut), v -> {
            String[] labels = new String[QUICK_OPS.length];
            int selected = 0;
            for (int i = 0; i < labels.length; ++i) {
                labels[i] = shortcutName(QUICK_OPS[i]);
                if (QUICK_OPS[i] == shortcut) selected = i;
            }
            choose("自定义快捷按钮", labels, selected, index -> {
                shortcut = QUICK_OPS[index];
                prefs.edit().putInt("shortcut", shortcut).apply();
                customButton.setText("快捷按钮 · " + labels[index]);
                syncToolbar();
                toolbar.applyOptions();
            });
        });
        LinearLayout memory = row(body, 42);
        setting(memory, "记忆开关", "rememberRules", true);
        setting(memory, "记忆倍速", "rememberSpeed", false);
        LinearLayout position = row(body, 42);
        setting(position, "记忆位置", "rememberPosition", true);
        setting(position, "边缘吸附", "snap", true);
        button(row(body, 42), "一键关闭全部修改", v -> applyRules(true)).setTextColor(0xffffbc9f);
        sizeButton = button(row(body, 42), "按钮大小 · " + SIZES[prefs.getInt("size", 1)], v ->
                choose("按钮大小", SIZES, prefs.getInt("size", 1), index -> {
                    prefs.edit().putInt("size", index).apply();
                    sizeButton.setText("按钮大小 · " + SIZES[index]);
                    toolbar.applyOptions();
                }));
        opacity("面板", "panelAlpha", 95);
        opacity("悬浮按钮", "barAlpha", 75);
        button(row(body, 42), "恢复默认设置", v -> {
            prefs.edit().clear().apply();
            shortcut = 0;
            rememberRules();
            panel.getBackground().setAlpha(95 * 255 / 100);
            toolbar.resetPosition();
            syncToolbar();
            controls.subList(settingsStart, controls.size()).clear();
            body.removeAllViews();
            settings();
            options.scrollTo(0, 0);
            notice("已恢复默认设置，当前游戏开关未改变");
        });
    }

    private void setting(LinearLayout parent, String label, String key, boolean initial) {
        SwitchCompat toggle = switchView(parent, label, false);
        controls.add(toggle);
        toggle.setChecked(prefs.getBoolean(key, initial));
        toggle.setOnCheckedChangeListener((v, enabled) -> {
            prefs.edit().putBoolean(key, enabled).apply();
            if (key.equals("rememberRules")) rememberRules();
            if (key.equals("rememberSpeed")) rememberSpeed();
            if (key.equals("rememberPosition")) toolbar.rememberPosition();
            toolbar.applyOptions();
        });
    }

    private void opacity(String title, String key, int initial) {
        LinearLayout line = row(pages[4], 44);
        int percent = prefs.getInt(key, initial);
        TextView label = text(title + " " + percent + "%", 13, 0xffe7f6ed);
        line.addView(label, dp(104), -1);
        SeekBar slider = new SeekBar(activity);
        slider.setContentDescription(title + "透明度");
        slider.setMin(1);
        slider.setMax(100);
        slider.setProgress(percent);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onProgressChanged(SeekBar bar, int value, boolean user) {
                label.setText(title + " " + value + "%");
                if (key.equals("panelAlpha")) panel.getBackground().setAlpha(value * 255 / 100);
                else toolbar.setAlpha(value / 100f);
            }
            public void onStopTrackingTouch(SeekBar bar) {
                prefs.edit().putInt(key, bar.getProgress()).apply();
            }
        });
        line.addView(slider, new LinearLayout.LayoutParams(0, -1, 1));
    }

    private void highlight(TextView view, boolean selected) {
        view.setSelected(selected);
        view.setTextColor(selected ? 0xff16362d : 0xffd1e6dc);
        view.setBackground(shape(selected ? 0xff80e8b9 : 0xff263e3c, 8, 0));
    }

    private void showPage(int selected) {
        page = selected;
        for (int i = 0; i < tabs.length; i++) {
            highlight(tabs[i], i == page);
            View content = i == 4 ? options : pages[i];
            content.setVisibility(i == page ? View.VISIBLE : View.GONE);
        }
        if (connected && !busy) refreshPage();
    }

    private void refreshPage() {
        if (page == 0) request(SUN, READ);
        else if (page == 1) request(SPEED, READ);
        else if (page == 2) request(ROUND, READ);
        else if (page == 3) request(GOLD, READ, SILVER, DIAMOND);
    }

    private GradientDrawable shape(int color, int radius, int outline) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        if (outline != 0) bg.setStroke(dp(1), outline);
        return bg;
    }

    void setInsets(Insets insets) {
        safe = insets;
        toolbar.insets(safe);
        if (panel.getVisibility() == View.VISIBLE) move(panel, panel.getX(), panel.getY());
    }

    private void placePanel() {
        float x = toolbar.getX();
        if (x + toolbar.getWidth() / 2f > root.getWidth() / 2f)
            x += toolbar.getWidth() - panel.getWidth();
        move(panel, x, toolbar.getY() + (toolbar.getHeight() - panel.getHeight()) / 2f);
    }

    private void move(View view, float x, float y) {
        view.setX(Math.max(safe.left, Math.min(x, root.getWidth() - safe.right - view.getWidth())));
        view.setY(Math.max(safe.top, Math.min(y, root.getHeight() - safe.bottom - view.getHeight())));
    }

    private void draggable(View handle, View target) {
        int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        handle.setOnTouchListener(new View.OnTouchListener() {
            float x, y, startX, startY;
            boolean dragging;

            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x = e.getRawX();
                        y = e.getRawY();
                        startX = target.getX();
                        startY = target.getY();
                        dragging = false;
                        break;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - x, dy = e.getRawY() - y;
                        if (Math.abs(dx) > slop || Math.abs(dy) > slop) dragging = true;
                        if (dragging) move(target, startX + dx, startY + dy);
                        break;
                    case MotionEvent.ACTION_UP:
                        if (!dragging) v.performClick();
                        break;
                }
                return true;
            }
        });
    }

    boolean collapse() {
        if (panel.getVisibility() != View.VISIBLE) return false;
        panel.setVisibility(View.GONE);
        toolbar.setVisibility(View.VISIBLE);
        return true;
    }

    private void notice(String message) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
    }

    private void enableControls(boolean enabled) {
        for (View view : controls) view.setEnabled(enabled);
    }

    // Called on the launch thread before Wine inherits the environment.
    synchronized void start(EnvVars env) {
        if (worker.isShutdown()) return;
        try {
            listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
            String token = UUID.randomUUID().toString();
            env.put("PVZ_SUN_PORT", listener.getLocalPort());
            env.put("PVZ_SUN_TOKEN", token);
            worker.execute(() -> accept(token));
        } catch (IOException e) {
            failed(e);
        }
    }

    private void accept(String token) {
        try (ServerSocket server = listener) {
            Socket socket = server.accept();
            synchronized (this) {
                if (worker.isShutdown()) {
                    socket.close();
                    return;
                }
                client = socket;
            }
            input = new DataInputStream(socket.getInputStream());
            output = new DataOutputStream(new java.io.BufferedOutputStream(socket.getOutputStream()));
            byte[] expected = token.getBytes(StandardCharsets.US_ASCII);
            byte[] received = new byte[expected.length];
            input.readFully(received);
            if (!Arrays.equals(expected, received)) throw new IOException("Invalid Sun321 session");
            activity.runOnUiThread(() -> {
                if (worker.isShutdown()) return;
                linked = true;
                Log.i("Sun321", "Launcher connected");
                if (gameReady) beginSession();
            });
        } catch (IOException e) {
            failed(e);
        }
    }

    // The DLL connects during process startup, before app + 0x454 exists.
    // Restore once both the DLL and the game's first visible frame are present.
    void onGameReady() {
        gameReady = true;
        if (linked) beginSession();
    }

    private void beginSession() {
        connected = true;
        applyRules(false);
    }

    private int currentRules() {
        int mask = 0;
        for (int i = 0; i < PAUSE - 1; i++) if (toggles[i].isChecked()) mask |= 1 << i;
        return mask;
    }

    private void rememberRules() {
        int mask = prefs.getBoolean("rememberRules", true) ? currentRules() : 0;
        prefs.edit().putInt("rules", mask).apply();
    }

    private void rememberSpeed() {
        if (prefs.getBoolean("rememberSpeed", false) && rateIndex() >= 0)
            prefs.edit().putInt("duration", duration).apply();
        else prefs.edit().remove("duration").apply();
    }

    private void applyRules(boolean disable) {
        // Only the switches before PAUSE and the optional speed may be replayed.
        int saved = prefs.getBoolean("rememberRules", true) ? prefs.getInt("rules", 0) : 0;
        int mask = disable ? currentRules() : saved & ((1 << (PAUSE - 1)) - 1);
        if (disable && toggles[PAUSE - 1].isChecked()) mask |= 1 << (PAUSE - 1);
        int ms = disable ? 10 : prefs.getBoolean("rememberSpeed", false) ? prefs.getInt("duration", READ) : READ;
        int[] commands = new int[2 * (Integer.bitCount(mask) + 1)];
        int index = 0;
        for (int op = 1; op <= PAUSE; ++op) {
            if ((mask & (1 << (op - 1))) == 0) continue;
            commands[index++] = op;
            commands[index++] = disable ? 0 : 1;
        }
        commands[index++] = SPEED;
        commands[index] = ms;
        send(commands, disable ? Batch.DISABLE : Batch.RESTORE);
    }

    private void confirmLevels() {
        dialog = new AlertDialog.Builder(activity, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("解锁全部关卡？")
                .setMessage("会将当前存档中未完成的关卡标为已完成，无法通过开关撤销。已有成绩会保留。")
                .setNegativeButton("取消", null)
                .setPositiveButton("确认解锁", (d, which) -> request(LEVELS, 0))
                .setOnDismissListener(d -> { if (dialog == d) dialog = null; })
                .show();
    }

    private void editResource(int op) {
        String name = RESOURCES[resourceIndex(op)];
        AlertDialog.Builder builder = new AlertDialog.Builder(activity, android.R.style.Theme_Material_Light_Dialog_Alert);
        LinearLayout body = new LinearLayout(builder.getContext());
        int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        body.setPadding(pad, 0, pad, 0);
        EditText amount = new EditText(builder.getContext());
        amount.setHint("输入目标" + name + "数量");
        amount.setInputType(InputType.TYPE_CLASS_NUMBER);
        amount.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        body.addView(amount, LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dialog = builder
                .setTitle("修改" + name)
                .setView(body)
                .setPositiveButton("写入", null)
                .setNegativeButton("关闭", null)
                .create();
        dialog.setOnDismissListener(d -> {
            if (dialog == d) dialog = null;
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                int value = Integer.parseInt(amount.getText().toString());
                if (value < 0) throw new NumberFormatException();
                dialog.dismiss();
                request(op, value);
            } catch (NumberFormatException e) {
                amount.setError("请输入 0 到 2147483647 之间的整数");
            }
        });
    }

    private void request(int op, int value, int... extraReads) {
        int[] commands = new int[2 + 2 * extraReads.length];
        commands[0] = op;
        commands[1] = value;
        for (int i = 0; i < extraReads.length; i++) {
            commands[2 + 2 * i] = extraReads[i];
            commands[3 + 2 * i] = READ;
        }
        send(commands, Batch.NONE);
    }

    private enum Batch { NONE, RESTORE, DISABLE }

    private void send(int[] commands, Batch batch) {
        busy = true;
        enableControls(false);
        StringBuilder errors = new StringBuilder();
        worker.execute(() -> {
            try {
                for (int i = 0; i < commands.length; i += 2) {
                    int op = commands[i], value = commands[i + 1];
                    output.writeInt(op);
                    output.writeInt(value);
                    output.flush();
                    int code = input.readInt();
                    int result = input.readInt();
                    activity.runOnUiThread(() -> {
                        if (worker.isShutdown()) return;
                        if (batch != Batch.NONE && (code != 0 || value != READ && result != value)) {
                            if (errors.length() > 0) errors.append("、");
                            errors.append(op == SPEED ? "倍速" : toggles[op - 1].getText());
                            Log.w("Sun321", batch + " op=" + op + " code=" + code + " result=" + result);
                        }
                        if (batch == Batch.NONE || code == 0) showResult(op, value, code, result, batch);
                    });
                }
                activity.runOnUiThread(() -> {
                    if (worker.isShutdown()) return;
                    busy = false;
                    enableControls(connected);
                    if (batch != Batch.NONE) {
                        if (batch == Batch.DISABLE) rememberRules();
                        syncToolbar();
                        if (errors.length() > 0) notice((batch == Batch.DISABLE ? "关闭" : "恢复") + "失败：" + errors);
                        else if (batch == Batch.DISABLE) notice("已关闭全部修改，倍速恢复 1×");
                        if (panel.getVisibility() == View.VISIBLE && page != 1) refreshPage();
                    }
                });
            } catch (IOException e) {
                failed(e);
            }
        });
    }

    private void showResult(int op, int value, int code, int result, Batch batch) {
        boolean numeric = (op >= SUN && op <= DIAMOND) || op == ROUND;
        if (code != 0 && numeric)
            amounts[resourceIndex(op)].setText(RESOURCES[resourceIndex(op)] + "  —");
        switch (code) {
            case 0:
                if (op <= toggles.length) {
                    toggles[op - 1].setChecked(result == 1);
                    if (batch != Batch.RESTORE && op != PAUSE && prefs.getBoolean("rememberRules", true)) {
                        int mask = prefs.getInt("rules", 0);
                        int bit = 1 << (op - 1);
                        prefs.edit().putInt("rules", result == 1 ? mask | bit : mask & ~bit).apply();
                    }
                    if (batch == Batch.NONE) {
                        syncToolbar();
                        if (op == 14) notice("重新进入选卡界面生效");
                    }
                } else if (numeric) {
                    amounts[resourceIndex(op)].setText(RESOURCES[resourceIndex(op)] + "  " + Integer.toUnsignedString(result));
                    if (value != READ && result != value) notice("回读与目标不同，当前为 " + result);
                } else if (op == SPEED) {
                    duration = result;
                    for (int i = 0; i < speeds.length; i++) highlight(speeds[i], result == DURATIONS[i]);
                    if (batch != Batch.RESTORE && value != READ) rememberSpeed();
                    if (batch == Batch.NONE) {
                        syncToolbar();
                        if (value != READ && result != value) notice("倍速与目标不同，请重新选择");
                    }
                } else if (op == KILL) notice("已处理 " + result + " 只僵尸");
                else if (op == CLEAR) notice("已请求清空植物");
                else if (op == WIN) notice("已请求过关结算");
                else if (op == RESTORE_CARS) notice("已请求补齐缺少的小推车");
                else if (op == START_CARS) notice("已请求启动全部小车");
                else if (op == LEVELS) notice(result == 0 ? "关卡进度已全部完成" : "已更新关卡进度，请重新进入选关界面");
                break;
            case 1:
                if (op == SUN) amounts[0].setText("阳光  未进关");
                if (value != READ) notice("请在关卡开始后操作");
                break;
            case 2: notice("读取失败，错误码 " + result); break;
            case 3: notice("写入失败，错误码 " + result); break;
            case 4: notice("游戏内容不匹配：" + Integer.toHexString(result)); break;
            case 5: notice("还原失败，请重启游戏，错误码 " + result); break;
            case 6: if ((op != SILVER && op != DIAMOND) || value != READ) notice("请先进入游戏并选择存档"); break;
            case 8:
                amounts[resourceIndex(ROUND)].setText("无尽轮数  非无尽关");
                if (value != READ) notice("请进入无尽模式后修改轮数");
                break;
            case 9: notice("上一个棋盘操作还在执行"); break;
            default: notice("未知响应 " + code);
        }
    }

    private void failed(IOException e) {
        if (worker.isShutdown()) return;
        Log.e("Sun321", "Sun connection failed", e);
        close(client);
        activity.runOnUiThread(() -> {
            connected = false;
            linked = false;
            connectionMessage = "辅助程序连接失败，请重启游戏";
            enableControls(false);
            toolbar.disconnected();
            notice(connectionMessage);
        });
    }

    private static void close(Closeable resource) {
        if (resource == null) return;
        try {
            resource.close();
        } catch (IOException e) {
            Log.w("Sun321", "Close failed", e);
        }
    }

    synchronized void destroy() {
        worker.shutdownNow();
        close(listener);
        close(client);
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
    }
}
