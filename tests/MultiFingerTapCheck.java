package org.lgxmb.wallpaper;

public final class MultiFingerTapCheck {
    public static void main(String[] args) {
        MultiFingerTap tap = new MultiFingerTap(8);
        tap.fingerDown(1, 7, 50, 100);
        tap.fingerDown(2, 3, 150, 110);
        tap.checkPosition(3, 154, 114);
        tap.checkPosition(7, 50, 98);
        assert tap.finish(true) == 2 && tap.multiple();
        assert tap.finish(true) == 0 : "One action per gesture";

        tap.fingerDown(1, 3, 150, 110);
        assert !tap.multiple() && tap.finish(true) == 1 : "A single tap can click the full-screen view";
        tap.fingerDown(1, 3, 150, 110);
        tap.checkPosition(3, 150, 121);
        assert tap.finish(true) == 0 : "A one-finger swipe must not click the view";

        tap.fingerDown(1, 7, 50, 100);
        tap.fingerDown(2, 3, 150, 110);
        tap.checkPosition(3, 170, 110);
        tap.checkPosition(3, 150, 110);
        assert tap.finish(true) == 0 : "A pinch stays rejected after moving back";
        tap.fingerDown(1, 7, 50, 100);
        tap.checkPosition(7, 70, 100);
        tap.fingerDown(2, 3, 150, 110);
        assert tap.finish(true) == 0 && tap.multiple() : "A swipe started before the second contact";

        threeFingersDown(tap);
        tap.checkPosition(11, 248, 114);
        tap.checkPosition(7, 50, 98);
        tap.checkPosition(3, 149, 112);
        assert tap.finish(true) == 3 && tap.multiple() : "Three stationary contacts may lift in any order";
        assert tap.finish(true) == 0;

        threeFingersDown(tap);
        tap.checkPosition(11, 249, 124);
        tap.checkPosition(11, 250, 110);
        assert tap.finish(true) == 0 : "Third finger dragged";
        threeFingersDown(tap);
        tap.fingerDown(4, 0, 350, 110);
        assert tap.finish(true) == 0 && tap.multiple() : "Fourth contact cancels the gesture";
        tap.fingerDown(1, 7, 50, 100);
        tap.fingerDown(2, 3, 150, 110);
        tap.fingerDown(2, 11, 250, 110);
        assert tap.finish(true) == 0 && tap.multiple() : "Replacing a lifted finger cancels the tap";

        threeFingersDown(tap);
        assert tap.finish(false) == 0 && tap.finish(true) == 0 : "Long press or cancellation";
        threeFingersDown(tap);
        tap.reset();
        assert !tap.multiple() && tap.finish(true) == 0 : "Hidden wallpaper starts fresh";
    }

    private static void threeFingersDown(MultiFingerTap tap) {
        tap.fingerDown(1, 7, 50, 100);
        tap.fingerDown(2, 3, 150, 110);
        tap.fingerDown(3, 11, 250, 110);
    }
}
