# Net Monitor (Android companion app) - Setup

A native Android app (Kotlin + Jetpack Compose) that shows the live up/down
status of the hosts your NetworkMonitor **desktop app** watches - the same
data as the desktop "Reports" tab, on your phone.

**What changed from the earlier version:** it no longer connects directly to
the desktop app's Remote Access HTTP server over your LAN/Tailscale. Instead
the desktop app publishes its status to **Firebase Realtime Database**, and
this app just reads it. That means there's no setup screen, no address or
token to type, and it works from anywhere with internet - not only when your
phone can reach the PC directly.

## Read this first: what "not compiled" means here

I built this carefully but **could not compile or run it** - this sandbox has
no Android SDK, Gradle, Kotlin compiler, or Firebase project. So:

- Every file is checked for balanced braces/parens, correct imports, and
  consistent naming across files (every call cross-referenced against its
  declaration).
- What I *can't* rule out: a Gradle/AGP/Kotlin/Compose/Firebase-BoM version
  mismatch on your specific Android Studio install. These show up as a Gradle
  sync or compile error - a fixable red squiggle, not a silent bug. If
  Android Studio's upgrade assistant suggests bumping a version, accept it;
  the important thing is the versions stay mutually compatible.

## Firebase setup you MUST do (one time)

The app ships with a **placeholder** `app/google-services.json` - it will not
connect until you replace it with your own project's file.

