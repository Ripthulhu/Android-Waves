package org.lgxmb.wallpaper;

public final class UpgradeNoticeCheck {
    public static void main(String[] args) {
        // Legacy versions have no saved release marker.
        assert UpgradeNotice.decide(0, false, true, false) == UpgradeNotice.SHOW;
        assert UpgradeNotice.decide(0, false, false, false) == UpgradeNotice.NONE;
        assert UpgradeNotice.decide(0, false, true, true) == UpgradeNotice.RECORD_ONLY;
        assert UpgradeNotice.decide(0, false, false, true) == UpgradeNotice.NONE;
        for (boolean launcher : new boolean[]{false, true}) {
            assert UpgradeNotice.decide(0, true, launcher, true) == UpgradeNotice.RECORD_ONLY;
            assert UpgradeNotice.decide(0, true, launcher, false) == UpgradeNotice.RECORD_ONLY;
        }
        int release = UpgradeNotice.RELEASE;
        assert UpgradeNotice.decide(release, false, true, false) == UpgradeNotice.NONE;
        assert UpgradeNotice.decide(release + 1, false, true, false) == UpgradeNotice.NONE;
        // The new variation gesture is also shown to people who saw the previous notice.
        assert UpgradeNotice.decide(43, false, true, false) == UpgradeNotice.SHOW;
        assert UpgradeNotice.decide(release - 1, false, true, false) == UpgradeNotice.SHOW;
    }
}
