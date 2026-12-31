package org.lgxmb.wallpaper;

public final class UpgradeNoticeCheck {
    public static void main(String[] args) {
        // Legacy versions have no saved release marker.
        assert UpgradeNotice.decide(0, false, true, false) == UpgradeNotice.SHOW;
        assert UpgradeNotice.decide(0, false, false, false) == UpgradeNotice.NONE;
        assert UpgradeNotice.decide(0, false, true, true) == UpgradeNotice.NONE;
        assert UpgradeNotice.decide(0, false, false, true) == UpgradeNotice.NONE;
        for (boolean launcher : new boolean[]{false, true}) {
            assert UpgradeNotice.decide(0, true, launcher, true) == UpgradeNotice.RECORD_ONLY;
            assert UpgradeNotice.decide(0, true, launcher, false) == UpgradeNotice.RECORD_ONLY;
        }
        int revision = UpgradeNotice.REVISION;
        assert UpgradeNotice.decide(revision, false, true, false) == UpgradeNotice.NONE;
        assert UpgradeNotice.decide(revision + 1, false, true, false) == UpgradeNotice.NONE;
        // Neither the wallpaper picker nor unfinished setup should consume the next notice.
        for (int previous : new int[]{45, 46}) {
            assert UpgradeNotice.decide(previous, false, false, false) == UpgradeNotice.NONE;
            assert UpgradeNotice.decide(previous, false, true, true) == UpgradeNotice.NONE;
            assert UpgradeNotice.decide(previous, false, true, false) == UpgradeNotice.SHOW;
        }
    }
}
