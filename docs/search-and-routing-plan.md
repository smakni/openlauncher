# Search & turn-by-turn routing — implementation plan

Status: **v1 implemented** (M1-M5 below; M6 partially), **two pivots deep**.
The architecture described here is **not** what §2.1/§2.2 originally
proposed — read both pivot notes right below before the rest of this
document, which has been rewritten to describe what was actually built.

## Pivot note 2: viewport-only search/routing was a real gap, not a detail

The first pivot (below) made search/routing self-contained by querying
whatever MapLibre had *rendered on screen* — simple, but it meant a search
or a route only ever worked within the current camera view. In practice
that's not a minor caveat, it's close to useless: a destination across town
isn't on screen, so it couldn't be found or routed to at all.

The fix: [RegionDataProvider](../app/src/main/java/com/openlauncher/app/util/RegionDataProvider.kt)
reads the installed PMTiles archive **directly off disk**, independent of
the camera, for a generous area around whatever's actually being
searched/routed (20km around the search origin; both endpoints plus a 3km
margin for a route) — not the whole archive (which could be a whole
country, per `docs/offline-maps.md`), capped at 400 decoded tiles, stepping
the zoom down if the requested area would exceed that. This needed a
PMTiles reader and an MVT (vector tile) decoder, neither of which existed
anywhere in the app or its dependencies — both hand-rolled (`util/pmtiles/`)
by porting the official reference algorithms (protomaps/PMTiles' JS
implementation for the binary container format; the public
`vector_tile.proto` for the tile contents) rather than guessing a binary
format from memory. `OfflineRouter`/`OfflineGeocoder` now try this path
first and fall back to the original rendered-viewport approach only when no
local archive is installed (the remote tile-URL path has no single file to
read directly) or decoding fails.

This is the single riskiest piece of code in this feature — see §7's
testing caveat, which applies to this more than anything else here.

## Pivot note 1 (the original pivot)

The original plan (preserved in git history) recommended GraphHopper's core
library for offline routing, reasoning that it's pure JVM and so avoids the
project's native-ABI constraints. Before writing any code against it,
further research turned up a disqualifying problem: GraphHopper's own
maintainers no longer consider Android support current — it doesn't work
with scoped storage's file-stream-not-path requirement, and there's a
per-process virtual-memory ceiling on the graphs it memory-maps. Shipping a
dependency the upstream project itself flags as unreliable on Android, in an
app meant to run unattended in a car, was judged not worth it.

The plan pivoted to a **self-contained router and geocoder that need no new
dependency, no native code, and no separately-prepared per-region file**:
both work directly from the road/place/POI geometry MapLibre has already
rendered on screen, which the app already knows how to query (this is the
same `queryRenderedFeatures` call `RoadSnapper` already used for
road-snapping). The trade-off, and it's a real one: routing and search are
both limited to the area the map has actually drawn — there is no
pre-built, whole-region routing graph or search index, so a destination that
isn't currently on screen (or nearly so) can't be found or routed to. §2
below documents this properly; it was judged an acceptable limit for a first
version that ships now rather than a more complete one that needs a second
one-off computer-prepared file nobody has built or tested yet.

## 0. Where this comes from

The home dashboard's search button (`EvoqueHomeDashboard.kt`) had been a
no-op since the Evoque redesign landed. The design handoff already mocked
the target UI, under
`Launcher redesign modernization-handoff/.../Launcher Evoque Ecrans.dc.html`,
section 5 ("navigation: sans itinéraire, recherche, guidage"):

- **5a** — map with no active route: a card reading "AUCUNE DESTINATION /
  Rechercher une adresse" (this is the button that existed before this
  feature, now replaced by an icon button — see §5.8).
- **5b** — address search: a text field with a dictate button, a results list
  (address, locality/postcode, distance — plus POI results with opening-hours
  state), and a "RÉCENTS" panel of saved places showing ETA instead of
  distance.
