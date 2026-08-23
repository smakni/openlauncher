# Release notes

One entry per build placed in `apk/`, newest first. Each names the APK, the
commit it was built from, and what changed in terms of what the unit does —
implementation detail belongs in the commit message.

The hash is filled in after the commit exists, since a commit cannot contain its
own. Amending to insert it changes the hash again, which is how the first attempt
came out wrong.

Builds are debug-signed and installed by hand on the unit. A build exists
because something was worth testing in the car, so entries are written for
someone about to sit in the driver's seat and check.

---

## 20260822-1757 — `6dd7ad3`

**Four changes from one drive: a Bluetooth suspect fixed, a gear letter
found, and two pieces of clutter dropped.**

- **Background watchers are opt-in now, off by default.** Neither
  SettingsWatcher nor VehicleBusWatcher had a stop() — every reconnect of
  the com.syu.ms toolkit service re-ran VehicleBusWatcher's ~4700
  register() calls on top of whatever was still registered from before,
  including 256 of them on the vendor's own BT module, for as long as the
  session ran. The prime suspect for a Bluetooth drop reported on the
  previous build, surfaced as "no suitable protocol option" in Chinese.
  Both watchers now start and stop properly, and a switch in Settings →
  Diagnostics (default off) controls them instead of the previous build's
  unconditional start.

- **The gear-lever mapping is decoded.** vendor/canbus-watch.log caught
  the raw selector value (id 131) parked at 0 for eight straight minutes,
  with brief transients through 1 and 2 on the way back out to 4 — the
  signature of a rotary P-R-N-D dial sweeping through its own detents
  mid-turn. VendorIds.gearLabel now maps 0/1/2/3/4 to P/R/N/S/D. The
  speedometer widget shows the letter bottom-left, R in red, behind its
  own switch in the widget's long-press menu (off by default).

- **Diagnostics dropped three tools that finished their job.** Dump
  Vendor Data IDs, Dump CAN Database and Dump Vendor Interfaces existed to
  reverse-engineer the vendor's id table and AIDL interface; both are
  fixed knowledge now, in VendorIds.kt, the checked-in AIDL and
  docs/vehicle-data.md's Sources section. Removed along with the four
  utility classes only they called.

- **Settings sliders stopped stealing scrolls.** A Slider claims a touch
  the instant it lands inside its bounds, whichever way the drag turns
  out to go — so scrolling the settings list past one dragged its value
  instead. Wallpaper Dim, Text Scale, UI Scale and Compass Heading Offset
  now start locked, with a small switch next to each to unlock it.

Test this one for the Bluetooth drop specifically: drive with the
watchers left off and see whether it still happens. If it doesn't, the
watcher accumulation was the cause; if it does, look elsewhere.

## 20260820-2146 — `d19ac11`

**The watchers made everything they were meant to fix worse.** Three
regressions from the same build, all found by actually driving with it:

- **The retained log was minutes, not hours.** Values only get logged on
  change, but a few ids — the raw relay id chief among them — carry a
  checksum or counter that moves on nearly every message, so the
  value-only check never treated two of them as the same. They alone could
  fill the 8000-line cap in under two minutes, and a trim keeps only what
  is newest — so after driving for a while, the log covered the last
  ninety seconds and nothing before it. Each id is now limited to one line
  every three seconds regardless of how often it genuinely changes, and
  the cap has room for far more of them anyway: 50,000 lines, 6MB.
- **The launcher hung on launch.** Sweeping all eighteen modules is
  something over four thousand synchronous register() calls, and the
  callback that starts it fires on the main thread — so the screen did not
  come up until every one of them had finished. It now runs on its own
  thread; nothing depends on the sweep finishing by any particular time.
- **A lost GPS fix looked like a live one.** The compass never cleared the
  last position once it had one, so going into a tunnel or a car park held
  the map on the last known point instead of showing the loss. It now
  clears itself after fifteen seconds without a fix.

**The reserve lamp stays open.** `id163` answered directly rather than
sitting unasked — the earlier retry fix worked — and its answer was zero
throughout a capture window. Whether that means it does not fire yet or
this car simply never fills it, the way `id106` never fills the fuel
level, can only be settled by checking `vendor/canbus-watch.log` at the
exact clock time the dash lamp is next seen lit, for whichever id actually
moved right then — not necessarily 163.

## 20260818-2343 — `1346175`

**Two background watchers now run for the whole life of the launcher, with
nothing to press.** SNAPSHOT/COMPARE asked for two taps timed around the one
moment that mattered, which is more than anyone wants to manage from the
driver's seat — it's gone from the diagnostics dialog. In its place:

- **Settings Watch** polls Settings.System/Global/Secure every three seconds
  and writes down anything that changes, clock time against it —
  `vendor/settings-watch.log`. Built for the car's own dark-mode toggle,
  which System mode still doesn't see.
- **CAN Bus Watch** does the same for every id on all eighteen toolkit
  modules, not just the eight the launcher already knows the meaning of —
  `vendor/canbus-watch.log`. Built after the reserve lamp on the dash lit
  with the widget staying dark: id 163 is the decoder's declared low-fuel
  warning and the launcher already listens for it, so either this car
  doesn't send it the way id 106 (fuel level) never does either, or
  whatever does raise it lives somewhere this hadn't looked yet. This is
  how to find out without staring at a screen while it happens.

Both just need to be running — drive normally, do the thing whenever it's
convenient, and the log has a line for it afterwards. The last lines of each
also show up in the regular Head Unit Diagnostics export, so a single COPY or
EXPORT carries everything.

**The reserve lamp itself got one fix in the meantime:** if it was already lit
when the launcher started, the launcher never asked again — a warning already
active is exactly the moment it matters most. It's retried now like every
other signal that hasn't answered yet.

