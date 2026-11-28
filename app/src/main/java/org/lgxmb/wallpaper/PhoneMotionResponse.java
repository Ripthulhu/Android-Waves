/* LG-XMB, 2026. SPDX-License-Identifier: GPL-3.0-or-later */
package org.lgxmb.wallpaper;

/** Optional Android wave effect, independent of the controller-driven particle simulation. */
final class PhoneMotionResponse {
    private boolean enabled;
    private float strength, targetX, targetY, targetShake, x, y, shake, agitation;
    float waveX, waveY, waveShake;

    void configure(boolean enabled, float strength) {
        this.strength = Float.isFinite(strength) ? Math.max(0, Math.min(1, strength)) : 0;
        this.enabled = enabled && this.strength > 0;
        if (!this.enabled) reset();
    }

    void setInput(float tiltX, float tiltY, float movement) {
        if (!enabled || !Float.isFinite(tiltX) || !Float.isFinite(tiltY) || !Float.isFinite(movement)) return;
        targetX = Math.max(-1, Math.min(1, tiltX));
        targetY = Math.max(-1, Math.min(1, tiltY));
        targetShake = Math.max(0, Math.min(1, movement));
    }

    void recenter() {
        targetX = targetY = targetShake = x = y = shake = 0;
    }

    void reset() {
        targetX = targetY = targetShake = x = y = shake = agitation = 0;
        waveX = waveY = waveShake = 0;
    }

    void advance(float seconds) {
        if (!enabled || !(seconds > 0) || !Float.isFinite(seconds)) return;
        float dt = Math.min(.1f, seconds), blend = 1 - (float) Math.exp(-12 * dt);
        float oldX = x, oldY = y;
        x += (targetX - x) * blend;
        y += (targetY - y) * blend;
        shake += (targetShake - shake) * blend;
        if (Math.abs(targetX - x) < .0001f) x = targetX;
        if (Math.abs(targetY - y) < .0001f) y = targetY;
        if (Math.abs(targetShake - shake) < .0001f) shake = targetShake;
        // Express filtered tilt changes per 60 Hz host interval, independent
        // of render rate. The phone's bounded shake envelope supplies Z energy.
        double dx = (x - oldX) / (60 * dt), dy = (y - oldY) / (60 * dt);
        float movement = (float) Math.min(.6, ParticleSimulation.agitation((float) dx, (float) dy, shake * .08f));
        // A movement excites the scene briefly; a held pose supplies no more energy.
        float response = 1 - (float) Math.exp(-dt / (movement > agitation ? .08f : .65f));
        agitation += (movement - agitation) * response;
        if (agitation < .0001f) agitation = 0;
        waveX = Math.max(-1, Math.min(1, (float) dx * 8)) * strength;
        waveY = Math.max(-1, Math.min(1, (float) dy * 8)) * strength;
        waveShake = agitation / .6f * strength;
    }

    float speed() { return 1 + .75f * waveShake; }

}
