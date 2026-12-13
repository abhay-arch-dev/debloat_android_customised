# debloat_android_customised

An Apple TV–style home screen for Android TV, plus debloating, built on
[cleanyourtv](https://github.com/Gathin23/cleanyourtv) (MIT). It runs on two TVs: a **Xiaomi Mi TV (MiTV-AXSO0,
Android TV 9)** and a **OnePlus TV (C00 "Cebu", Android TV 11)**.

Everything from upstream is still here (tools, safety rules, launcher). This fork adds a customised launcher,
a depth-effect theme, an Arcade app with two games, the exact debloat lists used on both TVs, and setup scripts.
The original README is [UPSTREAM-README.md](UPSTREAM-README.md).

![Depth clock Home on the Mi TV](my-setup/screenshots/mi-03-depth-clock-home.png)

## What changed, at a glance

| Area | Change |
|---|---|
| **Debloat** | Mi TV: 17 packages (Mi/Google telemetry, PatchWall, content rows, partner auto-installers, cleaner, preloads). OnePlus: 15 (HeyTap/OnePlus telemetry, OxygenPlay, recommendation rows, Relax, user guide, preloads). Disabled, never uninstalled; each TV has a restore script |
| **Depth clock** | A large thin clock and the date, centred on Home, drawn *between* the wallpaper and a cut-out of its foreground, so mountains and trees stand in front of the digits, like Apple's depth effect |
| **Greeting** | "GOOD MORNING, ABHAY" (`greeting_name`) |
| **Wallpapers** | 10 layered scenes drawn in code, each with a pixel-exact depth cut-out, grouped by morning / evening / night. A script turns your own photos into wallpapers, with an AI sky model making the cut-out |
| **Wallpaper picker** | Thumbnails and names instead of file names |
| **Wallpaper change** | Off, or every 30 min, 1, 2, 4 or 8 hours; changes crossfade over 2 s |
| **Clock size** | Seven sizes, from "Like the date" (12 %) to Large (140 %), with a live preview on your current wallpaper |
| **Clock position** | Left, Center (default) or Right |
| **Screensaver** | Home's wallpaper and big clock with the depth cut-out, a new picture every minute, a 3 s crossfade, the clock drifting only a few pixels to avoid burn-in |
| **Voice search** (OnePlus) | A 🎤 **Search** pill first in the top bar: OK starts Google Assistant listening, holding OK opens keyboard search |
| **Remote wake after auto-sleep** (Mi TV) | `remote_wake_guard`: the Bluetooth remote wakes the TV after the screensaver's sleep timer, not only after its own standby. [Details](#remote-wake-after-auto-sleep-mi-tv) |
| **Arcade** | A module-card app with two original games for the remote: **Synthwave Run** and **Super Over** |
| **Extras** | AdGuard Private DNS, storage clean-up, ADB closed afterwards |

## Screenshots

Taken from the TVs over ADB. The Wi-Fi name and the greeting name are blurred.

### Mi TV

| First launcher | Inputs menu |
|---|---|
| ![](my-setup/screenshots/mi-01-first-launcher.png) | ![](my-setup/screenshots/mi-02-inputs-menu.png) |

### OnePlus TV

| Voice search pill | Assistant listening |
|---|---|
| ![](my-setup/screenshots/oneplus-01-voice-search-pill.png) | ![](my-setup/screenshots/oneplus-02-assistant-listening.png) |

| Screensaver (depth clock, minute changes) | Small clock ("Clock size") |
|---|---|
| ![](my-setup/screenshots/oneplus-03-screensaver.png) | ![](my-setup/screenshots/oneplus-04-small-clock.png) |

### Arcade

| Arcade screen | Synthwave Run |
|---|---|
| ![](my-setup/screenshots/arcade-01-hub.png) | ![](my-setup/screenshots/arcade-02-synthwave-run.png) |

| Super Over | Bowled! |
|---|---|
| ![](my-setup/screenshots/arcade-03-super-over-intro.png) | ![](my-setup/screenshots/arcade-04-super-over-bowled.png) |

## Repository layout

```
launcher/                  the cleanyourtv launcher with this fork's changes (see "Launcher changes")
tools/, docs/, examples/   upstream, unchanged: ADB client, relay, disable/restore, theme push, safety checks
my-setup/
  theme-depth/             config.json, 10 scenes + cut-outs, make_wallpapers.py, make_photo_wallpapers.py
  arcade/                  the Arcade app (Synthwave Run, Super Over), plain Java, no network, ~117 KB
  tvs/xiaomi-mitv-axso0/   debloat list applied, in the 4 batches used
  tvs/oneplus-c00/         debloat list applied, in the 3 batches used
  build-and-install.sh     build the launcher and make it Home
  install-arcade.sh        build and install the Arcade
  restore.sh               undo one TV's debloat
  screenshots/
```

