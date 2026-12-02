// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.util.TypedValue;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import androidx.core.widget.NestedScrollView;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textview.MaterialTextView;

/** A focusable preview lets a controller browse Canyon without taking input from the launcher. */
final class CanyonBrowser extends LinearLayout {
    private final SharedPreferences preferences;
    private final WaveRenderHost host;
    private final SurfaceView surface;
    private final NestedScrollView options;
    private final MaterialButton groupButton, presetButton;
    private int group, preset, pointer = -1;
    private float startX, startY;
    private boolean stickHeld;

    CanyonBrowser(MainActivity activity, Runnable back) {
        super(activity);
        setOrientation(VERTICAL);
        setBackgroundColor(MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurface, "Canyon"));
        preferences = WallpaperSettings.preferences(activity);
        WallpaperSettings settings = WallpaperSettings.read(preferences);
        group = settings.canyonGroup;
        preset = settings.canyonPreset;

        MaterialToolbar toolbar = new MaterialToolbar(activity);
        toolbar.setTitle(R.string.canyon_title);
        TypedValue arrow = new TypedValue();
        if (activity.getTheme().resolveAttribute(androidx.appcompat.R.attr.homeAsUpIndicator, arrow, true))
            toolbar.setNavigationIcon(arrow.resourceId);
        toolbar.setNavigationContentDescription(R.string.back_to_settings);
        toolbar.setNavigationOnClickListener(v -> back.run());
        addView(toolbar);
        Configuration window = getResources().getConfiguration();
        boolean sideBySide = window.orientation == Configuration.ORIENTATION_LANDSCAPE && window.screenWidthDp >= 600;
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(sideBySide ? HORIZONTAL : VERTICAL);
        addView(body, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

        host = new WaveRenderHost(activity, activity.getWindowManager().getDefaultDisplay(), WaveScene.Host.PREVIEW);
        host.previewCanyon(true);
        surface = new SurfaceView(activity);
        surface.getHolder().setFormat(PixelFormat.OPAQUE);
        surface.getHolder().addCallback(host);
        surface.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        surface.setOnTouchListener((view, event) -> swipe(event));
        body.addView(surface, sideBySide ? new LayoutParams(0, LayoutParams.MATCH_PARENT, 1)
                : new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout panel = new LinearLayout(activity);
        panel.setOrientation(VERTICAL);
        LinearLayout controls = new LinearLayout(activity);
        controls.setOrientation(sideBySide ? VERTICAL : HORIZONTAL);
        controls.setPadding(dp(16), dp(8), dp(16), 0);
        groupButton = choice(controls, R.string.canyon_group);
        presetButton = choice(controls, R.string.canyon_preset);
        groupButton.setOnClickListener(v -> new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.canyon_group)
                .setSingleChoiceItems(CanyonPresets.GROUP_NAMES, group, (dialog, index) -> {
                    if (index != group) select(index, 0);
                    dialog.dismiss();
                }).setNegativeButton(android.R.string.cancel, null).show());
        presetButton.setOnClickListener(v -> {
            String[] names = new String[CanyonPresets.count(group)];
            for (int i = 0; i < names.length; i++) names[i] = CanyonPresets.name(group, i);
            new MaterialAlertDialogBuilder(activity).setTitle(R.string.canyon_preset)
                    .setSingleChoiceItems(names, preset, (dialog, index) -> {
                        select(group, index);
                        dialog.dismiss();
                    }).setNegativeButton(android.R.string.cancel, null).show();
        });
        panel.addView(controls);
        activity.addPresetAudioHint(panel, true);
        addHint(panel, R.string.canyon_scene_saves, 0);
        addHint(panel, R.string.canyon_controls, 12);
        options = new NestedScrollView(activity) {
            @Override protected void onMeasure(int width, int height) {
                // In a stacked window the controls and preview share the available height.
                if (!sideBySide && MeasureSpec.getMode(height) == MeasureSpec.AT_MOST)
                    height = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(height) * 2 / 3, MeasureSpec.AT_MOST);
                super.onMeasure(width, height);
            }
        };
        options.addView(panel);
        int sideWidth = Math.min(300, window.screenWidthDp * 2 / 5);
        body.addView(options, sideBySide ? new LayoutParams(dp(sideWidth), LayoutParams.MATCH_PARENT)
                : new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        updateLabels();
    }

