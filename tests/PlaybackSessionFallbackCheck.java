package org.lgxmb.wallpaper;

public final class PlaybackSessionFallbackCheck {
    public static void main(String[] args) {
        PlaybackSessionFallback fallback = new PlaybackSessionFallback();
        assert !PlaybackSessionFallback.hasSignal(new byte[]{127, (byte) 128, (byte) 129});
        assert PlaybackSessionFallback.hasSignal(new byte[]{125, (byte) 131});
        assert !fallback.shouldLookup(0, 0);
        fallback.mixRead(false, 0);
        assert !fallback.shouldLookup(0, 749);
        assert fallback.shouldLookup(0, 750);
        assert !fallback.shouldLookup(77, 2249);
        assert fallback.shouldLookup(77, 2250);
        fallback.mixRead(true, 2300);
        assert !fallback.shouldLookup(0, 4000);
        fallback.mixRead(false, 4000);
        assert fallback.shouldLookup(0, 4750);
        fallback.reset();
        assert !fallback.shouldLookup(0, 5000);
        fallback.resume();
        assert !fallback.shouldLookup(0, 6000);
        fallback.mixRead(false, 6000);
        assert fallback.shouldLookup(0, 6000);
        fallback.reset();
        fallback.resume();
        fallback.mixRead(true, 7000);
        fallback.mixRead(false, 7016);
        assert !fallback.shouldLookup(0, 7016);
        assert fallback.shouldLookup(0, 7766);

        PlaybackSessionFallback.Lookup lookup = new PlaybackSessionFallback.Lookup();
        long initial = lookup.revision();
        assert lookup.canRequest(0);
        assert !lookup.wasVerified();
        assert lookup.complete(initial, 0, 0);
        assert !lookup.wasVerified();
        lookup.invalidate(1);
        initial = lookup.revision();
        assert lookup.complete(initial, 77, 100);
        assert lookup.canRequest(1600);
        assert lookup.session(2099) == 77;
        assert lookup.session(2100) == 0;
        assert lookup.wasVerified();

        assert lookup.complete(initial, 77, 2200);
        lookup.invalidate(2500);
        long recheck = lookup.revision();
        assert lookup.canRequest(2500);
        assert !lookup.complete(initial, 77, 2600);
        assert !lookup.complete(initial, 0, 2600);
        assert lookup.session(2600) == PlaybackSessionFallback.RECHECKING_SESSION;
        lookup.invalidate(3000);
        assert !lookup.complete(recheck, 77, 3100);
        assert lookup.session(4499) == PlaybackSessionFallback.RECHECKING_SESSION;
        assert lookup.session(4500) == 0;

        assert lookup.complete(lookup.revision(), -7, 5000);
        assert lookup.session(5000) == 0;
        assert !lookup.canRequest(12999);
        assert lookup.canRequest(13000);
        assert lookup.complete(lookup.revision(), 0, 13000);
        assert !lookup.canRequest(13100);
        lookup.invalidate(13100);
        assert lookup.canRequest(13100);
        assert lookup.complete(lookup.revision(), 78, 13200);
        assert lookup.session(13200) == 78;
        long beforePause = lookup.revision();
        lookup.clear();
        assert lookup.session(13201) == 0;
        assert lookup.wasVerified();
        assert !lookup.complete(beforePause, 78, 13220);
        assert lookup.canRequest(13220);
        assert lookup.complete(lookup.revision(), 79, 13240);
        assert lookup.session(13240) == 79;
    }
}
