// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.animation.ValueAnimator;
import android.app.WallpaperManager;
import android.app.StatusBarManager;
import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.net.Uri;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ImageSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;
import androidx.transition.TransitionManager;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textview.MaterialTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.transition.MaterialFadeThrough;
import java.util.Calendar;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;
import rikka.shizuku.Shizuku;

public class MainActivity extends AppCompatActivity {
    private enum Page {
        OVERVIEW, APPEARANCE, MUSIC, ADVANCED_AUDIO, SCREEN_SAVER, MOTION, RENDERING,
        SETUP_WALLPAPER, SETUP_SCREEN_SAVER, WHATS_NEW
    }

    private static final String SETUP_PROGRESS = "setupProgress";
    private static final String APP_THEME = "appTheme";
    private static final String AUDIO_REQUESTED = "audioRequested";
    private static final String SETUP_DONE = "done";
    private static final String WALLPAPER_RETURNED = "wallpaperReturned";
    private static final PathInterpolator FADE_EASING = new PathInterpolator(0, 0, .2f, 1);

    private SharedPreferences preferences;
    private SharedPreferences appPreferences;
    private Map<String, ?> displayedPreferences;
    private Page entryPage, page;
    private FrameLayout pageHost;
    private boolean firstRunGuide, wallpaperReturned, resumed;
    private int displayedAppTheme, displayedSeasonalColour;
    private int overviewPosition, musicPosition, noticePosition = -1;
    private NestedScrollView scroll;
    private LinearLayout sceneOptions, musicOptions, advancedAudioOptions;
    private TextView visualizerDescription;
    private MusicPlayback presetPlayback;
    private View presetAudioHint;
    private boolean presetIncludesMedia;
    private CanyonBrowser canyonBrowser;
    private androidx.appcompat.app.AlertDialog colourDialog, selectorDialog;
    private boolean refreshAfterPicker;
    private boolean audioGrantedWhenBuilt;
    private int pendingShizukuRequest;
    private final Shizuku.OnRequestPermissionResultListener shizukuPermission = (request, result) -> {
        if (request != pendingShizukuRequest || pendingShizukuRequest == 0) return;
        pendingShizukuRequest = 0;
        if (result == PackageManager.PERMISSION_GRANTED) setShizukuAudio(true);
    };
    private final Shizuku.OnBinderReceivedListener shizukuStarted = () -> {
        if (pendingShizukuRequest != 0 && ShizukuPlayback.isAuthorized()) setShizukuAudio(true);
        else updateAdvancedAudioOptions();
    };
    private final Shizuku.OnBinderDeadListener shizukuStopped = () -> {
        pendingShizukuRequest = 0;
        updateAdvancedAudioOptions();
    };
    private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { goBack(); }
    };
    private final ActivityResultLauncher<Intent> setupPicker = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (page != Page.SETUP_WALLPAPER) return;
                // The picker can return after either applying the wallpaper or cancelling.
                wallpaperReturned = true;
                if (firstRunGuide) appPreferences.edit().putString(SETUP_PROGRESS, WALLPAPER_RETURNED).apply();
                showPage(page, scroll.getScrollY(), true);
            });
    private final ActivityResultLauncher<String> audioPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (page == Page.ADVANCED_AUDIO) updateAdvancedAudioOptions();
                else updateMusicOptions();
            });
    private final ActivityResultLauncher<String> roomPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                if (page != Page.MUSIC) return;
                updateMusicOptions();
                if (granted) {
                    openRoomVisualizer();
                } else {
                    Snackbar notice = Snackbar.make(pageHost, R.string.room_microphone_permission, Snackbar.LENGTH_LONG);
                    if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                        notice.setAction(R.string.music_audio_manage, view -> openAppSettings());
                    }
                    notice.show();
                }
            });

    @Override protected void attachBaseContext(Context base) {
        int mode = base.getSharedPreferences("app", MODE_PRIVATE)
                .getInt(APP_THEME, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        AppCompatDelegate.setDefaultNightMode(mode);
        super.attachBaseContext(base);
    }

    @Override public void onCreate(Bundle state) {
        DynamicColors.applyToActivityIfAvailable(this);
        super.onCreate(state);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        boolean light = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                != Configuration.UI_MODE_NIGHT_YES;
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView()).setAppearanceLightStatusBars(light);
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView()).setAppearanceLightNavigationBars(light);
        pageHost = new FrameLayout(this);
        pageHost.setBackgroundColor(colour(com.google.android.material.R.attr.colorSurface));
        setContentView(pageHost);
        preferences = WallpaperSettings.preferences(this);
        presetPlayback = new MusicPlayback(this, new android.os.Handler(getMainLooper()), this::updatePresetAudioHint);
        appPreferences = getSharedPreferences("app", MODE_PRIVATE);
        String entry = entryName();
        entryPage = "ScreenSaverOptions".equals(entry) ? Page.SCREEN_SAVER : Page.OVERVIEW;
        getOnBackPressedDispatcher().addCallback(this, back);
        if (state == null) {
            String progress = appPreferences.getString(SETUP_PROGRESS, "");
            boolean systemEntry = !"MainActivity".equals(entry);
            boolean freshInstall = isNewInstall();
            firstRunGuide = !systemEntry && (progress.equals(WALLPAPER_RETURNED)
                    || progress.equals(Page.SETUP_SCREEN_SAVER.name())
                    || (progress.isEmpty() && preferences.getAll().isEmpty() && freshInstall));
            wallpaperReturned = progress.equals(WALLPAPER_RETURNED)
                    || progress.equals(Page.SETUP_SCREEN_SAVER.name());
            Page firstPage = entryPage;
            if (UpgradeNotice.onLaunch(appPreferences, freshInstall, !systemEntry, firstRunGuide)) {
                firstPage = Page.WHATS_NEW;
            } else if (firstRunGuide) {
                firstPage = progress.equals(Page.SETUP_SCREEN_SAVER.name()) ? Page.SETUP_SCREEN_SAVER : Page.SETUP_WALLPAPER;
            }
            showPage(firstPage, 0);
        } else {
            firstRunGuide = state.getBoolean("firstRunGuide");
            wallpaperReturned = state.getBoolean("wallpaperReturned");
            overviewPosition = state.getInt("overviewPosition");
            musicPosition = state.getInt("musicPosition");
            noticePosition = state.getInt("noticePosition", -1);
            showPage(Page.valueOf(state.getString("page", entryPage.name())), state.getInt("scrollPosition"));
        }
        if (state != null && state.getBoolean("canyonBrowser")) {
            openCanyon(false);
            musicPosition = state.getInt("scrollPosition");
        }
        if (Build.VERSION.SDK_INT >= 29) {
            if (state != null) pendingShizukuRequest = state.getInt("pendingShizukuRequest");
            Shizuku.addRequestPermissionResultListener(shizukuPermission);
            Shizuku.addBinderReceivedListener(shizukuStarted);
            Shizuku.addBinderDeadListener(shizukuStopped);
        }
    }

    private String entryName() {
        ComponentName component = getIntent().getComponent();
        String name = component == null ? getClass().getName() : component.getClassName();
        return name.substring(name.lastIndexOf('.') + 1);
    }

    private boolean isNewInstall() {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            return info.firstInstallTime == info.lastUpdateTime;
        } catch (PackageManager.NameNotFoundException unavailable) {
            return false;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        watchPresetPlayback();
        if (pendingShizukuRequest != 0 && ShizukuPlayback.isAuthorized()) setShizukuAudio(true);
        if (canyonBrowser != null) {
            canyonBrowser.setVisible(true);
            return;
        }
        refreshSettings();
    }

    private SharedPreferences.Editor editSettings() {
        // A row changed in place. Full screen or another picker can restore the
        // original value before resume, making the old page snapshot misleading.
        displayedPreferences = null;
        return preferences.edit();
    }

    private void refreshSettings() {
        // A picker writes back to its original row. Keep that row attached until dismissal.
        refreshAfterPicker = selectorDialog != null || colourDialog != null;
        if (refreshAfterPicker) return;
        // The system preview can open another settings screen above this one.
        boolean themeChanged = (page == Page.APPEARANCE || page == Page.SETUP_WALLPAPER)
                && displayedAppTheme != AppCompatDelegate.getDefaultNightMode();
        boolean seasonChanged = page == Page.APPEARANCE
                && displayedSeasonalColour != MonthlyPalette.seed(0, Calendar.getInstance());
        if (themeChanged || seasonChanged || displayedPreferences == null
                || !preferences.getAll().equals(displayedPreferences)) {
            showPage(page, scroll.getScrollY());
        } else if (page == Page.ADVANCED_AUDIO) {
            updateAdvancedAudioOptions();
        } else if (page == Page.MUSIC && audioGrantedWhenBuilt != hasAudioPermission()) {
            updateMusicOptions();
        }
    }

    @Override protected void onPause() {
        resumed = false;
        presetPlayback.setListening(false);
        if (canyonBrowser != null) canyonBrowser.setVisible(false);
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("page", page.name());
        state.putBoolean("firstRunGuide", firstRunGuide);
        state.putBoolean("wallpaperReturned", wallpaperReturned);
        state.putInt("overviewPosition", overviewPosition);
        state.putInt("musicPosition", musicPosition);
        state.putInt("noticePosition", noticePosition);
        state.putInt("scrollPosition", canyonBrowser == null ? scroll.getScrollY() : musicPosition);
        state.putBoolean("canyonBrowser", canyonBrowser != null);
        state.putInt("pendingShizukuRequest", pendingShizukuRequest);
    }

    @Override protected void onDestroy() {
        if (selectorDialog != null) selectorDialog.dismiss();
        if (colourDialog != null) colourDialog.dismiss();
        if (Build.VERSION.SDK_INT >= 29) {
            Shizuku.removeRequestPermissionResultListener(shizukuPermission);
            Shizuku.removeBinderReceivedListener(shizukuStarted);
            Shizuku.removeBinderDeadListener(shizukuStopped);
        }
        if (canyonBrowser != null) canyonBrowser.close();
        super.onDestroy();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        return (canyonBrowser != null && canyonBrowser.key(event)) || super.dispatchKeyEvent(event);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (canyonBrowser != null && canyonBrowser.stick(event)) return true;
        return super.dispatchGenericMotionEvent(event);
    }

    private void showPage(Page destination, int position) {
        showPage(destination, position, page != destination);
    }

    private void showPage(Page destination, int position, boolean animate) {
        page = destination;
        if (page != Page.MUSIC) {
            presetAudioHint = null;
            watchPresetPlayback();
        }
        sceneOptions = null;
        musicOptions = null;
        advancedAudioOptions = null;
        visualizerDescription = null;
        displayedPreferences = preferences.getAll();

        LinearLayout root = column();
        root.setBackgroundColor(colour(com.google.android.material.R.attr.colorSurface));
        MaterialToolbar toolbar = new MaterialToolbar(this);
        toolbar.setTitle(pageTitle(destination));
        toolbar.setTitleTextAppearance(this, com.google.android.material.R.style.TextAppearance_Material3_TitleLarge);
        if (destination != Page.OVERVIEW && !(firstRunGuide && destination == Page.SETUP_WALLPAPER)) {
            TypedValue arrow = new TypedValue();
            if (getTheme().resolveAttribute(androidx.appcompat.R.attr.homeAsUpIndicator, arrow, true))
                toolbar.setNavigationIcon(arrow.resourceId);
            toolbar.setNavigationContentDescription(R.string.navigate_back);
            toolbar.setNavigationOnClickListener(view -> goBack());
        }
        back.setEnabled(destination != entryPage && !(firstRunGuide && destination == Page.SETUP_WALLPAPER));
        root.addView(toolbar, fullWidth());

        LinearLayout content = new LinearLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(dp(640), MeasureSpec.getSize(width)),
                        MeasureSpec.getMode(width)), height);
            }
        };
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(12), dp(20), dp(24));
        WallpaperSettings settings = WallpaperSettings.read(preferences);
        switch (destination) {
            case OVERVIEW -> overview(content);
            case APPEARANCE -> appearance(group(content), settings);
            case MUSIC -> {
                music(content, settings);
                visualizerGestures(content);
                visualizerTileShortcut(content);
            }
            case ADVANCED_AUDIO -> {
                advancedAudioOptions = group(content);
                updateAdvancedAudioOptions();
            }
            case SCREEN_SAVER -> screensaver(content, settings);
            case MOTION -> motion(content, settings);
            case RENDERING -> rendering(content, settings);
            case SETUP_WALLPAPER, SETUP_SCREEN_SAVER -> setup(content);
            case WHATS_NEW -> whatsNew(content);
        }

        FrameLayout holder = new FrameLayout(this);
        holder.addView(content, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        NestedScrollView viewport = new NestedScrollView(this);
        viewport.setFillViewport(true);
        viewport.addView(holder);
        viewport.setId(R.id.settings_scroll);
        scroll = viewport;
        root.addView(viewport, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        installPage(root, animate);
        if (position > 0) viewport.post(() -> viewport.scrollTo(0, position));
    }

    private int pageTitle(Page destination) {
        return switch (destination) {
            case OVERVIEW -> R.string.app_name;
            case APPEARANCE -> R.string.appearance;
            case MUSIC -> R.string.music_playback;
            case ADVANCED_AUDIO -> R.string.music_advanced_audio;
            case SCREEN_SAVER -> R.string.screensaver;
            case MOTION -> R.string.motion;
            case RENDERING -> R.string.rendering;
            case SETUP_WALLPAPER, SETUP_SCREEN_SAVER -> R.string.setup_title;
            case WHATS_NEW -> R.string.whats_new;
        };
    }

    private void goBack() {
        if (canyonBrowser != null) {
            closeCanyon();
        } else if (page == Page.SETUP_SCREEN_SAVER) {
            if (firstRunGuide) appPreferences.edit().putString(SETUP_PROGRESS, WALLPAPER_RETURNED).apply();
            showPage(Page.SETUP_WALLPAPER, 0);
        } else if (page == Page.ADVANCED_AUDIO) {
            showPage(Page.MUSIC, musicPosition);
        } else if (page == Page.MUSIC && noticePosition >= 0) {
            int position = noticePosition;
            noticePosition = -1;
            showPage(Page.WHATS_NEW, position);
        } else if (page == entryPage) {
            finish();
        } else {
            showPage(entryPage, overviewPosition);
        }
    }

    private void setup(LinearLayout content) {
        boolean wallpaper = page == Page.SETUP_WALLPAPER;
        TextView heading = text(content, wallpaper ? R.string.setup_wallpaper : R.string.setup_screen_saver,
                com.google.android.material.R.style.TextAppearance_Material3_HeadlineMedium, 10);
        ViewCompat.setAccessibilityHeading(heading, true);
        text(content, wallpaper ? R.string.setup_wallpaper_help : R.string.setup_screen_saver_help,
                com.google.android.material.R.style.TextAppearance_Material3_BodyLarge, 24);
        if (wallpaper) {
            if (wallpaperReturned) {
                action(content, R.string.setup_continue, 0, this::continueSetup);
                action(content, R.string.setup_preview_again,
                        com.google.android.material.R.attr.materialButtonOutlinedStyle, this::preview);
            } else {
                wallpaperPreview(content);
            }
            action(content, wallpaperReturned ? R.string.setup_done : R.string.setup_skip,
                    androidx.appcompat.R.attr.borderlessButtonStyle, this::finishSetup);
            appTheme(group(content));
            TextView canyon = text(content, R.string.setup_canyon,
                    com.google.android.material.R.style.TextAppearance_Material3_TitleMedium, 8);
            canyon.setPadding(0, dp(20), 0, dp(8));
            ViewCompat.setAccessibilityHeading(canyon, true);
            text(content, R.string.setup_canyon_help,
                    com.google.android.material.R.style.TextAppearance_Material3_BodyMedium, 10);
            visualizerGestures(content);
            visualizerTileShortcut(content);
            if (Build.VERSION.SDK_INT >= 29) helper(content, R.string.setup_shizuku_help);
        } else {
            screenSaverShortcut(content, 0);
            action(content, R.string.setup_done,
                    androidx.appcompat.R.attr.borderlessButtonStyle, this::finishSetup);
        }
    }

    private void whatsNew(LinearLayout content) {
        int body = com.google.android.material.R.style.TextAppearance_Material3_BodyLarge;
        if (Build.VERSION.SDK_INT >= 31)
            text(setting(section(content, R.string.appearance)), R.string.update_system_colours, body, 0);
        text(setting(section(content, R.string.fullscreen_visualizer)), R.string.update_controllers, body, 0);
        action(content, R.string.open_music_settings, androidx.appcompat.R.attr.borderlessButtonStyle, () -> {
            noticePosition = scroll.getScrollY();
            showPage(Page.MUSIC, 0);
        });
        action(content, R.string.setup_done, 0, () -> showPage(entryPage, 0));
    }

    private void continueSetup() {
        if (firstRunGuide) appPreferences.edit().putString(SETUP_PROGRESS, Page.SETUP_SCREEN_SAVER.name()).apply();
        showPage(Page.SETUP_SCREEN_SAVER, 0);
    }

    private void finishSetup() {
        appPreferences.edit().putString(SETUP_PROGRESS, SETUP_DONE).apply();
        firstRunGuide = false;
        showPage(Page.OVERVIEW, overviewPosition);
    }

    private void overview(LinearLayout content) {
        wallpaperPreview(content);
        LinearLayout settings = section(content, R.string.settings_heading);
        link(settings, R.string.appearance, R.string.overview_appearance, Page.APPEARANCE);
        link(settings, R.string.music_playback, R.string.overview_music, Page.MUSIC);
        link(settings, R.string.screensaver, R.string.overview_screen_saver, Page.SCREEN_SAVER);
        link(settings, R.string.motion, R.string.overview_motion, Page.MOTION);
        link(settings, R.string.rendering, R.string.overview_rendering, Page.RENDERING);
        action(content, R.string.setup_guide, androidx.appcompat.R.attr.borderlessButtonStyle, () -> {
            overviewPosition = scroll.getScrollY();
            firstRunGuide = wallpaperReturned = false;
            showPage(Page.SETUP_WALLPAPER, 0);
        });
    }

    private void wallpaperPreview(LinearLayout parent) {
        LinearLayout panel = group(parent);
        panel.setPadding(0, 0, 0, 0);
        ImageView waves = new ImageView(this);
        waves.setImageResource(R.drawable.waves_preview);
        waves.setScaleType(ImageView.ScaleType.CENTER_CROP);
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        panel.addView(waves, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(landscape ? 66 : 88)));
        TextView label = text(panel, R.string.preview, com.google.android.material.R.style.TextAppearance_Material3_TitleSmall, 0);
        label.setPaddingRelative(dp(16), dp(12), dp(16), dp(12));
        label.setTextColor(colour(androidx.appcompat.R.attr.colorPrimary));
        label.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_chevron_end, 0);
        label.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(label.getCurrentTextColor()));
        makeButton(panel);
        panel.setContentDescription(getString(R.string.preview));
        panel.setOnClickListener(v -> preview());
    }

    private void link(LinearLayout parent, int title, int description, Page destination) {
        link(parent, title, description, () -> {
            if (destination == Page.ADVANCED_AUDIO) musicPosition = scroll.getScrollY();
            else overviewPosition = scroll.getScrollY();
            showPage(destination, 0);
        });
    }

    private View link(LinearLayout parent, int title, int description, Runnable open) {
        LinearLayout row = setting(parent);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout words = column();
        text(words, title, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge, 0);
        helper(words, description);
        row.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        ImageView arrow = new ImageView(this);
        arrow.setImageResource(R.drawable.ic_chevron_end);
        arrow.setColorFilter(colour(com.google.android.material.R.attr.colorOnSurfaceVariant));
        LinearLayout.LayoutParams icon = new LinearLayout.LayoutParams(dp(24), dp(24));
        icon.setMarginStart(dp(12));
        row.addView(arrow, icon);
        describeSelector(row, title, 0, getString(description));
        makeButton(row);
        row.setOnClickListener(view -> open.run());
        return row;
    }

    private MaterialButton action(LinearLayout parent, int title, int style, Runnable click) {
        MaterialButton button = style == 0 ? new MaterialButton(this) : new MaterialButton(this, null, style);
        button.setText(title);
        button.setMinHeight(dp(56));
        button.setOnClickListener(view -> click.run());
        parent.addView(button, fullWidth());
        return button;
    }

    private void appearance(LinearLayout parent, WallpaperSettings settings) {
        appTheme(parent);
        colourSettings(parent, settings);
        selector(parent, R.string.time_of_day, R.string.time_help, WallpaperSettings.TIME_MODE,
                settings.timeMode, R.array.time_modes, new int[]{0, 1, 2});
        slider(parent, R.string.brightness, 0, WallpaperSettings.BRIGHTNESS, settings.brightnessPercent, 25, 100);
        slider(parent, R.string.wave_position, R.string.wave_position_help,
                WallpaperSettings.WAVE_POSITION, settings.wavePositionPercent, 20, 80);
    }

    private void appTheme(LinearLayout parent) {
        int[] modes = {AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.MODE_NIGHT_NO,
                AppCompatDelegate.MODE_NIGHT_YES};
        displayedAppTheme = AppCompatDelegate.getDefaultNightMode();
        selector(parent, R.string.app_theme, 0, displayedAppTheme, R.array.app_themes,
                modes, mode -> {
                    displayedAppTheme = mode;
                    appPreferences.edit().putInt(APP_THEME, mode).apply();
                    AppCompatDelegate.setDefaultNightMode(mode);
                });
    }

    private void music(LinearLayout content, WallpaperSettings settings) {
        LinearLayout scene = group(content);
        LinearLayout choice = selector(scene, R.string.music_visualizer, 0, settings.musicVisualizer,
                R.array.music_visualizers, WallpaperSettings.MUSIC_MODES, mode -> {
                    editSettings().putInt(WallpaperSettings.MUSIC_VISUALIZER, mode).apply();
                    updateMusicOptions();
                });
        visualizerDescription = text(choice, 0, com.google.android.material.R.style.TextAppearance_Material3_BodySmall, 0);
        visualizerDescription.setPadding(0, dp(6), 0, 0);
        visualizerDescription.setTextColor(colour(com.google.android.material.R.attr.colorOnSurfaceVariant));
        visualizerDescription.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        sceneOptions = column();
        scene.addView(sceneOptions, fullWidth());
        musicOptions = column();
        musicOptions.setPadding(0, dp(18), 0, 0);
        content.addView(musicOptions, fullWidth());
        updateMusicOptions();
    }

    private void visualizerGestures(LinearLayout content) {
        LinearLayout guide = setting(section(content, R.string.visualizer_gestures));
        TextView where = text(guide, R.string.visualizer_gestures_where,
                com.google.android.material.R.style.TextAppearance_Material3_BodyMedium, 8);
        where.setTextColor(colour(com.google.android.material.R.attr.colorOnSurfaceVariant));
        TableLayout gestures = new TableLayout(this);
        gestures.setColumnStretchable(1, true);
        gestures.setColumnShrinkable(1, true);
        guide.addView(gestures, fullWidth());
        gesture(gestures, R.string.one_finger, R.string.visualizer_gesture_one);
        gesture(gestures, R.string.two_fingers, R.string.visualizer_gesture_two);
        gesture(gestures, R.string.three_fingers, R.string.visualizer_gesture_three);
    }

    private void gesture(TableLayout table, int fingers, int effect) {
        TableRow row = new TableRow(this);
        row.setPadding(0, dp(5), 0, dp(5));
        ViewCompat.setScreenReaderFocusable(row, true);
        MaterialTextView label = new MaterialTextView(this);
        label.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge);
        label.setText(fingers);
        label.setPaddingRelative(0, 0, dp(14), 0);
        row.addView(label);
        MaterialTextView description = new MaterialTextView(this);
        description.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        description.setText(effect);
        row.addView(description);
        table.addView(row);
    }

    private void visualizerTileShortcut(LinearLayout content) {
        LinearLayout fullscreen = setting(section(content, R.string.fullscreen_visualizer));
        text(fullscreen, R.string.visualizer_tile_help, com.google.android.material.R.style.TextAppearance_Material3_BodyMedium, 8);
        action(fullscreen, R.string.open_full_screen, 0, () -> startActivity(new Intent(this, VisualizerActivity.class)));
        if (Build.VERSION.SDK_INT >= 33 && getSystemService(StatusBarManager.class) != null) {
            action(fullscreen, R.string.add_visualizer_tile, com.google.android.material.R.attr.materialButtonOutlinedStyle,
                    () -> getSystemService(StatusBarManager.class).requestAddTileService(
                            new ComponentName(this, VisualizerTileService.class), getString(R.string.music_visualizer),
                            Icon.createWithResource(this, R.drawable.ic_visualizer_tile), getMainExecutor(), result -> {
                                if (isFinishing() || isDestroyed() || result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED) return;
                                boolean added = result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED
                                        || result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED;
                                Snackbar.make(pageHost, added ? R.string.visualizer_tile_added : R.string.visualizer_tile_manual,
                                        Snackbar.LENGTH_LONG).show();
                            }));
        } else {
            helper(fullscreen, R.string.visualizer_tile_manual);
        }
        helper(fullscreen, R.string.controller_help);
        helper(fullscreen, R.string.controller_motion_help);
    }

    private void screensaver(LinearLayout content, WallpaperSettings settings) {
        text(content, R.string.setup_screen_saver_help,
                com.google.android.material.R.style.TextAppearance_Material3_BodyLarge, 10);
        screenSaverShortcut(content, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        LinearLayout dimming = section(content, R.string.screensaver_dimming);
        slider(dimming, R.string.screensaver_background, 0,
                WallpaperSettings.SCREENSAVER_BACKGROUND, settings.screensaverBackgroundPercent, 0, 100);
        slider(dimming, R.string.screensaver_waves, 0,
                WallpaperSettings.SCREENSAVER_WAVE, settings.screensaverWavePercent, 0, 100);
        slider(dimming, R.string.screensaver_sparkles, R.string.screensaver_sparkles_help,
                WallpaperSettings.SCREENSAVER_SPARKLE, settings.screensaverSparklePercent, 0, 100);
    }

    private void screenSaverShortcut(LinearLayout content, int style) {
        TextView unavailable = new MaterialTextView(this);
        unavailable.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium);
        unavailable.setText(R.string.screensaver_unavailable);
        unavailable.setTextColor(colour(com.google.android.material.R.attr.colorOnSurfaceVariant));
        unavailable.setVisibility(View.GONE);
        unavailable.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        action(content, R.string.screensaver_settings, style, () -> {
            try {
                // Keep Settings out of this task so its Customise button can return here.
                startActivity(new Intent(Settings.ACTION_DREAM_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException | SecurityException missing) {
                unavailable.setVisibility(View.VISIBLE);
            }
        });
        content.addView(unavailable, fullWidth());
    }

    private void motion(LinearLayout content, WallpaperSettings settings) {
        LinearLayout swiping = section(content, R.string.home_screen_swipes);
        LinearLayout panOptions = column();
        toggle(swiping, R.string.pan_enabled, R.string.pan_help, WallpaperSettings.PAN_ENABLED, settings.panEnabled, panOptions);
        slider(panOptions, R.string.pan_distance, R.string.pan_distance_help,
                WallpaperSettings.PAN_DISTANCE, settings.panDistancePercent, 0, 100);
        swiping.addView(panOptions, fullWidth());
        slider(swiping, R.string.swipe_motion, R.string.swipe_help,
                WallpaperSettings.SCROLL_STRENGTH, settings.scrollStrengthPercent, 0, 100);
        toggle(swiping, R.string.navigation_particles, R.string.navigation_particles_help,
                WallpaperSettings.NAVIGATION_PARTICLES, settings.navigationParticles);

        LinearLayout movement = section(content, R.string.moving_the_phone);
        LinearLayout phoneOptions = column();
        toggle(movement, R.string.phone_motion, R.string.phone_motion_help,
                WallpaperSettings.PHONE_MOTION, settings.phoneMotion, phoneOptions);
        toggle(phoneOptions, R.string.extra_wave_motion, R.string.extra_wave_motion_help,
                WallpaperSettings.EXTRA_WAVE_MOTION, settings.extraWaveMotion);
        slider(phoneOptions, R.string.motion_strength, 0,
                WallpaperSettings.MOTION_STRENGTH, settings.motionStrengthPercent, 0, 100);
        movement.addView(phoneOptions, fullWidth());
        slider(section(content, R.string.wave_motion), R.string.wave_speed, 0,
                WallpaperSettings.WAVE_SPEED, settings.waveSpeedPercent, 25, 200);
    }

    private void rendering(LinearLayout content, WallpaperSettings settings) {
        LinearLayout display = section(content, R.string.display_quality);
        selector(display, R.string.frame_rate, R.string.frame_rate_help,
                WallpaperSettings.FPS, settings.fps, R.array.frame_rates, new int[]{30, 60, 120});
        selector(display, R.string.render_resolution, R.string.resolution_help,
                WallpaperSettings.RESOLUTION, settings.resolutionPercent, R.array.resolutions, new int[]{50, 75, 100});
        if (WaveRenderHost.supportsHdr10(getWindowManager().getDefaultDisplay())) {
            selector(display, R.string.hdr, R.string.hdr_help, WallpaperSettings.HDR, settings.hdrMode,
                    R.array.hdr_modes, new int[]{WallpaperSettings.HDR_OFF, WallpaperSettings.HDR_VISUALIZERS,
                            WallpaperSettings.HDR_ALWAYS});
        }
        LinearLayout waves = section(content, R.string.wave_quality);
        selector(waves, R.string.wave_mesh, R.string.mesh_help,
                WallpaperSettings.MESH, settings.mesh, R.array.mesh_sizes, new int[]{64, 128});
        selector(waves, R.string.sparkles, R.string.sparkles_help,
                WallpaperSettings.PARTICLES, settings.particleCount, R.array.particle_counts, WallpaperSettings.PARTICLE_COUNTS);
        toggle(waves, R.string.fxaa, R.string.fxaa_help, WallpaperSettings.FXAA, settings.fxaa);
    }

    private void installPage(View root, boolean animate) {
        ViewCompat.setAccessibilityPaneTitle(root, getString(root instanceof CanyonBrowser ? R.string.canyon_title : pageTitle(page)));
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        TransitionManager.endTransitions(pageHost);
        View previous = pageHost.getChildAt(0);
        boolean motion = animate && previous != null && pageHost.isLaidOut() && ValueAnimator.areAnimatorsEnabled();
        // The Canyon preview has its own surface. Animate its controls without snapshotting the scene.
        boolean surfaceChange = previous instanceof CanyonBrowser || root instanceof CanyonBrowser;
        if (motion && !surfaceChange) {
            MaterialFadeThrough transition = new MaterialFadeThrough();
            transition.setSecondaryAnimatorProvider(null);
            transition.addTarget(previous);
            transition.addTarget(root);
            transition.setDuration(180);
            TransitionManager.beginDelayedTransition(pageHost, transition);
        }
        pageHost.removeAllViews();
        pageHost.addView(root, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        ViewCompat.requestApplyInsets(root);
        if (motion && surfaceChange) {
            if (root instanceof CanyonBrowser browser) browser.fadeInControls();
            else fadeIn(root);
        }
    }

    static void fadeIn(View view) {
        view.setAlpha(0);
        view.animate().alpha(1).setDuration(180)
                .setInterpolator(FADE_EASING).start();
    }

    private boolean hasAudioPermission() {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void openRoomVisualizer() {
        if (getSystemService(PowerManager.class).isPowerSaveMode()) {
            Snackbar.make(pageHost, R.string.fullscreen_battery_saver, Snackbar.LENGTH_LONG).show();
        } else if (hasAudioPermission()) {
            Intent room = new Intent(this, RoomVisualizerActivity.class);
            if (canyonBrowser != null) room.putExtra(RoomVisualizerActivity.FROM_CANYON_BROWSER, true);
            startActivity(room);
        } else {
            appPreferences.edit().putBoolean(AUDIO_REQUESTED, true).apply();
            roomPermission.launch(Manifest.permission.RECORD_AUDIO);
        }
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        } catch (ActivityNotFoundException | SecurityException missing) {
            Snackbar.make(pageHost, R.string.canyon_app_settings_unavailable, Snackbar.LENGTH_LONG).show();
        }
    }

    private void updateMusicOptions() {
        if (musicOptions == null || canyonBrowser != null) return;
        sceneOptions.removeAllViews();
        musicOptions.removeAllViews();
        WallpaperSettings settings = WallpaperSettings.read(preferences);
        audioGrantedWhenBuilt = hasAudioPermission();
        int description = switch (settings.musicVisualizer) {
            case WallpaperSettings.MUSIC_WAVE -> R.string.music_wave_help;
            case WallpaperSettings.MUSIC_CANYON -> R.string.music_canyon_help;
            case WallpaperSettings.MUSIC_GAIA -> R.string.music_gaia_help;
            case WallpaperSettings.MUSIC_FILAMENTS -> R.string.music_filaments_help;
            case WallpaperSettings.MUSIC_FIBRE -> R.string.music_fibre_help;
            case WallpaperSettings.MUSIC_ALIEN_CONTACT -> R.string.music_alien_help;
            case WallpaperSettings.MUSIC_ALLSEEING -> R.string.music_allseeing_help;
            case WallpaperSettings.MUSIC_CONSCIOUS_THOUGHT -> R.string.music_conscious_help;
            case WallpaperSettings.MUSIC_MODULAR -> R.string.music_modular_help;
            case WallpaperSettings.MUSIC_ODYSSEY -> R.string.music_odyssey_help;
            default -> R.string.music_off_help;
        };
        visualizerDescription.setText(description);
        int mode = settings.musicVisualizer;
        String family = getResources().getStringArray(R.array.music_visualizers)[mode];
        describeSelector((View) visualizerDescription.getParent(), R.string.music_visualizer, description, family);
        boolean reactive = WallpaperSettings.usesSpectrum(mode);
        int variants = WallpaperSettings.variantCount(mode);
        if (variants > 0) {
            String[] labels = new String[variants];
            int[] values = new int[variants];
            for (int i = 0; i < variants; i++) {
                labels[i] = getString(R.string.music_variant_name, family, i + 1);
                values[i] = i;
            }
            selector(sceneOptions, R.string.music_variant, 0, settings.musicVariant(mode), labels, values,
                    index -> editSettings().putInt(WallpaperSettings.variantKey(mode), index).apply());
        }
        boolean canyon = settings.musicVisualizer == WallpaperSettings.MUSIC_CANYON;
        if (canyon) action(setting(sceneOptions), R.string.canyon_browser,
                com.google.android.material.R.attr.materialButtonOutlinedStyle, () -> openCanyon(true));
        if (reactive) addPresetAudioHint(sceneOptions, false);
        else {
            presetAudioHint = null;
            watchPresetPlayback();
        }
        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_MICROPHONE)) {
            int help = reactive ? R.string.room_visualizer_help : R.string.room_canyon_help;
            link(sceneOptions, R.string.room_visualizer, help, this::openRoomVisualizer).setId(R.id.room_visualizer);
        }
        if (reactive || Build.VERSION.SDK_INT >= 29) {
            LinearLayout playback = section(musicOptions, R.string.device_playback);
            if (reactive) {
                addAudioPermission(setting(playback), audioGrantedWhenBuilt);
                slider(playback, R.string.music_audio_response_boost, R.string.music_audio_response_boost_help,
                        WallpaperSettings.AUDIO_RESPONSE_BOOST, settings.audioResponseBoost, 0,
                        WallpaperSettings.MAX_AUDIO_RESPONSE_BOOST, R.string.decibel_label, R.string.decibel_value);
            }
            if (Build.VERSION.SDK_INT >= 29)
                link(playback, R.string.music_advanced_audio, R.string.music_advanced_audio_help, Page.ADVANCED_AUDIO);
        }
        if (!canyon) return;
        LinearLayout terrain = section(musicOptions, R.string.canyon_title);
        toggle(terrain, R.string.canyon_smooth_terrain, R.string.canyon_smooth_terrain_help,
                WallpaperSettings.CANYON_SMOOTH_TERRAIN, settings.canyonSmoothTerrain);
        selector(terrain, R.string.canyon_focus, R.string.canyon_focus_help,
                WallpaperSettings.CANYON_FOCUS_SAMPLES, settings.canyonFocusSamples,
                R.array.canyon_focus_samples, new int[]{1, 4, 12});
    }

    void addPresetAudioHint(LinearLayout parent, boolean inCanyonBrowser) {
        LinearLayout hint = column();
        hint.setId(R.id.preset_audio_hint);
        hint.setPadding(dp(20), 0, dp(20), 0);
        helper(hint, inCanyonBrowser ? R.string.canyon_audio_hint : R.string.preset_audio_hint);
        if (inCanyonBrowser && getPackageManager().hasSystemFeature(PackageManager.FEATURE_MICROPHONE)) {
            MaterialButton mic = new MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle);
            mic.setId(R.id.room_visualizer);
            mic.setText(R.string.try_room_mic);
            mic.setMinHeight(dp(48));
            mic.setOnClickListener(v -> openRoomVisualizer());
            hint.addView(mic, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        hint.setVisibility(View.GONE);
        parent.addView(hint, fullWidth());
        presetAudioHint = hint;
        watchPresetPlayback();
    }

    private void watchPresetPlayback() {
        boolean watch = resumed && presetAudioHint != null;
        if (watch) presetIncludesMedia = WallpaperSettings.read(preferences).shizukuAudio;
        presetPlayback.setListening(watch);
        if (watch) updatePresetAudioHint();
    }

    private void updatePresetAudioHint() {
        if (presetAudioHint == null) return;
        presetAudioHint.setVisibility(presetPlayback.isPlaying(presetIncludesMedia) ? View.GONE : View.VISIBLE);
    }

    private void addAudioPermission(LinearLayout row, boolean granted) {
        helper(row, granted ? R.string.music_audio_granted : R.string.music_audio_denied);
        helper(row, R.string.music_audio_help);
        boolean useSettings = granted || (appPreferences.getBoolean(AUDIO_REQUESTED, false)
                && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO));
        action(row, useSettings ? R.string.music_audio_manage : R.string.music_audio_allow,
                androidx.appcompat.R.attr.borderlessButtonStyle, () -> {
                    if (useSettings) openAppSettings();
                    else {
                        appPreferences.edit().putBoolean(AUDIO_REQUESTED, true).apply();
                        audioPermission.launch(Manifest.permission.RECORD_AUDIO);
                    }
                });
    }

    private void updateAdvancedAudioOptions() {
        if (advancedAudioOptions == null) return;
        advancedAudioOptions.removeAllViews();
        boolean granted = hasAudioPermission();
        if (!granted) addAudioPermission(setting(advancedAudioOptions), false);
        addShizukuControls(WallpaperSettings.read(preferences).shizukuAudio, granted);
    }

    private void addShizukuControls(boolean enabled, boolean granted) {
        LinearLayout controls = setting(advancedAudioOptions);
        boolean available = ShizukuPlayback.isAvailable();
        boolean authorized = enabled && available && ShizukuPlayback.isAuthorized();
        if (!enabled) helper(controls, R.string.music_shizuku_help);
        else if (authorized) helper(controls, R.string.music_shizuku_on);
        else helper(controls, available ? R.string.music_shizuku_needs_approval : R.string.music_shizuku_unavailable);
        if (!enabled || (available && !authorized)) {
            action(controls, enabled ? R.string.music_shizuku_approve : R.string.music_shizuku_enable,
                    androidx.appcompat.R.attr.borderlessButtonStyle, this::enableShizukuAudio).setEnabled(granted);
        }
        if (enabled) {
            action(controls, R.string.music_shizuku_disable,
                    androidx.appcompat.R.attr.borderlessButtonStyle, () -> setShizukuAudio(false));
        }
    }

    private void enableShizukuAudio() {
        if (!ShizukuPlayback.isAvailable()) {
            Snackbar.make(pageHost, R.string.music_shizuku_unavailable, Snackbar.LENGTH_LONG).show();
        } else if (ShizukuPlayback.isAuthorized()) {
            setShizukuAudio(true);
        } else {
            pendingShizukuRequest = View.generateViewId();
            try {
                ShizukuPlayback.requestAuthorization(pendingShizukuRequest);
            } catch (RuntimeException unavailable) {
                pendingShizukuRequest = 0;
                Snackbar.make(pageHost, R.string.music_shizuku_unavailable, Snackbar.LENGTH_LONG).show();
            }
        }
    }

    private void setShizukuAudio(boolean enabled) {
        pendingShizukuRequest = 0;
        editSettings().putBoolean(WallpaperSettings.SHIZUKU_AUDIO, enabled).apply();
        updateAdvancedAudioOptions();
    }

    private void openCanyon(boolean animate) {
        if (canyonBrowser != null) return;
        musicPosition = scroll.getScrollY();
        canyonBrowser = new CanyonBrowser(this, this::closeCanyon);
        back.setEnabled(true);
        installPage(canyonBrowser, animate);
        if (resumed) canyonBrowser.setVisible(true);
    }

    private void closeCanyon() {
        if (canyonBrowser == null) return;
        canyonBrowser.close();
        canyonBrowser = null;
        showPage(Page.MUSIC, musicPosition, true);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private int colour(int attribute) {
        return MaterialColors.getColor(this, attribute, MainActivity.class.getSimpleName());
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout.LayoutParams fullWidth() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private TextView text(LinearLayout parent, int resource, int appearance, int bottom) {
        TextView view = new MaterialTextView(this);
        view.setTextAppearance(appearance);
        view.setTextColor(colour(com.google.android.material.R.attr.colorOnSurface));
        if (resource != 0) view.setText(resource);
        view.setPadding(0, 0, 0, dp(bottom));
        parent.addView(view, fullWidth());
        return view;
    }

    private LinearLayout section(LinearLayout parent, int title) {
        TextView heading = text(parent, title, com.google.android.material.R.style.TextAppearance_Material3_TitleSmall, 12);
        heading.setPadding(dp(4), dp(parent.getChildCount() == 1 ? 4 : 24), dp(4), dp(10));
        heading.setTextColor(colour(androidx.appcompat.R.attr.colorPrimary));
        ViewCompat.setAccessibilityHeading(heading, true);
        return group(parent);
    }

    private LinearLayout group(LinearLayout parent) {
        MaterialCardView card = new MaterialCardView(this);
        card.setCardBackgroundColor(colour(com.google.android.material.R.attr.colorSurfaceContainerLow));
        card.setCardElevation(0);
        card.setStrokeWidth(0);
        card.setRadius(dp(16));
        card.setClipToOutline(true);
        LinearLayout group = column();
        group.setPadding(0, dp(4), 0, dp(4));
        card.addView(group);
        parent.addView(card, fullWidth());
        return group;
    }

    private LinearLayout setting(LinearLayout parent) {
        LinearLayout row = column();
        row.setPadding(dp(20), dp(16), dp(20), dp(16));
        parent.addView(row, fullWidth());
        return row;
    }

    private void helper(LinearLayout parent, int resource) {
        if (resource == 0) return;
        TextView help = text(parent, resource, com.google.android.material.R.style.TextAppearance_Material3_BodySmall, 0);
        help.setPadding(0, dp(6), 0, 0);
        help.setTextColor(colour(com.google.android.material.R.attr.colorOnSurfaceVariant));
    }

    // Sharing wallpaper colours is independent of Material's support for theming this Activity.
    static int wallpaperColourHelp(int sdk, String manufacturer) {
        if (sdk < 31) return 0;
        if ("samsung".equalsIgnoreCase(manufacturer)) return R.string.match_android_help_samsung;
        if ("google".equalsIgnoreCase(manufacturer)) return R.string.match_android_help;
        return R.string.match_android_help_other;
    }

    private void colourSettings(LinearLayout parent, WallpaperSettings settings) {
        int[] month = {settings.lastMonth};
        Calendar today = Calendar.getInstance();
        CharSequence[] months = getResources().getTextArray(R.array.months);
        for (int i = 0; i < months.length; i++)
            months[i] = paletteLabel(months[i], MonthlyPalette.seed(i + 1, today));
        CharSequence[] modes = getResources().getTextArray(R.array.colour_modes);
        displayedSeasonalColour = MonthlyPalette.seed(0, today);
        modes[0] = paletteLabel(modes[0], displayedSeasonalColour);
        LinearLayout options = column();
        LinearLayout monthRow = selector(options, R.string.month, 0, month[0], months,
                new int[]{1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12}, value -> {
                    month[0] = value;
                    editSettings().putInt(WallpaperSettings.COLOUR_MONTH, value)
                            .putInt(WallpaperSettings.LAST_MONTH, value).apply();
                });
        LinearLayout custom = column();
        colourSwatch(custom, R.string.lower_colour, WallpaperSettings.CUSTOM_PRIMARY, settings.customPrimary);
        colourSwatch(custom, R.string.upper_colour, WallpaperSettings.CUSTOM_SECONDARY, settings.customSecondary);
        colourSwatch(custom, R.string.glow_colour, WallpaperSettings.CUSTOM_TERTIARY, settings.customTertiary);
        options.addView(custom, fullWidth());
        LinearLayout matching = column();
        LinearLayout hint = column();
        int help = wallpaperColourHelp(Build.VERSION.SDK_INT, Build.MANUFACTURER);
        if (help != 0) {
            toggle(matching, R.string.match_android_colours, help,
                    WallpaperSettings.MATCH_ANDROID_COLOURS, settings.matchAndroidColours);
            options.addView(matching, fullWidth());
            hint.setPadding(dp(20), 0, dp(20), dp(12));
            helper(hint, R.string.match_android_hint);
            options.addView(hint, fullWidth());
        }
        IntConsumer show = mode -> {
            monthRow.setVisibility(mode == -1 ? View.VISIBLE : View.GONE);
            custom.setVisibility(mode == WallpaperSettings.COLOUR_CUSTOM ? View.VISIBLE : View.GONE);
            matching.setVisibility(mode == 0 || mode == -1 ? View.VISIBLE : View.GONE);
            hint.setVisibility(mode == WallpaperSettings.COLOUR_SYSTEM ? View.VISIBLE : View.GONE);
        };
        int selected = settings.colourMonth >= 1 && settings.colourMonth <= 12 ? -1 : settings.colourMonth;
        selector(parent, R.string.colour_mode, 0, selected, modes, getResources().getTextArray(R.array.colour_modes),
                new int[]{0, WallpaperSettings.COLOUR_SYSTEM, -1, WallpaperSettings.COLOUR_CUSTOM},
                mode -> {
                    editSettings().putInt(WallpaperSettings.COLOUR_MONTH, mode == -1 ? month[0] : mode)
                            .putInt(WallpaperSettings.LAST_MONTH, month[0]).apply();
                    show.accept(mode);
                });
        parent.addView(options, fullWidth());
        show.accept(selected);
    }

    private CharSequence paletteLabel(CharSequence name, int seed) {
        int tint = MaterialColors.getColorRoles(seed, true).getAccentContainer();
        GradientDrawable sample = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{seed, tint});
        sample.setCornerRadius(dp(8));
        sample.setBounds(0, 0, dp(32), dp(16));
        SpannableString label = new SpannableString("   " + name);
        label.setSpan(new ImageSpan(sample, Build.VERSION.SDK_INT >= 29 ? ImageSpan.ALIGN_CENTER : ImageSpan.ALIGN_BOTTOM),
                0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return label;
    }

    private LinearLayout selector(LinearLayout parent, int title, int help, String key, int selected, int labels, int[] values) {
        return selector(parent, title, help, selected, labels, values,
                value -> editSettings().putInt(key, value).apply());
    }

    private LinearLayout selector(LinearLayout parent, int title, int help, int selected, int labels,
                                  int[] values, IntConsumer onSelected) {
        return selector(parent, title, help, selected, getResources().getStringArray(labels), values, onSelected);
    }

    private LinearLayout selector(LinearLayout parent, int title, int help, int selected, CharSequence[] options,
                                  int[] values, IntConsumer onSelected) {
        return selector(parent, title, help, selected, options, options, values, onSelected);
    }

    private LinearLayout selector(LinearLayout parent, int title, int help, int selected,
                                  CharSequence[] options, CharSequence[] choices, int[] values, IntConsumer onSelected) {
        LinearLayout row = setting(parent);
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout words = column();
        text(words, title, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge, 4);
        TextView valueText = text(words, 0, com.google.android.material.R.style.TextAppearance_Material3_LabelLarge, 0);
        valueText.setTextColor(colour(androidx.appcompat.R.attr.colorPrimary));
        line.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        ImageView arrow = new ImageView(this);
        arrow.setImageResource(R.drawable.ic_expand_more);
        arrow.setColorFilter(colour(com.google.android.material.R.attr.colorOnSurfaceVariant));
        line.addView(arrow, new LinearLayout.LayoutParams(dp(24), dp(24)));
        row.addView(line, fullWidth());
        helper(row, help);
        int[] current = {0};
        for (int i = 0; i < values.length; i++) if (values[i] == selected) current[0] = i;
        valueText.setText(options[current[0]]);
        describeSelector(row, title, help, options[current[0]]);
        makeButton(row);
        row.setOnClickListener(view -> selectorDialog = new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setOnDismissListener(dialog -> {
                    if (selectorDialog == dialog) selectorDialog = null;
                    if (resumed && refreshAfterPicker) refreshSettings();
                })
                .setSingleChoiceItems(choices, current[0], (dialog, position) -> {
                    current[0] = position;
                    valueText.setText(options[position]);
                    describeSelector(row, title, help, options[position]);
                    onSelected.accept(values[position]);
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null).show());
        return row;
    }

    private void makeButton(LinearLayout row) {
        row.setFocusable(true);
        row.setMinimumHeight(dp(48));
        row.setDescendantFocusability(LinearLayout.FOCUS_BLOCK_DESCENDANTS);
        for (int i = 0; i < row.getChildCount(); i++)
            row.getChildAt(i).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.setClassName("android.widget.Button");
            }
        });
        TypedValue ripple = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        row.setForeground(getDrawable(ripple.resourceId));
    }

    private void describeSelector(View row, int title, int help, CharSequence value) {
        row.setContentDescription(getString(title) + ", " + value.toString().trim() + (help == 0 ? "" : ". " + getString(help)));
    }

    private void colourSwatch(LinearLayout parent, int title, String key, int selected) {
        LinearLayout row = setting(parent);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable swatch = colourShape(selected);
        View sample = new View(this);
        sample.setBackground(swatch);
        LinearLayout.LayoutParams sampleSize = new LinearLayout.LayoutParams(dp(40), dp(40));
        sampleSize.setMarginEnd(dp(16));
        row.addView(sample, sampleSize);
        LinearLayout words = column();
        text(words, title, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge, 4);
        TextView value = text(words, 0, com.google.android.material.R.style.TextAppearance_Material3_LabelLarge, 0);
        value.setTextColor(colour(com.google.android.material.R.attr.colorOnSurfaceVariant));
        row.addView(words, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        int[] current = {selected};
        value.setText(hexColour(selected));
        describeSelector(row, title, 0, hexColour(selected));
        makeButton(row);
        IntConsumer apply = colour -> {
            current[0] = colour;
            editSettings().putInt(key, colour).apply();
            swatch.setColor(colour);
            value.setText(hexColour(colour));
            describeSelector(row, title, 0, hexColour(colour));
        };
        row.setOnClickListener(view -> colourPicker(title, key, current[0], null, apply));
        Bundle draft = getSavedStateRegistry().consumeRestoredStateForKey(key);
        if (draft != null) colourPicker(title, key, draft.getInt("colour", selected), draft, apply);
    }

    private GradientDrawable colourShape(int value) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(value);
        shape.setCornerRadius(dp(12));
        shape.setStroke(dp(1), colour(com.google.android.material.R.attr.colorOutline));
        return shape;
    }

    private static String hexColour(int colour) {
        return String.format(Locale.ROOT, "#%06X", colour & 0x00ffffff);
    }

    private void colourPicker(int title, String key, int selected, Bundle draft, IntConsumer onSelected) {
        if (colourDialog != null) return;
        LinearLayout content = column();
        content.setPadding(dp(24), dp(8), dp(24), 0);
        GradientDrawable preview = colourShape(selected);
        View sample = new View(this);
        sample.setBackground(preview);
        sample.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams sampleSize = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40));
        sampleSize.bottomMargin = dp(16);
        content.addView(sample, sampleSize);
        helper(content, R.string.colour_wheel_help);
        ColourWheel wheel = new ColourWheel(this);
        content.addView(wheel, fullWidth());
        float[] hsv = draft == null ? new float[3] : draft.getFloatArray("hsv");
        if (draft == null) Color.colorToHSV(selected, hsv);
        wheel.setSelection(hsv[0], hsv[1]);
        TextView brightnessLabel = text(content, R.string.brightness,
                com.google.android.material.R.style.TextAppearance_Material3_BodyMedium, 0);
        Slider brightness = new Slider(this);
        brightness.setId(View.generateViewId());
        brightness.setValueFrom(0); brightness.setValueTo(100); brightness.setStepSize(1);
        brightness.setValue(Math.round(hsv[2] * 100));
        brightness.setTickVisible(false);
        brightness.setMinimumHeight(dp(48));
        brightness.setContentDescription(getString(R.string.brightness));
        brightness.setLabelFormatter(value -> getString(R.string.percent_value, Math.round(value)));
        brightnessLabel.setLabelFor(brightness.getId());
        content.addView(brightness, fullWidth());
        MaterialButton precise = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        precise.setText(R.string.rgb_hex);
        precise.setMinimumHeight(dp(48));
        content.addView(precise, fullWidth());
        LinearLayout details = column();
        details.setVisibility(View.GONE);
        content.addView(details, fullWidth());
        TextInputLayout hexField = new TextInputLayout(this);
        hexField.setBoxBackgroundMode(TextInputLayout.BOX_BACKGROUND_OUTLINE);
        hexField.setHint(R.string.hex_colour);
        TextInputEditText hex = new TextInputEditText(hexField.getContext());
        hex.setSingleLine(true);
        hex.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        hex.setText(hexColour(selected));
        hexField.addView(hex, fullWidth());
        details.addView(hexField, fullWidth());
        int[] current = {selected};
        boolean[] updating = {false}, enteringHex = {false};
        Slider[] channels = new Slider[3];
        IntConsumer choose = value -> {
            current[0] = value;
            preview.setColor(value);
            updating[0] = true;
            wheel.setSelection(hsv[0], hsv[1]);
            brightness.setValue(Math.round(hsv[2] * 100));
            brightnessLabel.setText(getString(R.string.percent_label, getString(R.string.brightness), Math.round(hsv[2] * 100)));
            if (!enteringHex[0]) hex.setText(hexColour(value));
            hexField.setError(null);
            for (int i = 0; i < channels.length; i++)
                if (channels[i] != null) channels[i].setValue((value >> ((2 - i) * 8)) & 255);
            updating[0] = false;
        };
        wheel.setListener((hue, saturation) -> {
            hsv[0] = hue; hsv[1] = saturation;
            choose.accept(Color.HSVToColor(hsv));
        });
        brightness.addOnChangeListener((view, value, fromUser) -> {
            if (updating[0] || !fromUser) return;
            hsv[2] = value / 100;
            choose.accept(Color.HSVToColor(hsv));
        });
        int[] names = {R.string.red, R.string.green, R.string.blue};
        for (int i = 0; i < channels.length; i++) {
            final int channel = i, shift = (2 - i) * 8;
            TextView label = text(details, 0, com.google.android.material.R.style.TextAppearance_Material3_BodyMedium, 0);
            label.setPadding(0, dp(16), 0, 0);
            Slider slider = new Slider(this);
            channels[i] = slider;
            slider.setId(View.generateViewId());
            slider.setValueFrom(0);
            slider.setValueTo(255);
            slider.setStepSize(1);
            slider.setTickVisible(false);
            slider.setMinimumHeight(dp(48));
            slider.setContentDescription(getString(names[i]));
            slider.setValue((selected >> shift) & 255);
            label.setLabelFor(slider.getId());
            label.setText(getString(R.string.channel_value, getString(names[i]), Math.round(slider.getValue())));
            slider.addOnChangeListener((view, value, fromUser) -> {
                label.setText(getString(R.string.channel_value, getString(names[channel]), Math.round(value)));
                if (updating[0] || !fromUser) return;
                int colour = (current[0] & ~(255 << shift)) | (Math.round(value) << shift);
                Color.colorToHSV(colour, hsv);
                choose.accept(colour);
            });
            details.addView(slider, fullWidth());
        }
        hex.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                if (updating[0]) return;
                hexField.setError(null);
                String entered = value.toString().trim();
                if (!entered.matches("#?[0-9a-fA-F]{6}")) return;
                int colour = Color.parseColor(entered.startsWith("#") ? entered : "#" + entered);
                Color.colorToHSV(colour, hsv);
                enteringHex[0] = true;
                choose.accept(colour);
                enteringHex[0] = false;
            }
            @Override public void afterTextChanged(Editable value) {}
        });
        choose.accept(selected);
        precise.setOnClickListener(view -> {
            boolean expanded = details.getVisibility() != View.VISIBLE;
            details.setVisibility(expanded ? View.VISIBLE : View.GONE);
            precise.setText(expanded ? R.string.hide_rgb_hex : R.string.rgb_hex);
            if (!expanded) {
                choose.accept(current[0]);
                hex.clearFocus();
                androidx.core.view.WindowInsetsControllerCompat keyboard = ViewCompat.getWindowInsetsController(view);
                if (keyboard != null) keyboard.hide(WindowInsetsCompat.Type.ime());
            }
        });
        NestedScrollView viewport = new NestedScrollView(this) {
            private final Rect available = new Rect();

            @Override protected void onMeasure(int width, int height) {
                // Floating dialogs can keep measuring custom content at its pre-keyboard height.
                getWindowVisibleDisplayFrame(available);
                View titlePanel = getRootView().findViewById(androidx.appcompat.R.id.topPanel);
                View buttons = getRootView().findViewById(androidx.appcompat.R.id.buttonPanel);
                if (available.height() > 0 && titlePanel != null && buttons != null) {
                    int chrome = titlePanel.getMeasuredHeight() + buttons.getMeasuredHeight();
                    for (android.view.ViewParent parent = getParent(); parent instanceof View; parent = parent.getParent()) {
                        View ancestor = (View) parent;
                        chrome += ancestor.getPaddingTop() + ancestor.getPaddingBottom();
                    }
                    int limit = Math.max(0, available.height() - chrome);
                    if (MeasureSpec.getMode(height) != MeasureSpec.UNSPECIFIED)
                        limit = Math.min(limit, MeasureSpec.getSize(height));
                    height = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST);
                }
                super.onMeasure(width, height);
            }
        };
        viewport.addView(content);
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(title).setView(viewport)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.apply, null).create();
        // Reserve the keyboard area so the dialog scrolls its fields, not its action buttons.
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.setOnShowListener(ignored -> dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    if (!hex.getText().toString().trim().matches("#?[0-9a-fA-F]{6}")) {
                        hexField.setError(getString(R.string.hex_colour_error));
                        hex.requestFocus();
                        return;
                    }
                    onSelected.accept(current[0]);
                    dialog.dismiss();
                }));
        colourDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            getSavedStateRegistry().unregisterSavedStateProvider(key);
            colourDialog = null;
            if (resumed && refreshAfterPicker) refreshSettings();
        });
        getSavedStateRegistry().registerSavedStateProvider(key, () -> {
            Bundle saved = new Bundle();
            saved.putInt("colour", current[0]);
            saved.putFloatArray("hsv", hsv.clone());
            saved.putBoolean("expanded", details.getVisibility() == View.VISIBLE);
            saved.putString("hex", hex.getText().toString());
            saved.putInt("cursor", hex.hasFocus() ? hex.getSelectionEnd() : -1);
            saved.putInt("scroll", viewport.getScrollY());
            return saved;
        });
        dialog.show();
        if (draft != null) {
            if (draft.getBoolean("expanded")) precise.performClick();
            String entered = draft.getString("hex");
            if (entered != null && !entered.contentEquals(hex.getText())) hex.setText(entered);
            int cursor = draft.getInt("cursor", -1);
            if (cursor >= 0) {
                hex.requestFocus();
                hex.setSelection(Math.min(cursor, hex.length()));
            }
            viewport.post(() -> viewport.scrollTo(0, draft.getInt("scroll")));
        }
    }

    private void slider(LinearLayout parent, int title, int help, String key, int selected, int minimum, int maximum) {
        slider(parent, title, help, key, selected, minimum, maximum, R.string.percent_label, R.string.percent_value);
    }

    private void slider(LinearLayout parent, int title, int help, String key, int selected, int minimum, int maximum,
                        int labelFormat, int valueFormat) {
        LinearLayout row = setting(parent);
        TextView label = text(row, 0, com.google.android.material.R.style.TextAppearance_Material3_BodyLarge, 0);
        Slider slider = new Slider(this);
        slider.setId(View.generateViewId());
        slider.setValueFrom(minimum);
        slider.setValueTo(maximum);
        slider.setStepSize(1);
        slider.setValue(selected);
        slider.setTickVisible(false);
        slider.setContentDescription(getString(title));
        slider.setLabelFormatter(value -> getString(valueFormat, Math.round(value)));
        slider.setMinimumHeight(dp(48));
        label.setLabelFor(slider.getId());
        label.setText(getString(labelFormat, getString(title), selected));
        boolean brightness = WallpaperSettings.BRIGHTNESS.equals(key);
        if (brightness) slider.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override public void onStartTrackingTouch(Slider view) {
                WallpaperSettings.brightnessTouchChanges = 0;
            }
            @Override public void onStopTrackingTouch(Slider view) {
                WallpaperSettings.brightnessTouchChanges = -1;
            }
        });
        slider.addOnChangeListener((view, value, fromUser) -> {
            int amount = Math.round(value);
            label.setText(getString(labelFormat, getString(title), amount));
            if (!fromUser) return;
            if (brightness && WallpaperSettings.brightnessTouchChanges >= 0)
                WallpaperSettings.brightnessTouchChanges++;
            editSettings().putInt(key, amount).apply();
        });
        row.addView(slider, fullWidth());
        helper(row, help);
    }

    private void toggle(LinearLayout parent, int title, int help, String key, boolean selected) {
        toggle(parent, title, help, key, selected, null);
    }

    private void toggle(LinearLayout parent, int title, int help, String key, boolean selected, View dependent) {
        LinearLayout row = setting(parent);
        MaterialSwitch toggle = new MaterialSwitch(this);
        toggle.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge);
        toggle.setText(title);
        toggle.setMinHeight(dp(48));
        toggle.setSwitchPadding(dp(16));
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setChecked(selected);
        if (dependent != null) dependent.setVisibility(selected ? View.VISIBLE : View.GONE);
        toggle.setOnCheckedChangeListener((button, checked) -> {
            editSettings().putBoolean(key, checked).apply();
            if (dependent != null) dependent.setVisibility(checked ? View.VISIBLE : View.GONE);
        });
        row.addView(toggle, fullWidth());
        helper(row, help);
    }

    private void preview() {
        Intent intent = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                        new ComponentName(this, WaveWallpaperService.class));
        try {
            openWallpaper(intent);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            new MaterialAlertDialogBuilder(this)
                    .setMessage(R.string.preview_chooser_help)
                    .setPositiveButton(R.string.preview_open_chooser, (dialog, button) -> {
                        try {
                            openWallpaper(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER));
                        } catch (ActivityNotFoundException | SecurityException missing) {
                            Snackbar.make(scroll, R.string.picker_unavailable, Snackbar.LENGTH_LONG).show();
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null).show();
        }
    }

    private void openWallpaper(Intent intent) {
        if (page == Page.SETUP_WALLPAPER) setupPicker.launch(intent);
        else startActivity(intent);
    }
}
