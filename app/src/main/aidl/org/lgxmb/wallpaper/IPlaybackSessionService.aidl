// SPDX-License-Identifier: GPL-3.0-or-later
package org.lgxmb.wallpaper;

interface IPlaybackSessionService {
    int findSession(int userId) = 0;
    oneway void destroy() = 16777114;
}
