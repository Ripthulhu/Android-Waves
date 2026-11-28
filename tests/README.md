# Renderer checks

Use JDK 21, Node 20 or newer, and Android SDK 37.0. Set `ANDROID_HOME` to the SDK directory. Check out LG-XMB at the revision pinned in [Build APK](../.github/workflows/build.yml).

```sh
bash tools/check.sh /path/to/LG-XMB
npm ci --prefix /path/to/LG-XMB --ignore-scripts --no-audit --no-fund
PLAYWRIGHT_EXECUTABLE_PATH="$(command -v google-chrome)" node tests/visual-players.cjs /path/to/LG-XMB
```
