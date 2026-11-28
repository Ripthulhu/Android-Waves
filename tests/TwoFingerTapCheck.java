package org.lgxmb.wallpaper;

public final class TwoFingerTapCheck {
    public static void main(String[] args) {
        TwoFingerTap tap = new TwoFingerTap(8);
        tap.start(7, 50, 100);
        tap.addFinger(150, 110);
        tap.checkPosition(3, 154, 114);
        tap.checkPosition(7, 50, 98);
        assert tap.finish(true) == 2 && tap.multiple();
        assert tap.finish(true) == 0 : "One action per gesture";

        tap.start(3, 150, 110);
        assert !tap.multiple() && tap.finish(true) == 1 : "A single tap can click the full-screen view";
        tap.start(3, 150, 110);
        tap.checkPosition(3, 150, 121);
        assert tap.finish(true) == 0 : "A one-finger swipe must not click the view";

        tap.start(7, 50, 100);
        tap.addFinger(150, 110);
        tap.checkPosition(3, 170, 110);
        tap.checkPosition(3, 150, 110);
        assert tap.finish(true) == 0 : "A pinch stays rejected after moving back";
        tap.start(7, 50, 100);
        tap.checkPosition(7, 70, 100);
        tap.addFinger(150, 110);
        assert tap.finish(true) == 0 : "A swipe started before the second contact";

        tap.start(7, 50, 100);
        tap.addFinger(150, 110);
        tap.addFinger(250, 110);
        assert tap.finish(true) == 0 : "Three contacts";
        tap.start(7, 50, 100);
        tap.addFinger(150, 110);
        assert tap.finish(false) == 0 : "Long press or cancellation";
        tap.reset();
        assert !tap.multiple() && !tap.tracking() : "Hidden wallpaper starts fresh";
    }
}
