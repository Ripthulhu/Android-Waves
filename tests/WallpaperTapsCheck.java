package org.lgxmb.wallpaper;

import static android.app.WallpaperManager.FLAG_LOCK;
import static android.app.WallpaperManager.FLAG_SYSTEM;

import java.util.ArrayList;
import java.util.List;

public final class WallpaperTapsCheck {
    public static void main(String[] args) {
        assert WallpaperTaps.lockScreenOnly(FLAG_LOCK | 0x10);
        assert !WallpaperTaps.lockScreenOnly(FLAG_SYSTEM);
        assert !WallpaperTaps.lockScreenOnly(FLAG_SYSTEM | FLAG_LOCK | 0x10);
        assert !WallpaperTaps.lockScreenOnly(0) : "An unspecified destination uses the normal keyguard check";
        List<Integer> delivered = new ArrayList<>();
        WallpaperTaps taps = new WallpaperTaps(delivered::add);

        taps.down();
        assert taps.finish(1, false, 10);
        assert taps.command(false, 20);
        taps.flush(310);
        assert delivered.equals(List.of(1)) : "A command replaces the pending raw single";
        taps.down();
        assert !taps.finish(1, false, 400);
        taps.flush(700);
        assert delivered.equals(List.of(1)) : "A command-capable launcher decides what was tapped";
        assert taps.command(false, 710);
        assert taps.command(false, 800);
        assert delivered.equals(List.of(1, 1, 1)) : "Command-only input works without raw touch";

        delivered.clear();
        taps.reset(false);
        taps.down();
        assert taps.command(false, 10);
        assert taps.command(false, 10);
        assert !taps.finish(1, false, 11);
        taps.flush(500);
        assert delivered.equals(List.of(1)) : "Repeated commands before the raw finger-up count once";

        delivered.clear();
        taps.reset(false);
        taps.down();
        assert taps.finish(1, false, 100);
        taps.down();
        assert taps.finish(1, false, 180);
        taps.flush(480);
        taps.down();
        assert !taps.finish(2, true, 600);
        taps.down();
        assert !taps.finish(3, true, 700);
        assert delivered.equals(List.of(1, 1, 2, 3)) : "Raw-only launchers keep fast taps distinct and in order";

        delivered.clear();
        taps.reset(false);
        taps.down();
        assert taps.finish(1, false, 10);
        taps.down();
        assert !taps.command(true, 100);
        assert !taps.finish(2, true, 140);
        assert !taps.command(true, 150);
        taps.flush(310);
        assert delivered.equals(List.of(1, 2)) : "A rapid multi-touch gesture follows the earlier single";
        taps.down();
        assert taps.finish(1, false, 350) : "Commands trailing a multi-touch gesture do not establish single support";
        taps.flush(650);
        assert taps.command(false, 660);
        assert delivered.equals(List.of(1, 2, 1)) : "A late launcher command must not double-trigger the raw single";

        delivered.clear();
        taps.reset(false);
        taps.down();
        assert !taps.finish(2, true, 100);
        taps.down();
        assert !taps.command(false, 130) : "A trailing multi-touch command cannot establish launcher support during the next down";
        assert taps.finish(1, false, 150);
        taps.flush(450);
        taps.down();
        assert taps.finish(1, false, 500);
        taps.flush(800);
        assert delivered.equals(List.of(2, 1, 1)) : "A raw-touch launcher must keep handling later singles";

        delivered.clear();
        taps.reset(true);
        taps.down();
        assert !taps.finish(3, true, 100);
        taps.down();
        assert taps.command(false, 130);
        assert !taps.finish(1, false, 150);
        taps.flush(450);
        assert delivered.equals(List.of(3, 1)) : "A known launcher can confirm a new single immediately after a multi";

        delivered.clear();
        taps.reset(false);
        taps.down();
        assert taps.finish(1, false, 10);
        taps.reset(false);
        taps.flush(310);
        assert delivered.isEmpty() : "Hiding the wallpaper cancels the queued action";
        taps.down();
        assert !taps.finish(0, false, 500);
        taps.flush(900);
        assert delivered.isEmpty() : "Swipes and cancelled gestures leave nothing queued";
    }
}
