package org.lgxmb.wallpaper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import org.json.JSONObject;

public final class IconWindCheck {
    public static void main(String[] args) throws Exception {
        IconWind wind = new IconWind(new byte[1536]);
        // All 32x16 signed RGB fields, starting on the first changed tick
        // and ending on the first fully settled tick, from each RPCS3 trace.
        String[] sha256 = {
            "577cdc92ce0b95898802acf727ef85216a6e8c6e4d3a9541704fe6bb74cc04cb",
            "6496f567067e82c0891187be8dcfaaab602b5a4061074fe06282dac1ba1877df",
            "acb6664d27ad21e4b12ba6bdfd0e55e5c9e509e796a3a2f7efae834f2962efe5",
            "7c05ccdb9adf8c2c6587eaec3d6e1445757fdba26ed56896a071844fd84d9e6a"
        };
        int[] ticks = {56, 56, 92, 94};
        for (int direction = 0; direction < 4; direction++) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (int i = 0; i < ticks[direction]; i++) {
                wind.step(i == 0 ? direction : 4);
                digest.update(wind.field);
            }
            assert HexFormat.of().formatHex(digest.digest()).equals(sha256[direction]) : direction;
            assert !wind.active && Arrays.equals(wind.field, new byte[1536]);
        }
        wind.step(2);
        wind.step(0);
        assert wind.field[28] == -121 : "reversing onto another axis keeps the decaying trail";
        wind.reset();
        wind.step(4);
        assert !wind.active && Arrays.equals(wind.field, new byte[1536]);

        JSONObject ref = new JSONObject(Files.readString(Path.of(args[0])));
        ParticleSimulation idle = new ParticleSimulation(ref, new WaveSimulation(ref));
        ParticleSimulation scroll = new ParticleSimulation(ref, new WaveSimulation(ref));
        ParticleSimulation reset = new ParticleSimulation(ref, new WaveSimulation(ref));
        scroll.setNavigationEnabled(true);
        reset.setNavigationEnabled(true);
        scroll.navigate(2);
        reset.navigate(2);
        for (int i = 0; i < 12; i++) {
            idle.advance(1f / 60);
            scroll.advance(1f / 60);
            reset.advance(1f / 60);
            // Up changes strength immediately but adds no Brownian motion or rotation.
            if (i == 0) {
                assert Arrays.equals(idle.instances, scroll.instances) : "Wind arrived on the impulse tick";
                reset.resetNavigation();
            }
            if (i == 1) assert !Arrays.equals(idle.instances, scroll.instances) : "Wind missed the next tick";
            assert Arrays.equals(idle.instances, reset.instances) : "Reset kept a queued wind impulse";
        }
        int affected = 0;
        assert idle.instanceCount == scroll.instanceCount;
        for (int i = 0; i < idle.instanceCount; i++)
            if (idle.instances[i*8+1] != scroll.instances[i*8+1]) affected++;
        assert affected > 0 && affected < idle.instanceCount : affected;
        System.out.println("All 298 captured icon wind fields match. Vertical scroll moved "
                + affected + " of " + idle.instanceCount + " particles.");
    }
}