## 20260816-1922 — `a5dc7e2`

**Settings Watch, in Head Unit Diagnostics.** Two buttons — SNAPSHOT, then
COMPARE — read every key across Settings.System/Global/Secure twice and show
only the ones that changed value in between. Built to chase down why System
mode stayed light after the car's own UI was switched to dark: that mode reads
Android's own dark-theme flag, which apparently didn't move, so whatever the
car's toggle actually writes has to be found by watching for it rather than
guessed at. Snapshot, switch the car's theme from its own menu, Compare — the
key it names is the one worth wiring System mode to next. Writes to
`vendor/settings-diff.txt` alongside the other probes.

## 20260816-1820 — `4ff2653`

**Day-mode roads no longer vanish.** The light palette was built by swapping
the night colours for pale ones, and two of the road tiers landed close enough
to the earth and background beneath them — a near-white road on a near-white
land — that they read fine indoors and disappeared under direct sun, which is
exactly what showed up in a dash photo. Each road tier now steps down in
brightness from the land around it, in a cooler grey than the warm paper tone
it sits on, and highways are a saturated amber rather than pale tan — the same
device used to pick a highway out at a glance on most other maps.

## 20260816-1339 — `fa1909d`

**Fade everywhere, no sideways slide.** The launcher's own screen changes —
home, apps, settings — now cross-fade instead of sliding in from the side. A
slide implies one screen sits to the left of another, which is not true of panes
with no order, and it read as movement inside a vehicle already moving.

*Not included, and not possible from here:* the sideways slide when reverse is
engaged belongs to the vendor's own reversing activity opening over the
launcher. Android takes that animation from the application being opened, so
nothing in this app can replace it. Turning off *Transition animation scale* in
Android's developer options removes it — along with every other animation,
including the fade.

## 20260816-1216 — `dcf3a4c`

**Map zoom is a setting.** Settings › Map › *Map Zoom*, from z16 to z20. The
default moves to z18: the tiles stop at z15, so past that it is the same
geometry drawn larger, and the choice is really about how much road you want
visible ahead.

**Roads and labels larger again** — road widths up by about a third, street
names, place names and POI names with them, and a wider halo behind the text.

**Reclaim Screen removed.** It fought another application for the foreground
and was never going to be clean. The cleaner routes are the factory menu
(**3368**) if it offers an auto-display option, or disabling the single vendor
activity over ADB.

---

## 20260815-1838 — `00cbb08`

**Take the screen back from the car's own UI.** Settings › Permissions ›
*Reclaim Screen*, off by default.

The original car screen appearing on ignition was never a home-role problem.
The vendor application answers a CAN signal by opening its car-information
screen over whatever is showing. Nothing without system privileges can stop it
starting, so the launcher asks for the foreground back instead — rate limited,
and deliberately never for the reversing camera.

Check *Default Home* first. It shows the same symptom for a different reason,
and it is the one actually fixable.

---

## 20260810-1818 — `70eab1e`

**Volume identified.** It sits on the sound module at id 2, now taken from the
vendor's own constants rather than from where it happened to appear. Mute and
audio source come with it.

**OBD module opened for the first time.** Nothing reads a value from it — no
published source names its ids. What it reports is written to
`vendor/syu-modules.txt`. Silence there closes the fuel question for good;
anything else is the last route to a fuel level without a dongle.

*To test: drive a few minutes with the engine running, then send that file.*

---

## 20260809-1821 — `b77dab3`

**Dark map fixed.** Both palettes were written to one file, so switching between
day and night rewrote a style the renderer had already loaded and nothing
changed until the launcher restarted. Each palette now has its own file.

**POI labels enlarged.** They are injected from code rather than the style
asset, so the previous pass missed them and they alone stayed at ten pixels.

---

## 20260809-1809 — `24e8499`

**Wider roads, larger street names.** The names were fixed at eleven pixels
regardless of zoom — a size chosen for a scale this launcher never opens on.
They now grow with the zoom like everything else in the style.

---

## 20260809-1806 — `725e675`

**Fuel widget becomes a lamp.** This car sends no level, so the widget stops
saying so in words: dark normally, amber with RESERVE when the car raises its
own low-fuel warning.

---

## 20260809-1803 — `b9a4d99`

**Fuel is settled, and the answer is no.** Id 106 delivers zero, always. The
decoder declares one fuel field and the Evoque never fills it. Zero is refused
as a reading rather than shown — a gauge reading empty on a quarter tank is
believed, which makes it worse than a blank one.

---

## 20260809-1743 — `2085556`

**The common id block was never being read.** Ids fall into two families: per-car
signals below 256, and a block from 1000 up common to every CAN box. Only the
first was subscribed. The second holds whether the car has an outside sensor at
all, and a car-independent speed and engine speed.

---

## 20260809-1733 — `61b4cd3`

**Temperature arrives at startup.** It was never missing, only late: the decoder
sends on change, so a parked car in settled weather says nothing. The last
reading is now kept across restarts and shown until three hours old.

Registration also asks for the current value, confirmed against a working
independent implementation of the same interface.

---

## 20260809-1650 — `ead1efd`

**Map glides instead of juddering.** Each fix was starting a fresh eased
animation, cutting the previous one mid-flight and restarting from a standstill
— once a second, exactly the stutter. The camera now closes on its target every
frame with no beginning or end to interrupt.

**Fuel read as litres**, not a percentage. **Temperature rounded** to whole
degrees.

---

## Earlier

Before this file existed. See the commit log, and
[vehicle-data.md](vehicle-data.md) for what was established about the car rather
than about the launcher.
