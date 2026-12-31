// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import android.content.Context;
import android.hardware.input.InputManager;
import android.os.Handler;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import java.util.function.Consumer;
import static org.lgxmb.wallpaper.WallpaperSettings.*;

/** Only a focused Waves activity dispatches input here. Windows belonging to the launcher are never observed. */
final class ControllerInput implements InputManager.InputDeviceListener {
    enum Action {
        LEFT(0), RIGHT(1), UP(2), DOWN(3), NEXT(-1), NEXT_SCENE(-1), PREVIOUS_SCENE(-1);
        final int wind;
        Action(int wind) { this.wind = wind; }
    }
    private final InputManager manager;
    private final Handler main;
    private final WaveRenderHost host;
    private final Consumer<Action> action;
    private final SparseArray<Pad> pads = new SparseArray<>();
    private boolean active;
    private int mode;
    private long focusedAt;
    private Action last;
    private int lastId;
    private long lastTime;
    private float right, up;
    volatile ControllerSensors.Device sensorDevice;

    ControllerInput(Context context, WaveRenderHost host, Consumer<Action> action) {
        this.manager = context.getSystemService(InputManager.class);
        main = new Handler(context.getMainLooper());
        this.host = host;
        this.action = action;
    }

    void setMode(int next) {
        if (mode == next) return;
        mode = next;
        for (int i = 0; i < pads.size(); i++) pads.valueAt(i).resetLook();
        selectStick();
    }

    void focus(boolean enabled) {
        if (active == enabled) return;
        active = enabled;
        if (active) {
            focusedAt = SystemClock.uptimeMillis();
            manager.registerInputDeviceListener(this, null);
            for (int id : manager.getInputDeviceIds()) onInputDeviceAdded(id);
            host.setController(this);
        } else {
            host.setController(null);
            manager.unregisterInputDeviceListener(this);
            pads.clear();
            sensorDevice = null;
            last = null;
            selectStick();
        }
    }

    private static boolean gamepad(InputDevice device) {
        return device != null && (device.supportsSource(InputDevice.SOURCE_GAMEPAD)
                || device.supportsSource(InputDevice.SOURCE_JOYSTICK));
    }

    @Override public void onInputDeviceAdded(int id) {
        if (!active) return;
        InputDevice device = manager.getInputDevice(id);
        if (gamepad(device)) pad(id, device);
    }

    @Override public void onInputDeviceRemoved(int id) {
        if (!active) return;
        pads.remove(id);
        if (lastId == id) last = null;
        selectStick();
        if (sensorDevice != null && sensorDevice.id() == id) {
            sensorDevice = null;
            for (int i = 0; i < pads.size(); i++) {
                ControllerSensors.Device candidate = pads.valueAt(i).sensor;
                if (candidate != null) {
                    sensorDevice = candidate;
                    break;
                }
            }
        }
    }

    @Override public void onInputDeviceChanged(int id) {
        onInputDeviceRemoved(id);
        onInputDeviceAdded(id);
    }

    private Pad pad(int id, InputDevice device) {
        Pad existing = pads.get(id);
        if (existing != null) return existing;
        Pad pad = new Pad(device);
        pads.put(id, pad);
        if (gamepad(device)) WaveRenderHost.SENSOR_WORKER.execute(() -> {
            ControllerSensors.Device found = ControllerSensors.discover(device);
            if (found != null) main.post(() -> {
                // Focus, disconnect or a recycled device ID can invalidate the probe.
                if (pads.get(id) != pad) return;
                pad.sensor = found;
                if (sensorDevice == null) sensorDevice = found;
            });
        });
        return pad;
    }

    private void emit(int id, Action command, long time) {
        // A remapper can echo the same physical press through a second device.
        if (last == command && lastId != id && time >= lastTime && time - lastTime < 35) return;
        last = command;
        lastId = id;
        lastTime = time;
        action.accept(command);
    }

