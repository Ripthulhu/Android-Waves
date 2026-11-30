// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

public final class PlaybackSessionPolicyCheck {
    private static final String OUTPUT = """
              7. Port ID: 2916; I/O handle: 605; IOProfile name:a2dp output; Latency: 10; 0x40000 (AUDIO_OUTPUT_FLAG_SPATIALIZER)
                 AUDIO_FORMAT_PCM_32_BIT; 48000; Channel mask: 0x3
                 Devices: {AUDIO_DEVICE_OUT_BLUETOOTH_A2DP, @:00:00:00:00:00:00}
               - AudioTrack clients (1):
                  1. Port ID: 2979; Session ID: 7801; uid 10253; State: Active
                     AUDIO_FORMAT_PCM_16_BIT; 48000; Channel mask: 0x3
                     Attributes: { Content type: AUDIO_CONTENT_TYPE_MUSIC Usage: AUDIO_USAGE_MEDIA Source: AUDIO_SOURCE_INVALID Flags: 0xa00 Tags:  }
               - AudioTrack active (stream) clients (1):
                  id 1: Port ID: 2979; Session ID: 7801; uid 10253; State: Active
                     AUDIO_FORMAT_PCM_16_BIT; 48000; Channel mask: 0x3
            """;

    public static void main(String[] args) {
        String policy = " Outputs (1):\n" + OUTPUT + " Inputs (1):\n";
        check(policy, true);
        check(" Outputs (2):\n" + OUTPUT
                + "  8. Port ID: 2918; I/O handle: 613; Latency: 10; 0x0000 (AUDIO_OUTPUT_FLAG_NONE)\n"
                + " Inputs (0):\n", true);
        check(OUTPUT, false);
        check(policy.replace(" Inputs (1):", ""), false);
        check(policy.replace("Outputs (1)", "Outputs (2)"), false);
        check(policy.replace("AUDIO_DEVICE_OUT_BLUETOOTH_A2DP", "AUDIO_DEVICE_OUT_SPEAKER"), false);
        check(policy.replace("00:00:00:00:00:00}", "00:00:00:00:00:00;AUDIO_DEVICE_OUT_SPEAKER, @:}"), false);
        check(policy.replace("AUDIO_OUTPUT_FLAG_SPATIALIZER", "AUDIO_OUTPUT_FLAG_COMPRESS_OFFLOAD"), false);
        check(policy.replace("State: Active", "State: Inactive"), false);
        check(policy.replace("uid 10253", "uid 110253"), false);
        check(policy.replace("AUDIO_USAGE_MEDIA", "AUDIO_USAGE_VOICE_COMMUNICATION"), false);
        check(policy.replace("Flags: 0xa00", "Flags: 0x"), false);
        check(policy.replaceAll("(?m)^         Attributes: .*\\R", ""), false);
        check(" Outputs (2):\n" + OUTPUT + OUTPUT + " Inputs (1):\n", false);
        for (String flag : new String[]{"0x2", "0x400", "0x1000", "0x2000", "0x10000", "0x80000000"}) {
            check(policy.replace("0xa00", flag), false);
        }
        System.out.println("Playback session policy passed");
    }

    private static void check(String dump, boolean expected) {
        if (PlaybackSessionPolicy.permits(dump, 10253, 7801) != expected) {
            throw new AssertionError("Unexpected eligibility for audio policy:\n" + dump);
        }
    }
}