1. Go to the [Firebase console](https://console.firebase.google.com/), create
   a project (or use the one your desktop app already writes to).
2. Add an **Android app** with package name `com.networkmonitor.companion`.
3. Download the generated **`google-services.json`** and drop it into the
   `app/` folder, replacing the placeholder.
4. In **Build > Realtime Database**, create a database. Note its URL - it must
   match `project_info.firebase_url` in `google-services.json` (the console's
   file already has it).
5. Set read rules. Because this app uses **public read, no sign-in**, allow
   reads on the app's wrapper node and keep writes locked to whatever your
   desktop app authenticates as:

   ```json
   {
     "rules": {
       "network_monitor": { ".read": true, ".write": false }
     }
   }
   ```

   (Set the desktop app's write path's `.write` to whatever credential it uses
   - e.g. a service account, which bypasses rules - so only it can publish.)

## The data shape the app reads

This app is **read-only** and reads everything under a single wrapper node,
`network_monitor`, which is what the desktop app actually writes:

```
network_monitor/
├── config/                 (desktop settings - the app ignores this)
├── hosts/                  (live per-host status - what the app shows)
│   ├── 192_168_1_10/  { name, status, ... }
│   ├── 192_168_1_133/ { name, status, ... }
│   └── 10_32_255_187/ { name, status, ... }
└── history/                (optional - past snapshots for the line chart)
    └── -Nabc123  { t: 1756630980000, up: 2, down: 1, unknown: 0 }
```

Notes:

- Hosts live at `network_monitor/hosts` as a **keyed map**, one child per host,
  keyed by the target with dots turned into underscores (`192.168.1.10` ->
  `192_168_1_10`). The app reverses that to recover the IP if a host object
  has no explicit `target`/`ip` field.
- Each host's fields are read **tolerantly** - the app tries several likely
  names, so minor differences in the desktop writer are fine: name
  (`name`/`label`/`displayName`), status (`status`/`state`, or a boolean
  `up`/`online`), plus optional `type`, `group`/`branch`, `lastChange`,
  `responseTime`, `uptime`. Status is treated as Up for `UP`/`online`/`true`,
  Down for `DOWN`/`offline`/`false`, else Unknown.
- `history` is optional and drives the **History** line chart. Each child is
  one past snapshot: `t` = epoch **milliseconds**, plus `up`/`down`/`unknown`
  counts. Without it the chart just shows its empty state.

If your desktop app writes under a different wrapper node than
`network_monitor`, change `ROOT` in `StatusRepository.kt` (the `hosts` /
`history` child names are `PATH_HOSTS` / `PATH_HISTORY` there too).

## What's on screen

Dashboard:

- **Health card** - one ring with the percentage of *checked* hosts that are
  up, the Active / Inactive / Unknown counts beside it, and the host total
  underneath. Never-checked hosts are drawn grey but kept out of the
  percentage, so a fresh desktop start doesn't read as an outage.
- **Search** - matches host name, IP, check type or branch path.
- **Pinned** - starred hosts lifted to the top. They still appear in their
  branch below, so the branch counts stay honest.
- **By branch** - a stacked bar per top-level branch (Up/Down/Unknown), a
  direct port of the desktop Reports tab's chart.
- The grouped, collapsible host list. Collapsed/expanded is remembered.
- Tap a host for its detail sheet: address, check type, branch path, response
  time, uptime, how long it has been up or down, and its own recent flips.
- **Alerts** - a banner in the app, plus phone notifications that keep working
  while the app is closed (see "Background alerts" below).

- **Offline banner** - RTDB keeps serving its cache when it can't reach
  Firebase; the banner says how stale that cache is instead of letting a
  frozen count pass for live truth.
- **☰ menu** - History, Share status, Copy status, the Show all / Up only /
  Down only filter, four sort orders (name, down first, slowest, worst
  uptime), and the alerts on/off switch. The active choice carries a ✓.

History screen (☰ → History):

- **Up over time** - a line/area chart of how many hosts were Up (with a thin
  Down line when anything was down), from the `history` node.
- A searchable change log with All / Came up / Went down pills and a
  24h / 7d / All time range. Times read as "4 min ago" with the exact stamp
  underneath.

Filter, sort, theme, pinned hosts, collapsed branches and the alerts switch
are all remembered across restarts (SharedPreferences, `AppPrefs.kt`).

Everything updates live: Firebase pushes changes over one kept-open
connection, so there's no polling and the refresh button just re-attaches the
listeners. While the app is open the dashboard listens directly; the
background service covers the closed case (see below).

## Project layout

```
app/
├── google-services.json        REPLACE with your Firebase project's file
└── src/main/java/com/networkmonitor/companion/
    ├── MainActivity.kt         entry point, screen switching, theme, permission
    ├── MonitorViewModel.kt     collects the Firebase flows into UI state
    ├── StatusRepository.kt     Realtime Database listeners -> Kotlin Flows
    ├── HostStatus.kt           data models + branch-grouping/search/sort
    ├── AppPrefs.kt             remembered choices + the filter/sort enums
    ├── DashboardScreen.kt      health card, search, pins, branch list
    ├── HostDetailDialog.kt     one host's full detail sheet
    ├── HistoryScreen.kt        change log + filters + uptime chart
    ├── Notifications.kt        snapshot diffing + status-bar notifications
    ├── MonitorService.kt       foreground service: keeps watching when the app is closed
    ├── BootReceiver.kt         restarts the service after a reboot
    ├── FirebaseConnection.kt   picks the default or saved Firebase database
    ├── TimeFormat.kt           "4 min ago" / "3h 20m" / time ranges
    ├── ShareReport.kt          plain-text status report for share/copy
    ├── HealthRing.kt           health donut (Canvas)
    ├── BranchChart.kt          "By branch" stacked bar chart (Canvas)
    ├── UptimeHistoryChart.kt   "History" line/area chart (Canvas)
    └── ui/theme/               colors matched to the desktop app
```

Dependencies: core AndroidX + Compose + Kotlin coroutines + Firebase Realtime
Database (via the Firebase BoM). All three charts are hand-drawn on a Canvas,
so there's no charting library to version-match.

## Background alerts

While alerts are on, a foreground service (`MonitorService`) keeps its own
Firebase listener running, so hosts are watched even after you swipe the app
away. Its ongoing notification lists every DOWN host and **can't be swiped
away** until they are back up. Once everything is up, it just shows
"All N hosts are up". Turning the alerts switch off stops the service.

Each UP/DOWN change also posts a normal, dismissible notification with sound.
The service restarts after a reboot.

Android and some phone makers still stop background apps to save battery. For
reliable alerts, set this app to **Unrestricted** battery usage and allow
auto-start (on Xiaomi, Realme, OPPO, Vivo and similar phones this is a separate
setting).

## Desktop heartbeat (is the desktop still reporting?)

The desktop app writes a small heartbeat to `network_monitor/heartbeat`
every 30 seconds: `{ seq, atMs, running }`. Each beat increments `seq`. The
phone watches for `seq` to change. If it hasn't changed for 90 seconds, the
phone reports the desktop app as **silent**. That shows as a banner in the app,
and the ongoing notification says "Desktop app is not reporting" until the
desktop starts publishing again. The phone compares its own clock with the
time it last saw a change, not with the desktop's clock, so clock skew between
the two machines can't cause false alarms.

When you close the desktop app on purpose, it writes `running: false` first.
The phone then says **"Desktop app is closed"** instead of "silent", so you can
tell a deliberate close from a crash or a lost connection.

Database rules: the heartbeat sits under `network_monitor`, so the public-read
rule above already covers it. Writes stay restricted to the desktop app.

## Permissions

`INTERNET` and `ACCESS_NETWORK_STATE` for Firebase. `POST_NOTIFICATIONS`
(Android 13+) to show alerts. `FOREGROUND_SERVICE` and
`FOREGROUND_SERVICE_SPECIAL_USE` for the background watcher.
`RECEIVE_BOOT_COMPLETED` to restart it after a reboot. Refusing the notification
permission keeps the watcher running but hides its notifications.

## Security note

Reads are **public** (no sign-in), matching what you asked for: anyone who
knows your database URL can read the host status. That's fine for status
that isn't sensitive, but keep in mind it's readable by anyone with the URL.
If you later want to lock it down, the cleanest step is Firebase Anonymous
Auth plus a `".read": "auth != null"` rule - ask and I'll wire it in. Writes
must stay restricted to the desktop app so the phone (or anyone else) can
never alter what's shown.