- **5c** — active guidance: a glowing route line on the tilted 3D map, a
  top-left maneuver card ("400 m / Tourner à droite · Rue de la Chaussée"),
  and a bottom-right trip card (ETA, duration, distance, progress bar, "end
  route").

Nothing behind that UI — no geocoder, no routing graph, no network client for
either — existed in the codebase before this plan (confirmed by a full pass
over `OfflineMapStore.kt`, `MapWidget.kt`, `RoadSnapper.kt`,
`LauncherViewModel.kt`, and `app/build.gradle.kts`: the only dependencies were
MapLibre itself and Retrofit for the weather widget). This was a from-scratch
feature.

## 1. Scope actually shipped

In scope and built:
- Address/road/place/POI search over whatever the map has currently rendered.
- One drivable route between the current fix and a chosen destination.
- A route line drawn on the map, a maneuver card, a trip-progress card.
- Recent destinations, persisted (added automatically whenever a route starts).

Explicitly out of scope, flagged rather than silently dropped (see §7):
- Voice turn announcements (TTS). The maneuver *card* ships; reading it aloud
  does not — the mock's dictate button is drawn in `SearchScreen` but wired
  to nothing.
- Live traffic / ETA correction — `OfflineRouter.AVERAGE_SPEED_KPH` is a flat
  40 km/h estimate for every road tier, because no speed-by-road-class data
  exists in the rendered geometry this router works from.
- Automatic rerouting while off-route. `RouteProgress.offRoute` is computed
  and available, but nothing currently acts on it — no "recalculating..."
  state, no rerouting button yet. This is the clearest remaining gap; see §7.
- Multi-stop routes, alternate-route choices, turn restrictions / one-way
  streets, walking/cycling profiles. One destination, one undirected-graph
  route, driving only.
- A manual "recalculate route" action (planned as M6 polish, not yet wired
  to a button — `cancelRoute()` exists and returns to the search button, but
  there's no one-tap "route again from here").

## 2. The architecture that shipped: self-contained, two-tier (region file, then viewport)

### 2.1 Routing: `OfflineRouter` (`util/OfflineRouter.kt`)

Builds a graph (Dijkstra between the nearest node to the start and the
nearest node to the destination) from road geometry sourced, in order:

1. **`RegionDataProvider`** (see Pivot note 2) — decodes the installed
   PMTiles archive directly for a box covering both `from` and `to` plus a
   3km margin, independent of the camera.
2. **Fallback**: `map.queryRenderedFeatures(viewportPx,
   *RoadSnapper.ROAD_LAYERS)` — the same four road layers (`roads-minor`,
   `roads-medium`, `roads-major`, `roads-highway`) `RoadSnapper` already
   reads, limited to whatever's currently on screen. Used only when no
   local archive is installed or decoding it failed.

Either way the result is the same shape (`NamedLine` — see `RouteModels.kt`),
so `RoadGraph.build()` doesn't know or care which source it came from.
Shared line-segment endpoints are merged into graph nodes by rounding
coordinates to ~1cm precision (shared vertices at a real intersection carry
exact matching coordinates in the underlying data, so this reliably merges
true intersections without merging distinct nearby points).

One real, documented limit remains regardless of source (see the class's
own doc comment): the graph carries no turn restrictions, one-way flags, or
road-class speed differences — none of that exists in the line geometry
either way, so every segment is a two-way street at one flat speed
(`AVERAGE_SPEED_KPH = 40.0`).

`OfflineRouter.progress(route, fix)` separately tracks where the vehicle
currently sits along an active route (nearest-point projection onto the
route polyline, same closest-point-on-segment math `RoadSnapper` already
uses), returning distance remaining, the next maneuver, and an off-route
flag.

Maneuvers are generated from the path geometry itself: a maneuver is emitted
wherever the bearing between consecutive points changes by more than 25°, or
the road name changes, worded as "Turn left/right onto `<name>`" (falling
back to no name) or "Make a U-turn" past 135°, with a final "Arrive at
destination."

### 2.2 Search: `OfflineGeocoder` (`util/OfflineGeocoder.kt`)

Same two-tier shape as routing:

1. **`RegionDataProvider`**, for a 20km box around the search origin
   (`near`) — covers named roads, places, and POIs decoded directly from
   the installed archive.
2. **Fallback**: queries the `road-labels`, `place-labels`, and
   `poi-labels` style layers (the same layers that draw on-map text labels
   — `poi-labels` only exists when `settings.mapShowPlaces` is on) for
   features whose `name` property contains the query, within whatever's
   currently rendered. Used only when tier 1 is unavailable.

Matches are case-insensitive substring matches against `name`, deduplicated,
sorted by distance to the search origin, capped at 20 results. The
empty-results message in `SearchScreen` ("No results in the loaded map
area — try zooming out first") is accurate for the *fallback* tier; when
the region-wide tier is active the message undersells it slightly (a true
miss within 20km, not just "not currently on screen") — a small, known
wording gap, not a functional one.

### 2.3 Why no separate per-region data file

The original plan's SQLite+FTS index and GraphHopper graph both would have
needed a second one-off, computer-side preparation step before this feature
worked at all — on top of the existing PMTiles `pmtiles extract` recipe in
`docs/offline-maps.md`. Querying already-rendered features needs none of
that: it works the moment a PMTiles archive (or downloaded tile region) is
installed, with zero additional setup. The viewport limitation this
originally carried (§2.1/§2.2) turned out to matter too much to live with —
see Pivot note 2 above — so `RegionDataProvider` now reads that same
already-installed archive directly instead of going through MapLibre's
renderer, which removes the limitation without reintroducing a second
prepared file: it decodes the one file that was already there.

### 2.4 Online fallback: not built

`INTERNET`/connectivity plumbing already exists in the app (for the weather
widget), and nothing here prevents adding an online geocoding/routing
fallback later. It wasn't built in this pass — see §7.

## 3. Data model

No new *persisted* on-device files (contrast with the original plan's
`routing/`/`search/` directories under `maps/` — neither exists; both
engines read the same installed `.pmtiles` file the map already uses,
nothing extra to generate or ship). New in-memory/persisted types, all in
`util/RouteModels.kt`:

- `SearchResult(name, kind, position, distanceMetres)` — `kind` is
  `ROAD`/`PLACE`/`POI`.
- `SavedPlace(label, latitude, longitude)` — persisted via
  `AppSettings.recentDestinations: List<SavedPlace>`
  (`SettingsRepository`'s `RECENT_DESTINATIONS_JSON` key, same
  Gson-over-DataStore pattern `shortcuts`/`widgetLayout` already use).
- `RouteManeuver(instruction, distanceFromStartMetres, pointIndex)`.
- `RouteResult(points, distanceMetres, maneuvers)` — `durationSeconds` is a
  computed property off the flat-speed estimate.
- `RouteProgress(distanceRemainingMetres, nextManeuver,
  distanceToNextManeuverMetres, offRoute)`.
- `NamedLine(points, name)` / `NamedPoint(name, kind, position)` — the
  source-agnostic shape both the region-decode path and the rendered-
  viewport fallback convert into, so `OfflineRouter`/`OfflineGeocoder`
  don't need to know which one produced their input.

## 4. Dependencies

**None added.** No GraphHopper, no SQLite/FTS access layer, no new Retrofit
service, no protobuf/vector-tile library. The PMTiles container format and
the MVT (vector tile) contents inside it are both hand-decoded in
`util/pmtiles/` — see Pivot note 2 for why that was judged lower-risk than
adding a dependency for either.

## 5. Code map (what actually exists now)

- `util/pmtiles/PmTiles.kt` — PMTiles v3 header + directory reader, hand-
  ported from the official reference implementation; `readTile(z,x,y)`.
- `util/pmtiles/VectorTile.kt` — minimal MVT protobuf decoder: named
  line/point geometry only, ported from the public `vector_tile.proto`.
- `util/pmtiles/TileMath.kt` — slippy-map tile⟷lon/lat conversion, plus
  `GeoBox` (a plain lat/lon bounding box).
- `util/RegionDataProvider.kt` — ties the three above together: given a
  `GeoBox`, decodes the installed archive's covering tiles (capped,
  zoom-adaptive — see Pivot note 2) into `NamedLine`/`NamedPoint` lists.
  Caches the opened archive, keyed on file path + last-modified, so
  re-opening/re-parsing the header and root directory on every search
  isn't necessary.
- `util/RouteModels.kt` — data classes, §3.
- `util/OfflineRouter.kt` — routing graph (region-decode first, rendered-
  viewport fallback), Dijkstra, maneuver generation, route progress
  tracking. §2.1.
- `util/OfflineGeocoder.kt` — same two-tier name search. §2.2.
- `model/NavDestination.kt` — added `SEARCH`.
- `data/AppSettings.kt` / `data/SettingsRepository.kt` — added
  `recentDestinations`, persisted.
- `viewmodel/LauncherViewModel.kt` — new "Search & routing" section:
  `setLiveMap()` (receives the live `MapLibreMap` + viewport size from
  `MainActivity`, since the view model owns no map of its own),
  `updateSearchQuery()`/`searchResults`, `activeRoute`/`routeProgress`
  (the latter a `combine()` of `activeRoute` and live location, same pattern
  `isDayMode` already uses), `startRoute()`/`startRouteToSaved()`/
  `cancelRoute()`, `removeRecentDestination()`.
- `ui/screen/SearchScreen.kt` (new) — mock 5b: field, results list, recents,
  a drawn-but-inert dictate icon.
- `ui/widget/MapWidget.kt` — new `route: List<LatLng>?` and `onMapReady`
  parameters; `ROUTE_SOURCE_ID`/`ROUTE_LAYER_ID` `GeoJsonSource` + `LineLayer`
  registered the same reload-surviving way the vehicle marker's own
  source/layer are (`setupRouteLayer`, mirroring `setupVehicleLayer`), each
  explicitly anchored above/below the other via `addLayerAbove`/
  `addLayerBelow` so z-order (vehicle marker on top of the route line) holds
  regardless of which of the two `LaunchedEffect`s happens to run first.
- `ui/screen/EvoqueHomeDashboard.kt` — `ManeuverCard` (replaces the clock
  top-left while a route is active) and `TripCard` (replaces the search
  button bottom-right), both plain text in the existing `ink`/`inkMuted`/
  accent language — no new glass/background panel, consistent with this
  dashboard's existing chrome (and with this feature's own `SearchScreen`
  button having had its background removed per later feedback in this same
  session). Forwards `onMapReady` down from `MapWidget`.
- `MainActivity.kt` — collects the new view-model state, wires
  `onOpenSearch`/`onMapReady`/`activeRoute`/`routeProgress`/`onCancelRoute`
  into `EvoqueHomeDashboard`, adds the `SEARCH` branch to the destination
  `when`.
- `res/values/strings.xml` + `res/values-fr/strings.xml` — guidance strings.

## 6. Guidance camera — not changed

§5.7 of the original plan proposed tightening the camera's follow zoom/
bearing while guiding. **Not implemented in this pass** — the camera behaves
identically whether or not a route is active. Flagged in §7; the existing
follow/ease loop in `MapWidget` is the right place to add it later (a
parameter change to that effect, not a new camera system), it just wasn't
done here.

## 7. What's left — real gaps, not polish

- **No automatic or manual rerouting.** `RouteProgress.offRoute` exists and
  is computed every time progress updates; nothing reads it yet. This is the
  single biggest gap between what's built and a usable nav experience —
  leaving a route today means the maneuver/trip cards keep pointing at a
  route the vehicle no longer follows, with no recovery but manually
  cancelling from the trip card.
- **No guidance-specific camera behaviour** (§6).
- **No online fallback** (§2.4) — on a unit with a live connection but no
  local PMTiles archive installed, there's still nothing to search/route
  against beyond the rendered-viewport fallback.
- **Search/routing still bounded** (by design, not an oversight): 20km
  around the search origin, or the start/destination pair plus 3km, capped
  at 400 decoded tiles. A destination genuinely further than that — or an
  archive so sparse at the chosen zoom that 400 tiles don't reach 20km —
  still won't resolve. Bigger than "whatever's on screen," not unlimited.
- **Voice/TTS** — out of scope by design (§1), not a gap, but worth
  restating since the mock implies it.
- **The PMTiles/MVT decoder (`util/pmtiles/`) is unverified against a real
  archive.** This is the important caveat, more than the general "not
  tested on a device" one below: it's genuinely new binary-format parsing
  code, ported from reference implementations but never run against actual
  bytes, because no `.pmtiles` file exists in the environment this was
  built in. The header/directory parsing, the Hilbert tile-id math, and the
  MVT protobuf decoding are all exactly the kind of code where a subtle
  off-by-one or a misread field only shows up against real data. It fails
  closed by design (every stage is wrapped to return null rather than
  crash or misread silently past a bad assumption), so a bug here should
  degrade to the rendered-viewport fallback rather than break the app —
  but "degrades gracefully if wrong" is not the same as "verified correct."
  This should be the first thing checked against a real installed archive.
- **Nothing in this feature has been tested on a real device against real
  map data in this session** — no running emulator, no GPS fixture, no
  installed PMTiles archive were available while this was built. It
  compiles and assembles (`./gradlew :app:assembleDebug` succeeded), but
  that's a syntax/type check, not a correctness one. Treat all of §2 as
  implemented-but-unverified until tried on the unit.
