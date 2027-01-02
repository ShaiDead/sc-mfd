# SC MFD — Unofficial Star Citizen Companion

> **AI-generated project:** This entire project — the Android app, the Windows PC companion, the tests, and the documentation — is completely AI-generated. It is an unofficial community project for Star Citizen Alpha 5.0 and is not affiliated with Cloud Imperium Games.

SC MFD turns an Android phone into a second screen and control panel for Star Citizen. It shows player and ship telemetry and sends control actions when you tap a button.

- **Windows companion** (`ScMfdCompanion.exe`): a system-tray app written in C# for .NET 8. It reads the game's local telemetry API and sends actions back to the game.
- **Android app** (`scmfd.apk`): a landscape app written in Kotlin with Jetpack Compose, connected to the companion over the local network.

This documentation covers version **1.2.7** (Android versionCode 10).

> **Disclaimer:** SC MFD is an unofficial, fan-made project. It is not endorsed by or affiliated with the Cloud Imperium or Roberts Space Industries group of companies. Star Citizen, Roberts Space Industries and Cloud Imperium are trademarks of Cloud Imperium Rights LLC. All rights to the game and its content belong to their respective owners.

## Download

Get both files from the [latest release](https://github.com/ShaiDead/sc-mfd/releases/latest):

- **`scmfd.apk`** — the Android app (Android 8.0 or newer).
- **`scmfd-companion-win-x64.zip`** — the Windows PC companion (64-bit Windows, no separate .NET installation required).

After downloading, follow [Installation and first run](#installation-and-first-run) to set up and pair the app.

## Screenshots

Rendered from the Android app (Ship: v1.2.7; Mining: v1.2.6; On Foot and Custom Controls: v1.2.3; default text size, demo mode, ASUS ROG Phone 5 landscape layout):

| Ship | On Foot |
| --- | --- |
| ![Ship telemetry and quick controls](docs/screenshots/ship.jpg) | ![On Foot vitals and suit actions](docs/screenshots/on-foot.jpg) |

| Custom Controls | Mining Calculator |
| --- | --- |
| ![Customizable controls grid](docs/screenshots/controls.jpg) | ![Alpha 5.0 mining and refinery calculator](docs/screenshots/mining.jpg) |

## Requirements

- A 64-bit Windows PC running **Star Citizen Alpha 5.0**, with telemetry and telemetry actions enabled. The released companion is self-contained, so it does not need a separate .NET installation.
- An **Android 8.0 (API 26) or newer** phone on the same local network as the PC. The camera is needed only to scan the pairing QR code.
- The phone layout is tuned for an **ASUS ROG Phone 5** in landscape (2448×1080, up to 144 Hz), in immersive full screen.

## Features

The phone has these tabs: **ON FOOT**, **SHIP**, **SHIP INFO**, **CONTROLS**, **EMOTES**, **STATS**, **MINING**, **LOG**, and **SETTINGS**.

### On foot and ship

- **ON FOOT**: health, oxygen, hunger, thirst, heart rate, body and external temperature, gravity, atmosphere, radiation, location, jurisdiction, armistice status, CrimeStat, and the tracked contract. Quick buttons for mobiGlas, StarMap, flashlight, helmet, and visor wipe.
- **SHIP**: shields by side, hull, pilot health, speed, altitude, heading, vertical speed, G-force, landing gear, hydrogen and quantum fuel, boost, quantum drive status, and ship controls. **VTOL** is highlighted when deployed or deploying. **Ports** toggles the locks on ship component ports.
- **Auto-switch**: when you sit down in a vehicle, the app switches from **ON FOOT** to **SHIP**; when you get out on foot or into EVA, it switches back. This only happens while one of those two tabs is open. It is enabled by default.

### Controls and emotes

- **CONTROLS**: tap **Edit** to customize the layout. You can add, remove, and reorder buttons, rename them, choose colors and icons, and move buttons between pages. You can also add, rename, reorder, and delete pages: up to 12 pages with 60 buttons each. Buttons can only use actions from the allowed action list.
- The layout is saved automatically on the phone. There is one layout, not separate layouts per ship.
- **More** offers **Export to file…**, **Share layout…**, **Import from file…**, **Import pasted JSON…**, **Restore default layout**, and **Browse all actions**. Imports are checked against the allowed actions and replace the current layout only after confirmation.
- **EMOTES**: 34 bundled emotes, grouped into categories, with search and saved favorites.

### Ship overview, quantum countdown, and landing helper

**SHIP INFO** combines three panels:

- **Ship overview**: doors, port locks, lights, and landing gear. The game does not report component-port lock state, so **Port Locks** sends `v_toggle_all_portlocks` and estimates the state from your presses, restoring the previous state if the game rejects the action. Tap a tile to toggle it. A tile is disabled if its action is not in the current allowed action list. Door-lock actions remain available in the full Controls list and in custom controls.
- **Quantum travel**: destination and countdown to arrival while traveling, or the aligning state beforehand.
- **Landing helper**: altitude (radar altitude above terrain, or altitude above sea level if radar altitude is unavailable), speed, and landing gear. It warns when the ship is airborne below the configured altitude with the gear retracted or retracting.

### Session statistics

**STATS** shows aUEC earned and spent, estimated contracts, play time, and deaths for the current session, plus a history of up to 500 previous sessions. A session ends when the game returns to the main menu, when you end it, or when the app process starts again.

- aUEC earned is the sum of observed increases in your balance.
- Contracts are **estimated**: the game provides no contract-completion event. The app counts a tracked contract disappearing or changing when your balance increases within 10 seconds before or after it.
- Play time counts only while the phone receives in-game player telemetry.
- Phone demo data and PC simulator data are shown separately and are not saved to the real history.

### Mining and refinery calculator

**MINING** works offline. Choose an ore, raw amount in SCU, refinery station, and refining method to estimate refined output and sale value. You can enter refining time and cost, override values, compare stations and methods, and look up ore quality tiers.

The bundled data contains 28 ores, 20 refinery stations, and 9 refining methods. It is labeled **Alpha 5.0, data as of 2027-01-02**, from UEX Corp and the Star Citizen Wiki. Individual prices and station bonuses carry their own report dates. Refined output = raw SCU × method yield × (1 + station bonus).

**Best refineries for <ore>** ranks stations by their bonus for the selected ore. Filter by **All**, **Stanton**, **Pyro**, or **Nyx**, and tap a station to use it for the calculation. Missing data is shown as **—**. The ranking uses an offline snapshot downloaded on 2027-01-02 from the [UEX Corp refinery yields API](https://api.uexcorp.uk/2.0/refineries_yields), supplemented by the Star Citizen Wiki pages on [Refining](https://starcitizen.tools/Refining) and [Ore quality](https://starcitizen.tools/Ore_quality).

### Alerts

**All alert sounds play on the PC companion only**, through the PC's default audio output, including headphones connected to the PC. The phone never plays alert sounds. PC sounds work while the companion is in the system tray and when no phone is connected.

| Alert | When it triggers | On the phone |
|---|---|---|
| Low HP warning | Player HP below 50% | Amber banner and border, vibration |
| Critical HP | Player HP below 25% | Red banner and border, vibration |
| CrimeStat | CrimeStat increases or decreases | Message and vibration |
| Armistice | Entering or leaving an armistice zone | Message and vibration |
| Quantum arrival | Quantum travel ends in arrival | Message, vibration, and screen flash |
| Gear up | Ship is low with landing gear up | Warning, vibration, and screen flash |

Each type of PC sound can be switched on or off separately in the companion. Low HP refers to the player only, not ship shields. A quantum travel abort does not trigger the arrival alert. HP alerts sound once per threshold and re-arm after HP recovers 5 percentage points above that threshold.

By default, the PC companion plays pre-rendered English female voice callouts with a subtle ship-computer effect. In **PC Sound Alerts**, choose **Voice (ship computer)** (default) or **Classic tones**. Both modes keep the same alert queue, priority for critical HP, cooldowns, volume, and test buttons.

The voice callouts were generated with Piper TTS using the `en_US-ljspeech-medium` voice model and the public-domain LJ Speech dataset. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for credits and licenses. They can be rebuilt with `tools/voice/build_voice_alerts.py`.

### Log and demo modes

- **LOG**: connection changes, game events, action results, alerts, and optional `Game.log` entries about kills and destroyed vehicles.
- **Demo Mode (Simulated Data)** on the phone works without a PC. It is on at first launch.
- **Simulator Mode (synthetic telemetry — no game required)** in the PC companion sends simulated telemetry to a paired phone.

## Installation and first run

### 1. Enable telemetry in Star Citizen

1. Launch Star Citizen and open **Options → Comms, FOIP, VR & Head Tracking**.
2. Set **Local Services Access** to **Local Only**.
3. Set **Game Telemetry** to **Yes**.
4. Set **Game Telemetry Actions** to **Yes**.
5. Copy the telemetry passphrase shown there.

### 2. Start the Windows companion

1. Extract all of `scmfd-companion-win-x64.zip` to a permanent folder, for example `C:\Tools\ScMfdCompanion`. The zip contains `ScMfdCompanion.exe` and two `.pdb` debugging files.
2. Run `ScMfdCompanion.exe`. Only one copy can run at a time.
3. If Windows Firewall asks, allow `ScMfdCompanion.exe` on **Private** networks. This allows the phone to reach inbound TCP port **29430**.
4. Paste the passphrase into **Game Telemetry Passphrase (stored encrypted with Windows DPAPI):** and click **Save & Connect**. This also saves the `Game.log` path.
5. The companion waits for Star Citizen to start and connects to it automatically.

Closing the companion window hides it to the system tray. To quit, right-click the tray icon and choose **Exit SC MFD Companion**.

### 3. Install the Android app

1. Transfer `scmfd.apk` to the phone, for example by USB.
2. Open the file on the phone. If Android asks, allow that browser or file manager to **Install unknown apps**, then confirm the installation.
3. Launch **SC MFD**.

### 4. Pair the phone

1. Connect the phone and PC to the same LAN.
2. In the phone app, open **SETTINGS** and tap **Scan Pairing QR Code**. Allow camera access and scan the QR code in the companion.
3. Without a camera, copy **Manual pairing payload (copy if no camera):**, paste it into **Or paste manual pairing JSON**, and tap **Pair with JSON**.
4. Demo Mode turns off and the phone connects to live telemetry.

The pairing QR code is single-use and expires after 10 minutes. Click **Regenerate Pairing QR** in the companion to create a new one.

### Updating and reconnecting

- **Phone**: install the new APK over the old one without uninstalling. Updates must be signed with the same key. Your pairing, settings, control layout, and saved sessions are kept. Uninstalling removes this data, and Android backup is disabled for the app.
- **PC**: quit the companion from the tray, replace its files, and start it again. Settings and paired devices remain in the Windows user's profile.
- Both sides reconnect automatically after a lost connection, retrying after 1, 2, 4, 8, 16, and then 30 seconds. The phone also reacts to network changes. It does not reconnect automatically in Demo Mode, after removing the pairing, or after a certificate or authentication error.

## Settings

### PC companion

Companion settings are stored in `%APPDATA%\ScMfdCompanion\config.json`.

| Setting | Default | Notes |
|---|---|---|
| **Game Telemetry Passphrase** | Empty | Encrypted with Windows DPAPI; saved with **Save & Connect** |
| **Simulator Mode (synthetic telemetry — no game required)** | Off | Replaces live game telemetry |
| **Optional Game.log feed:** | Off | Default path `C:\Program Files\Roberts Space Industries\StarCitizen\LIVE\Game.log`; reads new entries only |
| **Start SC MFD Companion with Windows (in system tray)** | Off | Adds or removes the companion in `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`; saved immediately |
| **Low player HP** | On | Warning and critical HP sounds |
| **CrimeStat change** | On | |
| **Armistice enter / leave** | On | |
| **Quantum arrival** | On | |
| **Low altitude, gear up** | On | |
| **Shared volume** | 70% | 0–100% for all PC alert sounds; 0 is mute |
| **Warning HP below (%)** / **Critical HP below (%)** | 50 / 25 | Warning 2–100, critical 1–99; critical must be lower than warning |
| **HP cooldown (seconds)** | 10 | 0–3600 |
| **Gear-up altitude (m)** | 150 | 20–5000 |
| **Gear cooldown (s)** | 12 | 0–600 |
| **Other alert cooldown (seconds)** | 4 | CrimeStat, armistice, and quantum arrival; 0–600 |

Open the sound settings with **PC Sound Alerts** in the window or the tray menu, and click **Save Sound Settings** to apply and save changes. The test buttons play each sound at the current slider volume, even if that alert is off. Older configuration files without the newer alert fields load with the defaults.

### Phone

Phone settings are under **SETTINGS** and save automatically.

| Setting | Default | Notes |
|---|---|---|
| **HP Warning Threshold** / **HP Critical Threshold** | 50% / 25% | Warning slider 20–85%, critical 10–60%, kept at least 5 points apart |
| **Haptic Feedback & Alert Vibration** | On | All vibration |
| **CrimeStat Change Alerts** | On | |
| **Entering / Leaving Armistice Alerts** | On | |
| **Quantum Arrival Vibration / Flash** | On | |
| **Landing Gear-Up Vibration / Flash** | On | |
| **Screen Flash** | On | Single brief flash for quantum arrival and gear-up warnings |
| **Landing warning altitude** | 150 m | 20–1000 m |
| **Keep Screen On** | On | |
| **Auto-Switch On Foot / Ship** | On | |
| **Biometric / PIN Lock on Launch** | Off | Asks for biometrics or device credentials when the app opens |
| **Demo Mode (Simulated Data)** | On until paired | Switches between phone demo data and the PC |

**HP thresholds and landing altitudes are set separately on the PC and the phone.** They are not synchronized. If you change the landing altitude from its default of 150 m, set the same value on both devices so the PC sound and the phone warning occur together.

## Security

- The companion connects to Star Citizen on `127.0.0.1:2942`. The phone connects to the companion on the LAN using TLS-encrypted WebSockets: `wss://<PC-LAN-IP>:29430/ws`. The companion listens on all network interfaces.
- The companion generates a self-signed certificate. The pairing QR code contains the PC address, port, certificate SHA-256 fingerprint, and a one-time pairing secret. The phone stores that fingerprint and rejects a server with a different certificate.
- Each paired phone receives its own random token. The PC stores only a hash of the token in `%APPDATA%\ScMfdCompanion\devices.json`. The phone stores the token in encrypted preferences backed by Android Keystore; if that storage fails to open, it falls back to private app preferences.
- To remove a phone, select it under **Paired Android Devices** and click **Revoke**. The companion disconnects that phone immediately. On the phone, **Forget Pairing** removes the saved pairing.
- The companion accepts only actions from its allowed list, normally the list reported by the live game. The bundled snapshot has 193 actions. Actions are rate-limited to one trigger of the same action per device every 250 ms and 8 actions per second in total.
- The game passphrase is stored encrypted for the current Windows user with DPAPI. It is not sent to the phone.
- Do not share the pairing QR code or manual pairing data, and do not expose port 29430 to the internet.

## Troubleshooting

### The phone can't connect

- Check that the companion is running and that both devices are on the same LAN. Guest Wi-Fi or client isolation can prevent devices from seeing each other.
- Check Windows Firewall: allow `ScMfdCompanion.exe` inbound on private networks for TCP 29430.
- If the companion itself is not connected to the game, look at its status and **Bridge Event Log**. Start Star Citizen, enable telemetry, enter the current passphrase, and click **Save & Connect**. If you changed the passphrase in the game, save the new one.
- If pairing fails because the code expired or was already used, click **Regenerate Pairing QR** and scan the new code.
- Turn off **Demo Mode (Simulated Data)** and tap **Reconnect** in phone settings.
- After **Revoke**, or if the phone reports a certificate mismatch, pair again with a new QR code.

### The QR code contains the wrong IP address

The companion prefers an active adapter with a default gateway and then prefers physical adapters over recognized VPNs and virtual adapters. Run `ipconfig` on the PC and compare the address with the one shown in the companion. Disable any VPN or virtual adapter temporarily and click **Regenerate Pairing QR**. If necessary, change only the `host` value in a fresh manual pairing JSON to the PC's correct LAN address and use **Pair with JSON**. If the PC's IP address changes later, pair the phone again.

### No sound

- All sounds come from the PC. Check the Windows default output device, Windows volume, and the mixer entry for `ScMfdCompanion.exe`.
- In the companion, check **Shared volume** and the switch for that alert, then click **Save Sound Settings**.
- Use one of the **Test** buttons. If a test plays but the alert does not, check the thresholds and whether the companion is receiving live telemetry.
- If playback fails, the companion writes `PC sound alert could not be played` to **Bridge Event Log**.

### Game.log shows nothing

Live telemetry does not depend on `Game.log`. To use the optional feed, enable **Optional Game.log feed:**. The default path is:

```text
C:\Program Files\Roberts Space Industries\StarCitizen\LIVE\Game.log
```

If the game is installed elsewhere or you play another channel such as PTU, enter the full path to that installation's `Game.log` and click **Save & Connect**. Only new kill and vehicle-destruction lines written after the feed starts are forwarded.

## Building from source

### Windows companion

Requires the .NET 8 SDK.

```bash
cd companion
dotnet build ScMfd.Companion.sln -c Release -p:EnableWindowsTargeting=true
dotnet test ScMfd.Companion.sln -c Release -p:EnableWindowsTargeting=true
dotnet publish ScMfd.Companion/ScMfd.Companion.csproj -c Release -r win-x64 --self-contained -p:PublishSingleFile=true -p:EnableWindowsTargeting=true -o ../publish
```

`EnableWindowsTargeting=true` allows building on Linux or macOS. Zip the published `ScMfdCompanion.exe` and `.pdb` files at the root of `scmfd-companion-win-x64.zip`.

### Android app

Requires JDK 17 and Android SDK 35.

```bash
cd android
./gradlew testReleaseUnitTest assembleRelease
./gradlew assembleDebug
```

#### Release signing

Release signing is optional and uses your own key. The build looks for a `keystore.properties` file in this order:

1. the Gradle property `-PkeystorePropertiesFile=<path>`
2. the environment variable `SCMFD_KEYSTORE_PROPERTIES=<path>`
3. `signing/keystore.properties` in the project root folder (next to `android/`)
4. `android/keystore.properties`

If an explicit path (1 or 2) is given, only that file is used. To set up your own key:

```bash
keytool -genkeypair -v -keystore my-release.jks -alias scmfd -keyalg RSA -keysize 4096 -validity 10000
cp android/keystore.properties.example signing/keystore.properties
# edit signing/keystore.properties: storeFile, storePassword, keyAlias, keyPassword
cd android
./gradlew assembleRelease
```

`storeFile` can be an absolute path or a path relative to the folder that contains `keystore.properties`. If no `keystore.properties` is found, `assembleRelease` still succeeds, but the APK is signed with the local debug key. Such an APK is fine for testing, but it cannot update an installation signed with a different key. The release APK is written to `android/app/build/outputs/apk/release/app-release.apk`. Never commit or share your keystore, `keystore.properties`, or its passwords; they are excluded by `.gitignore`.

## Project layout

```text
companion/
  ScMfd.Companion.sln
  ScMfd.Companion/          Windows tray app, settings, startup, and sound playback
  ScMfd.Companion.Core/     Game telemetry, simulator, actions, alerts, WebSocket server, security
  ScMfd.Companion.Tests/    xUnit tests
android/
  app/src/main/java/com/scmfd/app/
    MainActivity.kt         Activity and navigation
    data/                   Models, layouts, statistics, mining, flight cues, phone demo
    network/                Pinned TLS WebSocket client and reconnection
    ui/                     Compose screens
  app/src/main/assets/mining.json
  app/src/test/             Android unit tests
proto/
  sc/game/telemetry/v1/     Star Citizen telemetry Protobuf definitions (from CIG, see proto/LICENSE)
  actions.toml              Snapshot of allowed game actions (from CIG, see proto/LICENSE)
  LICENSE, NOTICE           Star Citizen Developer Terms and Licence and notices for proto/
LICENSE                     MIT License for SC MFD's own code
THIRD_PARTY_NOTICES.md      Third-party files, their licences, and trademark notice
android/keystore.properties.example  Template for your own release signing key
```

Release files are `scmfd-companion-win-x64.zip`, `scmfd.apk`, and `scmfd-source.zip`.

## License

SC MFD's own code and documentation are released under the [MIT License](LICENSE).

The files in `proto/` (`proto/sc/game/telemetry/v1/*.proto` and `proto/actions.toml`) are unmodified copies from Cloud Imperium Games' [cig-oss/sc-stardeck-plugin](https://github.com/cig-oss/sc-stardeck-plugin) repository and are licensed under the Star Citizen Developer Terms and Licence, included as [proto/LICENSE](proto/LICENSE). `companion/ScMfd.Companion.Core/ActionCatalog.cs` is derived from `proto/actions.toml`. These files are not covered by the MIT License. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

SC MFD is an unofficial, fan-made project. It is not endorsed by or affiliated with the Cloud Imperium or Roberts Space Industries group of companies. All rights in Star Citizen and related trademarks belong to Cloud Imperium Rights LLC.

## Limitations

- The app has been built and covered by unit tests on Linux. It has not been fully tested with the live game, on Windows, or on a physical phone.
- Contract counts are estimates and can miss untracked contracts or mistake other income for a contract reward.
- PC and phone alert settings are independent.
- Mining data is a fixed offline snapshot and does not update. The sources give only relative refining speed and cost, so exact time and cost must be entered manually. Quality tiers do not change prices automatically.
- Quantum arrival is inferred from drive state and ETA because the game sends no separate arrival event.
- Statistics only cover telemetry received by the phone; data from periods when the phone was disconnected is not recovered.

## Changelog

- **1.2.7** (versionCode 10):
  - **Port Locks**: the former **Locks** button is now **Ports** in Cockpit Quick Controls and **Port Locks** in Ship Overview, and sends `v_toggle_all_portlocks` (component ports). Its indicator is tracked separately from door locks and rolls back if the game rejects the action. All door-lock actions remain available in the full Controls list and in custom controls. The existing 1.2.6 PC companion already forwards port actions and never applies the door-lock fallback to them.
  - **Fewer EST badges**: VTOL and Port Locks no longer display estimate badges on the Ship tab, and Port Locks no longer shows one in Ship Overview. Estimate tracking and rollback are unchanged; Gear and Doors still show EST badges.

- **1.2.6** (versionCode 9):
  - **Refinery station IDs fixed**: in 1.2.5 the bundled mining data gave Levski and ARC-L2 Lively Pathway Station the same station id (`2`), so selecting ARC-L2 picked Levski, shared its custom bonus, and highlighted both. All 20 stations again use their unique 1.2.4 ids (UEX terminal ids: Levski `788`, ARC-L2 `247`), so a saved station and saved station bonuses from 1.2.4/1.2.5 still match after the update. A station saved as `2` in 1.2.5 now opens as Levski.
  - **Door lock fallback**: when the game rejects `v_toggle_all_doorlocks` and the lock state is unknown, the companion no longer guesses lock or unlock; it reports the game's error. The fallback is no longer tried when the game returns `MAP_INACTIVE` (action unavailable right now).
  - **Indicator estimates**: a rejected explicit action (`v_lock_all_doors`, `v_unlock_all_doors`, `v_vtol_on`, `v_vtol_off`, `v_deploy_landing_system`, `v_retract_landing_system`, `v_open_all_doors`, `v_close_all_doors`) now restores the previous estimated state, as toggles already did. Estimate tracking is synchronized between the network and UI threads.
  - **Ship Overview gear**: the Landing gear tile uses the same logic as the Ship tab (DEPLOYED or DEPLOYING counts as down, and a press-based estimate labeled `(est)` when telemetry does not report gear).
  - **Voice callouts**: the 7 Piper voice callouts got a subtle ship-computer treatment (band EQ 200 Hz–7.5 kHz with a small presence boost, light chorus, very short room) and are loudness-normalized to about −16 LUFS with true peak at or below −1.5 dBTP. Rebuild them with `tools/voice/build_voice_alerts.py`. The Voice / Classic tones switch is unchanged.

- **1.2.5** (versionCode 8):
  - **Door Locks fix**: Ship tab and Ship Overview now use explicit `v_lock_all_doors` / `v_unlock_all_doors` when telemetry reports lock state, and the PC companion automatically falls back between `v_toggle_all_doorlocks` and explicit lock/unlock when Star Citizen rejects one of them.
  - **Ping tap UX**: removed the `HOLD` badge from the Ping button on Ship, Controls, and Custom Controls; tapping Ping sends the 1.4 s hold internally.
  - **Emotes verified**: verified all 34 `player_emotes` (including `emote_dance`) against CIG's official 5.0 `actions.toml` catalog and added clear feedback when Star Citizen returns `MAP_INACTIVE` (e.g. while seated).
  - **VTOL & ship indicators**: mapped `VehicleFlightState.vtol` (including `DEPLOYING`) and all other indicators from proto; when a ship or game build omits optional `vtol` or `doors` fields (`UNSPECIFIED`), the app tracks state from your button presses and labels it `EST`.
  - **Mining best refineries (5.0)**: added a ranked **Best refineries for <ore>** panel on the Mining tab across Stanton, Pyro, and Nyx (offline UEX Corp API snapshot as of 2027-01-02, e.g. Levski +8% Corundum, +1% Savrilium; missing data shown as `—`) with system filters and one-tap station apply.
  - **AI ship-computer voice alerts (PC companion)**: replaced default tones with pre-rendered English female ship-computer voice callouts generated with Piper TTS (`en_US-ljspeech-medium`, MIT / Public Domain LJ Speech dataset; see `THIRD_PARTY_NOTICES.md`), with a **Voice (ship computer)** (default) / **Classic tones** switch in companion settings while preserving the queue, critical-HP priority, cooldowns, volume, and test buttons.

- **1.2.4** (versionCode 7): removed the unused Destination field from the Quantum Drive panel on the Ship tab. ETA is now shown in a larger, bold, high-contrast readout that automatically shrinks to fit; drive state and Spool remain available.
- **1.2.3** (versionCode 6): larger default text across the app (about 18% bigger than 1.2.2; the smallest labels were raised to at least about 13 sp). New Text size slider in Settings, 90–150%, where 100% is the new default; it multiplies the Android font-size setting, is saved, and applies immediately. Layouts were adjusted so larger text fits or scrolls: auto-shrinking button and readout text, scrollable panels, shield face percentages moved outside the ring, and Quick Suit Actions moved above Tracked Contract on On Foot.
- **1.2.2** (versionCode 5): fixed auto-switch from On Foot to Ship when sitting in a seat. The switch no longer depends on the vehicle frame being present on the same telemetry frame as the seated state, and it also reacts to seat enter/leave events, including compact names. A manual tab choice stays until the next seat transition.
- **1.2.1** (versionCode 4): landscape layout fixes for ROG Phone 5 (horizontal navigation rail labels, visible Quantum Drive panel on Ship tab, visible contract objectives on On Foot, unclipped Landing Helper warning banner, HP alert pill integrated into the top status bar, tighter Mining/Stats spacing).
- **1.2.0** (versionCode 3): quantum countdown; ship overview with door, lock, light, and gear toggles; landing helper; more PC alert sounds. All sounds moved to the PC companion, with separate switches for each alert.
- **1.1.0** (versionCode 2): PC low-HP sound alerts; customizable control pages with export and import; session statistics and history; offline mining calculator; CrimeStat and armistice alerts; optional Windows autostart; automatic reconnection; single-instance companion.
- **1.0.0** (versionCode 1): initial release with on-foot and ship screens, auto-switching, controls, emotes, logs, QR pairing, and demo modes.