## Launcher changes

Everything new is switched off in `config.xml`'s defaults and turned on by `my-setup/theme-depth/config.json`,
so the upstream launcher behaves as before without the theme.

| File | What it does |
|---|---|
| `DepthClock.java` | The big date and clock: size (`clock_scale`), position (`clock_align`), a fade as the grid scrolls, a drift for the screensaver |
| `WallpaperPlayer.java` | Draws each picture's `NAME.fg.png` cut-out above the clock; crossfades between pictures; has its own interval and collection, so the screensaver keeps its own place |
| `WallpaperRotation.java` | Leaves `*.fg.png` cut-outs out of the rotation |
| `DepthScene.java` | Screensaver and idle clock: wallpaper, clock and cut-out, a new picture every minute |
| `ClockDream.java`, `ClockActivity.java` | Use `DepthScene` when `screensaver_depth` is on |
| `ClockSizeDialog.java` | Clock size picker with a live preview on the current wallpaper |
| `WallpaperThumbs.java` | Thumbnails and captions in the Wallpaper picker, decoded small in the background (< 1 MB) |
| `LauncherSettingsActivity.java` | New rows: Wallpaper change, Clock size, Clock position |
| `VoiceSearch.java`, `ic_mic.xml` | The Search pill: `ACTION_ASSIST` with Assistant's voice flag, falling back to voice and global search |
| `RemoteWakeGuard.java` | `remote_wake_guard`, for the Mi TV: Bluetooth off 15 s before the sleep timer, back on at wake (see below) |
| `MainActivity.java`, `Config.java`, layouts, manifest `<queries>` | Wiring and the new keys |

New theme keys: `depth_clock`, `voice_search_pill`, `screensaver_depth`, `remote_wake_guard`. New on-TV settings: `wallpaper_interval`,
`clock_scale`, `clock_align` (and the existing `wallpaper_choice`).

Built with JDK 17, SDK 34, `assembleRelease lintRelease`, zero lint errors. The APK is about 596 KB, a little
over upstream's 576 KB size gate, which only matters for contributions back to cleanyourtv.

## Remote wake after auto-sleep (Mi TV)

**Problem:** on the Xiaomi MiTV-AXSO0 (Android 9, Amlogic), after the screensaver's sleep timer
(`settings put secure sleep_timeout 1800000`) the remote's power button did nothing; only the TV's own button
brought it back, as a full restart.

**Cause**, read from the firmware's `services.vdex` and the logs: the remote's power key asks for Xiaomi's
standby (sleep reason 100). `PowerManagerService.enterSTR` then **turns Bluetooth off and waits for it** before
suspending, and Bluetooth shut down that way leaves the Bluetooth chip listening for the remote's power key. The
sleep timer uses Android's ordinary sleep, which leaves Bluetooth on, and the firmware force-suspends the chip 3 s
later whatever wake locks are held, so the remote is cut off. Apps cannot ask for reason 100, and Xiaomi's own
Settings → Timer shuts the TV down instead.

**Fix:** `remote_wake_guard` (off by default; add `"remote_wake_guard": true` to the Mi TV's theme only):
- The screensaver works out when the sleep timer fires (`sleep_timeout - screen_off_timeout` after it starts) and
  switches Bluetooth off **15 s before**, so it is fully off before the suspend, as Xiaomi's standby does.
- Any other screen-off without Xiaomi's standby also switches Bluetooth off (this one can lose the race with the
  3 s suspend). Xiaomi's standby itself (`sys.mitv.sysnode=suspend`) is left alone.
- Bluetooth comes back on when the screen comes on, or if a key is pressed in those last 15 s. Bluetooth you turned
  off yourself stays off.
- Trade-off: a remote press in the last 15 s before the auto-sleep is not received.
- Needs `BLUETOOTH`, `BLUETOOTH_ADMIN` (up to Android 11) and `WAKE_LOCK`; does nothing above Android 11.

Tested on the Mi TV through the real screensaver → sleep-timer path: Bluetooth fully off 13.5 s before the
suspend, the remote woke the TV without a restart, and Bluetooth and the remote reconnected. Don't turn it on for
the OnePlus TV or other sets, whose remotes wake them with Bluetooth on.

## The depth effect

