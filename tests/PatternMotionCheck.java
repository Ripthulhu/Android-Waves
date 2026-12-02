package org.lgxmb.wallpaper;

public final class PatternMotionCheck {
    public static void main(String[] args) {
        MusicBands quiet = new MusicBands();
        AlienCells sites = new AlienCells();
        assert Math.abs(sites.x[0] + 218.449994) < .0001;
        assert Math.abs(sites.y[249] + 155.99538) < .0001;
        sites.step(quiet);
        // Independent first update from the captured seed, nominal drift and pair forces.
        assert Math.abs(sites.x[0] + 327.43795) < .003;
        assert Math.abs(sites.y[93] + 481.16696) < .003;
        assert Math.abs(sites.x[249] - 455.83257) < .003;
        AlienCells.Mesh mesh = new AlienCells.Mesh();
        for (int tick=0; tick<150; tick++) {
            float width = tick < 75 ? 1440 : 1920, height = 1000;
            int n = mesh.update(sites, width);
            assert n > 5*AlienCells.SITES && n < 6*AlienCells.SITES+4;
            double area = 0;
            for (int i=0; i<n; i++) {
                int j = AlienCells.Mesh.STRIDE*i;
                double ax = mesh.triangles.get(j+2), ay = mesh.triangles.get(j+3);
                double bx = mesh.triangles.get(j+4), by = mesh.triangles.get(j+5);
                double tri = .5*(ax*by-ay*bx);
                assert tri >= -.005 : "Voronoi edge reverses";
                area += tri;
            }
            assert Math.abs(area/(4*width*height)-1) < .00001 : "Area at tick "+tick+": "+area+" / "+(4.*width*height);
            sites.step(quiet);
        }
        for (int fps : new int[]{30,60,120}) {
            PatternMotion scene = new PatternMotion();
            for (int i=0; i<fps; i++) scene.advanceAllseeing(1f/fps,quiet);
            assert Math.abs(scene.turns[8]-.361111f*.016f*60) < 1e-5;
            assert Math.abs(scene.turns[9]-1.027778f*.016f*60) < 1e-5;
        }
        float[] signal = new float[MusicBands.SNAPSHOT_SIZE];
        MusicBands bass = new MusicBands();
        PatternMotion ornaments = new PatternMotion();
        signal[MusicBands.CANYON_LEVELS + MusicBands.B*8 + 3] = .57f;
        bass.advance(1f/60, signal);
        ornaments.advanceAllseeing(1f/60, bass);
        assert ornaments.accentOpacity == 0;
        signal[MusicBands.CANYON_LEVELS + MusicBands.B*8 + 3] = 1;
        bass.advance(1f/60, signal);
        for (int i=0; i<10; i++) ornaments.advanceAllseeing(1f/60, bass);
        assert ornaments.accentOpacity == 1;
        for (int i=0; i<20; i++) ornaments.advanceAllseeing(1f/60, quiet);
        assert Math.abs(ornaments.accentOpacity-.5f) < 1e-5;
        signal[MusicBands.CANYON_LEVELS + MusicBands.B*8 + 3] = 0;
        signal[MusicBands.CANYON_LEVELS + MusicBands.H*8 + 7] = 1;
        MusicBands hiHat = new MusicBands();
        hiHat.advance(1f/60, signal);
        for (int fps : new int[]{30,60,120}) {
            PatternMotion jumps = new PatternMotion();
            jumps.advanceAllseeing(1f/60, hiHat);
            float step = jumps.hatPhase[0];
            assert step > 0 && step != jumps.hatPhase[1];
            for (int i=0; i<fps; i++) jumps.advanceAllseeing(1f/fps, quiet);
            jumps.advanceAllseeing(1f/60, hiHat);
            assert Math.abs(jumps.hatPhase[0] - 62*step) < 1e-6 : "Tap restarted a travelling particle";
            for (int i=0; i<24*fps; i++) jumps.advanceAllseeing(1f/fps, quiet);
            for (float phase : jumps.hatPhase) assert phase == 0 : "Particle remained after its jump";
        }
        PatternMotion active = new PatternMotion();
        active.advanceAlien(1f/60, hiHat);
        assert active.heights[MusicBands.H] == 1 && active.spreads[MusicBands.H] == 0;
        assert java.util.Arrays.equals(active.dotRadii,new float[]{3,3,6,3});
        assert active.centres[MusicBands.H] == 0;
    }
}
