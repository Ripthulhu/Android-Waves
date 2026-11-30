package org.lgxmb.wallpaper;

import java.util.ArrayList;
import java.util.List;

public final class WallpaperTapsCheck {
    public static void main(String[] args) {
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
        assert !taps.finish(1, false, 11);
        taps.flush(500);
        assert delivered.equals(List.of(1)) : "A command can precede raw finger-up";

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