    private void addHint(LinearLayout panel, int message, int bottom) {
        MaterialTextView hint = new MaterialTextView(getContext());
        hint.setText(message);
        hint.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
        hint.setPadding(dp(20), dp(4), dp(20), dp(bottom));
        panel.addView(hint);
    }

    private int dp(int value) { return Math.round(getResources().getDisplayMetrics().density * value); }

    private MaterialButton choice(LinearLayout parent, int title) {
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(VERTICAL);
        column.setPadding(dp(4), 0, dp(4), 0);
        MaterialTextView label = new MaterialTextView(getContext());
        label.setText(title);
        label.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelMedium);
        column.addView(label);
        MaterialButton button = new MaterialButton(getContext(), null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setMinHeight(dp(48));
        button.setId(View.generateViewId());
        label.setLabelFor(button.getId());
        button.setIconResource(R.drawable.ic_expand_more);
        button.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_END);
        column.addView(button, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        parent.addView(column, parent.getOrientation() == VERTICAL ? new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                : new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        return button;
    }

    void setVisible(boolean visible) {
        stickHeld = false;
        pointer = -1;
        host.setVisible(visible);
    }

    void fadeInControls() {
        MainActivity.fadeIn(getChildAt(0));
        MainActivity.fadeIn(options);
    }

    void close() {
        surface.getHolder().removeCallback(host);
        host.close();
    }

    private void select(int nextGroup, int nextPreset) {
        group = nextGroup;
        preset = nextPreset;
        preferences.edit().putInt(WallpaperSettings.CANYON_GROUP, group)
                .putInt(WallpaperSettings.CANYON_PRESET, preset).apply();
        updateLabels();
    }

    private void updateLabels() {
        groupButton.setText(CanyonPresets.GROUP_NAMES[group]);
        presetButton.setText(CanyonPresets.name(group, preset));
    }

    private void move(float x, float y) {
        if (Math.abs(x) >= Math.abs(y)) {
            int count = CanyonPresets.count(group);
            select(group, (preset + (x > 0 ? 1 : -1) + count) % count);
        } else {
            // Either vertical direction chooses a new random group in the PS3 player.
            int nextGroup = CanyonPresets.otherGroup(group);
            select(nextGroup, CanyonPresets.randomIndex(nextGroup));
        }
    }

    private boolean swipe(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pointer = event.getPointerId(0);
                startX = event.getX(); startY = event.getY();
                return true;
            case MotionEvent.ACTION_UP:
                if (event.getPointerId(0) == pointer) {
                    float x = event.getX() - startX, y = event.getY() - startY;
                    float minimum = Math.max(dp(40), ViewConfiguration.get(getContext()).getScaledTouchSlop() * 2);
                    if (Math.max(Math.abs(x), Math.abs(y)) >= minimum) move(x, y);
                }
                pointer = -1;
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                pointer = -1;
                return true;
            default:
                return true;
        }
    }

    boolean stick(MotionEvent event) {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.getActionMasked() != MotionEvent.ACTION_MOVE)
            return false;
        for (int i = 0; i < event.getHistorySize(); i++)
            stick(event.getHistoricalAxisValue(MotionEvent.AXIS_Z, i), event.getHistoricalAxisValue(MotionEvent.AXIS_RZ, i));
        return stick(event.getAxisValue(MotionEvent.AXIS_Z), event.getAxisValue(MotionEvent.AXIS_RZ));
    }

    private boolean stick(float x, float y) {
        boolean wasHeld = stickHeld;
        float distance = Math.max(Math.abs(x), Math.abs(y));
        if (distance < .3f) stickHeld = false;
        else if (!stickHeld && distance > .6f) {
            stickHeld = true;
            move(x, y);
        }
        return wasHeld || stickHeld;
    }
}