Every wallpaper `NN-name.jpg` can come with an `NN-name.fg.png`: the same picture, transparent wherever the sky is.
The launcher stacks wallpaper → clock → cut-out. A picture without a cut-out shows the clock in front.

- **Drawn scenes** (`make_wallpapers.py`): lakes, ranges, dunes, coast and peaks in dawn, dusk and night light,
  drawn with NumPy and Pillow. The script knows which layers are near, so the cut-out is exact. CC0.
- **Your own photos** (`make_photo_wallpapers.py`): crops to 1920×1080, darkens the top bar, the dock and, on
  bright photos, a soft halo behind the clock. It then makes a cut-out with the
  [U²-Net sky segmentation model](https://huggingface.co/JianyuanWang/skyseg) (176 MB, not in the repo:
  download `skyseg.onnx` into `my-setup/theme-depth/`). Like Apple's, the cut-out is kept only when the scenery
  hides 5–45 % of the digits; otherwise the clock sits in front.

```bash
cd my-setup/theme-depth
python3 -m venv .venv && .venv/bin/pip install pillow numpy onnxruntime
.venv/bin/python make_wallpapers.py            # the 10 drawn scenes
mkdir photos   # put photos here, list them in PHOTOS inside make_photo_wallpapers.py
.venv/bin/python make_photo_wallpapers.py
```

Then add the new names to `wallpaper_moods` in `config.json` and push the theme (below).

## The Arcade

A separate app (`com.home.arcade`) that shows as an **Arcade** card on Home, using the launcher's module-card
contract. Both games are original and drawn in code, with no assets, network or ads. They use about 25 MB of RAM.

- **Synthwave Run**: a neon highway in pseudo-3D. Left/Right change lane, Up jumps over cyan barriers, pink blocks
  mean change lane, gold orbs are points. The speed keeps rising, and the best score is saved.
- **Super Over**: cricket, seen from behind the batter. Chase 13–22 runs in 6 balls with 2 wickets. Left/Right aim
  off side, straight or leg side, Up toggles a lofted shot, and OK swings as the ball arrives. Timing decides fours,
  sixes, catches and bowled. Wins are counted.

## Setting up a TV

Follow upstream's [PROMPT.md](PROMPT.md) safety rules: back up first, disable in small batches, never touch the
TV's core packages, and close ADB at the end.

```bash
python3 -m venv tools/venv && tools/venv/bin/pip install -r tools/requirements.txt
export TV_HOST=<tv ip>          # or run tools/relay.py <tv ip> and use TV_HOST=127.0.0.1 TV_PORT=15555
tools/disable.sh my-setup/tvs/oneplus-c00/batches/b1-telemetry.txt    # one batch at a time, screenshot between
# set live_tv_package / hidden_apps / dock_apps for your TV in launcher/app/src/main/res/values/config.xml
my-setup/build-and-install.sh
tools/theme.sh my-setup/theme-depth
my-setup/install-arcade.sh
```

Optional:

- **Ad-blocking DNS:** `settings put global private_dns_specifier dns.adguard-dns.com` then
  `settings put global private_dns_mode hostname`. It doesn't block YouTube ads. Undo with `private_dns_mode opportunistic`.
- **Screensaver:** make it the system screensaver with
  `settings put secure screensaver_components com.gathin.tvhome/.ClockDream`.
- **Undo the debloat:** `my-setup/restore.sh tvs/oneplus-c00`.

Per-TV values:

| | Mi TV MiTV-AXSO0 | OnePlus C00 Cebu |
|---|---|---|
| Android | 9 (SDK 28), PI.6036, 720p, 1 GB | 11 (SDK 30), RTM8.240401.135, 1080p, 1.8 GB |
| `live_tv_package` | `com.android.tv` | `com.heytap.tv.livetv` |
| Remote's gear button | – | keycode 82 → quick settings panel (`settings_key_keycodes`) |
| Voice search pill | off | on |
| Notes | `set_auto_play` unset, so power-on lands on Home | Assistant must stay enabled for the Search pill |

## Credits and licences

- [cleanyourtv](https://github.com/Gathin23/cleanyourtv) by Gathin23 and contributors: the launcher, tools and
  procedure this builds on (MIT, see [LICENSE](LICENSE)).
- Outfit font (SIL OFL, `launcher/FONT-LICENSE-OFL.txt`, `my-setup/arcade/FONT-LICENSE-OFL.txt`).
- The 10 drawn scenes and the Arcade graphics are original and generated in code.
- The photos used on the TVs themselves are not in this repo.
- Changes in this fork by Abhay, built with Claude Code.