    boolean key(KeyEvent event, boolean navigatingUi) {
        if (!active || navigatingUi || !(event.isFromSource(InputDevice.SOURCE_GAMEPAD)
                || event.isFromSource(InputDevice.SOURCE_JOYSTICK) || gamepad(event.getDevice()))) return false;
        Action command = switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_R1 -> Action.NEXT_SCENE;
            case KeyEvent.KEYCODE_BUTTON_L1 -> Action.PREVIOUS_SCENE;
            case KeyEvent.KEYCODE_BUTTON_A -> Action.NEXT;
            case KeyEvent.KEYCODE_DPAD_LEFT -> Action.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT -> Action.RIGHT;
            case KeyEvent.KEYCODE_DPAD_UP -> Action.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN -> Action.DOWN;
            default -> null;
        };
        if (command == null) return false;
        Pad pad = pad(event.getDeviceId(), event.getDevice());
        int bit = command.wind < 0 ? 0 : 1 << command.wind;
        if (event.getAction() == KeyEvent.ACTION_UP) pad.keys &= ~bit;
        if (event.getAction() == KeyEvent.ACTION_DOWN && !event.isCanceled()
                && event.getRepeatCount() == 0 && event.getDownTime() >= focusedAt) {
            pad.keys |= bit;
            if (!pad.hatMatches(command)) emit(event.getDeviceId(), command, event.getEventTime());
        }
        return true;
    }

    boolean motion(MotionEvent event, boolean navigatingUi) {
        if (!active || !event.isFromSource(InputDevice.SOURCE_JOYSTICK)
                || event.getActionMasked() != MotionEvent.ACTION_MOVE) return false;
        int id = event.getDeviceId();
        Pad pad = pad(id, event.getDevice());
        boolean usingStick = pad.x != 0 || pad.y != 0 || pad.right != 0 || pad.up != 0;
        int count = event.getHistorySize();
        for (int i = 0; i <= count; i++) {
            int sample = i == count ? -1 : i;
            long time = sample < 0 ? event.getEventTime() : event.getHistoricalEventTime(sample);
            if (time < focusedAt) continue;
            float x = axis(event, MotionEvent.AXIS_X, sample);
            float y = axis(event, MotionEvent.AXIS_Y, sample);
            if (x*x + y*y <= ControllerMotion.DEAD_ZONE * ControllerMotion.DEAD_ZONE) {
                // A drifting stick must not swallow D-pad navigation on the next event either.
                x = y = 0;
                pad.lookArmed = true;
            }
            if (mode == MUSIC_CANYON && pad.lookArmed) {
                pad.right = x;
                pad.up = -y;
            }
            int h = latch(axis(event, pad.axisX, sample), pad.x);
            int v = latch(axis(event, pad.axisY, sample), pad.y);
            usingStick |= h != 0 || v != 0 || x != 0 || y != 0;
            int hatX = latch(axis(event, MotionEvent.AXIS_HAT_X, sample), pad.hatX);
            int hatY = latch(axis(event, MotionEvent.AXIS_HAT_Y, sample), pad.hatY);
            if (hatX == 0 && hatY == 0) pad.hatArmed = true;
            Action direction = pad.hatArmed ? direction(hatX, hatY, pad.hatX, pad.hatY) : null;
            if (!navigatingUi && direction != null && (pad.keys & (1 << direction.wind)) == 0)
                emit(id, direction, time);
            if (mode == MUSIC_CANYON && pad.stepArmed) {
                Action step = direction(h, v, pad.x, pad.y);
                if (step != null && step != direction) emit(id, step, time);
            }
            if (h == 0 && v == 0) pad.stepArmed = true;
            pad.x = h;
            pad.y = v;
            pad.hatX = hatX;
            pad.hatY = hatY;
        }
        selectStick();
        // Android synthesizes D-pad keys for unhandled joystick events.
        return !navigatingUi || usingStick;
    }

    private static float axis(MotionEvent event, int axis, int sample) {
        if (axis < 0) return 0;
        float value = sample < 0 ? event.getAxisValue(axis) : event.getHistoricalAxisValue(axis, sample);
        return Float.isFinite(value) ? value : 0;
    }

    static int latch(float value, int held) {
        int scaled = (int) (value * 128);
        if (Math.abs(scaled) >= 70) return scaled > 0 ? 1 : -1;
        return Math.abs(scaled) < 66 ? 0 : held;
    }

    private static Action direction(int x, int y, int priorX, int priorY) {
        if (y != 0 && y != priorY) return y < 0 ? Action.UP : Action.DOWN;
        if (x != 0 && x != priorX) return x < 0 ? Action.LEFT : Action.RIGHT;
        return null;
    }

    private synchronized void selectStick() {
        right = up = 0;
        for (int i = 0; i < pads.size(); i++) {
            Pad p = pads.valueAt(i);
            if (p.right * p.right + p.up * p.up > right * right + up * up) {
                right = p.right;
                up = p.up;
            }
        }
    }

    synchronized void readStick(ControllerMotion motion) {
        motion.stick(right, up);
    }

    private static final class Pad {
        ControllerSensors.Device sensor;
        final int axisX, axisY;
        int x, y, hatX, hatY, keys;
        float right, up;
        boolean lookArmed, stepArmed, hatArmed;

        Pad(InputDevice device) {
            // A physical pad can be held when focus returns. Virtual events may
            // only report the press and release, with no initial axis state.
            stepArmed = hatArmed = !gamepad(device);
            // Some pads put unsigned triggers on Z/RZ. Only trust a centered pair.
            if (!gamepad(device) || (signed(device, MotionEvent.AXIS_Z) && signed(device, MotionEvent.AXIS_RZ))) {
                axisX = MotionEvent.AXIS_Z;
                axisY = MotionEvent.AXIS_RZ;
            } else if (signed(device, MotionEvent.AXIS_RX) && signed(device, MotionEvent.AXIS_RY)) {
                axisX = MotionEvent.AXIS_RX;
                axisY = MotionEvent.AXIS_RY;
            } else {
                axisX = axisY = -1;
            }
        }

        private static boolean signed(InputDevice device, int axis) {
            InputDevice.MotionRange range = device.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK);
            return range != null && range.getMin() < 0 && range.getMax() > 0;
        }

        void resetLook() {
            lookArmed = false;
            right = up = 0;
        }

        boolean hatMatches(Action command) {
            return switch (command) {
                case LEFT -> hatX < 0;
                case RIGHT -> hatX > 0;
                case UP -> hatY < 0;
                case DOWN -> hatY > 0;
                default -> false;
            };
        }
    }
}
