package org.lgxmb.wallpaper;

public final class TwoFingerTapCheck {
    public static void main(String[] args) {
        TwoFingerTap tap = new TwoFingerTap(8);
        tap.start(7, 50, 100);
        tap.addFinger(150, 110);
        tap.checkPosition(3, 154, 114);
        tap.checkPosition(7, 50, 98);
        assert tap.finish(true) && tap.multiple();
        assert !tap.finish(true) : "One action per gesture";

        tap.start(3, 150, 110);
        assert !tap.multiple() && !tap.finish(true) : "A new single tap belongs to the launcher";

        tap.start(7, 50, 100);
        tap.addFinger(150, 110);
        tap.checkPosition(3, 170, 110);
        tap.checkPosition(3, 150, 110);
        assert !tap.finish(true) : "A pinch stays rejected after moving back";
        tap.start(7, 50, 100);
        tap.checkPosition(7, 70, 100);
        tap.addFinger(150, 110);
        assert !tap.finish(true) : "A swipe started before the second contact";

        tap.start(7, 50, 100);
        tap.addFinger(150, 110);
        tap.addFinger(250, 110);
        assert !tap.finish(true) : "Three contacts";
        tap.start(7, 50, 100);
        tap.addFinger(150, 110);
        assert !tap.finish(false) : "Long press or cancellation";
        tap.reset();
        assert !tap.multiple() && !tap.tracking() : "Hidden wallpaper starts fresh";
    }
}
