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
