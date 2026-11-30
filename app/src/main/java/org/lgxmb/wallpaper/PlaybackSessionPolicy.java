// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PlaybackSessionPolicy {
    private static final Pattern OUTPUTS = Pattern.compile(" Outputs \\(([0-9]+)\\):");
    private static final Pattern INPUTS = Pattern.compile(" Inputs \\([0-9]+\\):");
    private static final Pattern OUTPUT = Pattern.compile(
            "  [0-9]+\\. Port ID: [0-9]+; I/O handle: [0-9]+; (?:IOProfile name:.*; )?"
                    + "Latency: [0-9]+; 0x[0-9a-fA-F]+ \\(([^)]+)\\)");
    private static final Pattern DEVICE = Pattern.compile(
            "     Devices: \\{AUDIO_DEVICE_OUT_BLUETOOTH_A2DP(?:_HEADPHONES|_SPEAKER)?, @:[0-9a-fA-F:]*\\}");
    private static final Pattern TRACK = Pattern.compile(
            "      [0-9]+\\. Port ID: [0-9]+; Session ID: ([0-9]+); uid ([0-9]+); State: (Active|Inactive)");
    private static final Pattern ATTRIBUTES = Pattern.compile(
            "         Attributes: \\{ Content type: AUDIO_CONTENT_TYPE_\\w+ Usage: AUDIO_USAGE_MEDIA "
                    + "Source: AUDIO_SOURCE_(?:INVALID|DEFAULT) Flags: 0x([0-9a-fA-F]{1,8}) Tags: .*\\}");
    // AUDIO_FLAG_LOW_LATENCY, DEEP_BUFFER, MUTE_HAPTIC, CONTENT_SPATIALIZED, NEVER_SPATIALIZE.
    private static final int ALLOWED_ATTRIBUTES = 0xcb00;

    private PlaybackSessionPolicy() {}

    // shortcut: the Android 17 policy dump has no stable client format, add verified formats as needed.
    static boolean permits(String dump, int uid, int sessionId) {
        int expectedOutputs = -1;
        int outputs = 0;
        boolean spatializer = false;
        boolean bluetooth = false;
        boolean track = false;
        boolean seen = false;
        boolean eligible = false;
        try {
            for (String line : dump.split("\\R")) {
                if (expectedOutputs < 0) {
                    Matcher start = OUTPUTS.matcher(line);
                    if (start.matches()) expectedOutputs = Integer.parseInt(start.group(1));
                    continue;
                }
                if (INPUTS.matcher(line).matches()) return outputs == expectedOutputs && eligible;
                Matcher output = OUTPUT.matcher(line);
                if (output.matches()) {
                    outputs++;
                    spatializer = output.group(1).equals("AUDIO_OUTPUT_FLAG_SPATIALIZER");
                    bluetooth = false;
                    track = false;
                    continue;
                }
                if (line.startsWith("     Devices:")) {
                    bluetooth = DEVICE.matcher(line).matches();
                    continue;
                }
                Matcher client = TRACK.matcher(line);
                if (client.matches()) {
                    track = Integer.parseInt(client.group(1)) == sessionId;
                    if (track) {
                        if (seen || !spatializer || !bluetooth || !client.group(3).equals("Active")
                                || Integer.parseInt(client.group(2)) != uid) return false;
                        seen = true;
                    }
                    continue;
                }
                if (!track || !line.startsWith("         Attributes:")) continue;
                Matcher attributes = ATTRIBUTES.matcher(line);
                if (eligible || !attributes.matches()
                        || (Integer.parseUnsignedInt(attributes.group(1), 16) & ~ALLOWED_ATTRIBUTES) != 0) {
                    return false;
                }
                eligible = true;
            }
        } catch (NumberFormatException malformed) {
            return false;
        }
        return false;
    }
}
