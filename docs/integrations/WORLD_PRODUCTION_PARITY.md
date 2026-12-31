# World production refinement — source audit and acceptance

Baseline: PR #345 `0ade8ac633d7bbe145d8125f5a331243253f83bc`. Owner rejected the old stacked-form presentation. This audit distinguishes implemented source behavior from upstream feature parity, emulator and physical validation. The new workspace's native map is primary; search, layer/time filters, inspect and handoff controls are contextual overlays.

## Exact source and licence

Audited the actual checkout of [God's Eye View 28debdaf2fba6f00ca866d9ebac1ea18cbed5c73](https://github.com/bilawalsidhu/gods-eye-view/tree/28debdaf2fba6f00ca866d9ebac1ea18cbed5c73), MIT © 2026 Bilawal Sidhu; existing baseline attribution remains. The upstream README (feature overview and *What's on the Globe* table), layer directories, DATA_SOURCES.md and each adapted file were inspected. No wholesale web/GPU/runtime, brand, imagery or proprietary datasets imported.

| Actual upstream source at this commit | Native adaptation |
|---|---|
| `src/layers/earthquakes/source.js`, `records.js`, `model.js`; `src/geoDistance.js` | Existing validated WorldSnapshot and ExploreEngines remain; controls now spatially select records and preserve cache metadata. |
| `src/data/firmsCsv.js` | Existing WorldThermal parser remains. Explicit user CSV import, actual 5° aggregated cells rendered together with the map; never store or display individual FIRMS points. |
| [`src/search/coordinateParser.js`](https://github.com/bilawalsidhu/gods-eye-view/blob/28debdaf2fba6f00ca866d9ebac1ea18cbed5c73/src/search/coordinateParser.js), blob bbcd1f0244209b51b1f3086232fb78e303212468 | WorldCoordinates actual Kotlin adaptation of decimal, DMS, strict 2D WGS84 geo URI grammar, optional axis letters, unambiguous token split, range and contradiction rejection. Grid references and full plus codes explicitly not adapted yet. |
| [`src/data/placeBelow.js` nearPlace](https://github.com/bilawalsidhu/gods-eye-view/blob/28debdaf2fba6f00ca866d9ebac1ea18cbed5c73/src/data/placeBelow.js), blob 1f1b24bb05013db2f2c015b9b453aa1b511af891 | WorldPlaces.near adapts latitude band, wrapped longitude, true Haversine radius and prominence tie breakers (lowest scalerank, then highest rank_max, then nearest). Search filters the same City index by name, prefix and rank; no network geocoder. |
| `src/render/camera/anchoredZoom.js`, `src/locations.js`, `src/maps/globeEngine.js`, `src/ui/locationSearch.js` | Audited camera/view and selection workflows. Existing native orthographic projection retained with inverse screen picking, north-up gestures, bounded 1–8× zoom, wrap-aware flat map, zoom/reset buttons and recentering. Not a port of Cesium eye/standoff/orbit/terrain model. |

Additional **public-domain** input, distinct from the MIT code: Natural Earth `ne_10m_populated_places_simple` at canonical commit `ca96624a56bd078437bca8184e78163e5039ad19`. Upstream `src/data/local_data/natural_earth/README.md` and `DATA_SOURCES.md` explicitly identify the curated data as public domain (https://www.naturalearthdata.com/about/terms-of-use/). Actual exact immutable [upstream populated_places.json](https://github.com/bilawalsidhu/gods-eye-view/blob/28debdaf2fba6f00ca866d9ebac1ea18cbed5c73/src/data/local_data/natural_earth/populated_places.json), blob `f93aaef28ac688d4b733d94aa4f14daf7f32d04a`, **229,461 bytes**, SHA-256 `05c33420af47d44f9ff736393b327e3c2ca04a0aed44dc9033348187f1efc667`, 7,342 city rows. Canonical input SHA-256 `fd3fa867a320cbd5c5b6bb5bc550afeec2939fb2cef688e508007282a55ac42f` (exact metadata embedded in curated pack). Pack installed byte-for-byte at assets/world/populated_places.json, exact unique CI licence rule and components.tsv row. Land asset retains prior pin and hash. No newer upstream version is substituted.

## Feature-by-feature inventory

Status refers to this native source candidate. **Implemented** = real native equivalent of described scope, not completion of all upstream variants. **Partial** = some real functionality but omitted dimensions or upstream refinements. **Missing** = not adapted; no dead control implies otherwise. **Excluded** = incompatible with project constraints (privacy, licensing, metered services, or desktop/browser GPU host); some might otherwise be technically possible.

| Upstream capability / layer | Native status | Concrete scope or gap |
|---|---|---|
| Earth globe navigation (camera, pan, zoom, orientation, reset) | Implemented native subset | Orthographic pan, pinch, buttons, return full zoom without losing centre; flat map wraps dateline; north-up only, no terrain tilt/orbit/smooth flight. |
| Map stack, natural Earth coastline + populated cities | Partial | Exact public domain land and 7,342 places, offline; no Esri/OSM tile network, Cesium terrain, Google photoreal 3D city tiles. |
| Keyless place search | Partial | Actual offline city names, cached event names, decimal/DMS/2D WGS84 geo URI, strict validation. UTM/MGRS/plus codes, country/admin polygons, landmark geocoders absent. |
| Context / Inspect / nearby | Implemented for supported sources | Screen tap inverse projection, visible marker hit, prominent near city, selected event, thermal cell, source coverage and weather; no all-layer nearest contacts or individual tracking. |
| USGS earthquakes | Implemented scoped | Fixed public USGS fetch, normalized IDs and timestamps, snapshot restore, 24h/7d/30d bounded by cached coverage, minimum magnitude/depth/place/radius, marker selection and actual event details/exports. Cached-only in absence of refresh. |
| NASA FIRMS / active fires | Partial | Explicit user CSV, coarse 5° cells only; import age/acquisition period/reject count, thermal summaries; not confirmed fires, no keys/exact points/live FIRMS API. |
| Fire perimeters | Missing | Upstream polygons and perimeter data-source licence not ported. |
| Weather point inspection | Partial | Open-Meteo via existing TodayRepository, explicit target point, age/freshness, contextual result, Office handoff. |
| Wind / GFS/ECMWF streamlines | Missing | Forecast field/raster rendering not implemented, no simulated wind. |
| Observed weather timeline / NOAA nowCOAST radar, clouds, lightning | Missing | Actual time-series raster fetching and playback not implemented. |
| Cyclones / forecast cones | Missing | NHC/CPHC/JTWC advisory feeds and polygon visualization not ported. |
| Air quality / OpenAQ / US AQI field | Missing | Worldwide AQI tiles and field source not imported. |
| News | Missing | No location-linked news feed or publisher/summarization licence work. |
| Recent imagery / Sentinel-2 STAC/COG | Missing | Keyless imagery APIs and native raster decoders not implemented. |
| Ghost maps / historic imagery | Missing | No KML/historical raster catalogue. |
| Shipwrecks | Missing | Archaeological dataset not ported. |
| Submarine cables; datacentres, dams | Excluded / missing | Infrastructure targeting unnecessary; TeleGeography bundled NC data explicitly excluded, no commercial-use assumption. |
| Public wildlife sightings | Missing | Privacy-sensitive precise locations excluded; no aggregated dataset adopted. |
| Space launches / public missions and astronomy | Missing | No orbit/replay/calendars; live individual tracking excluded. |
| Satellites / TLE passes | Missing / excluded | Benign astronomy not implemented; no military or individual-target tracking. |
| GNSS integrity | Missing | No GNSS interference heatmap/service. |
| Radio worldwide | Missing | Upstream audio and station metadata/stream terms not imported; no replacement engine. |
| SDR/local ADS-B | Excluded | Local receiver input/tasking and tracked aircraft incompatible with this privacy-bounded natural-hazards scope. |
| Civil live flights/aircraft, military flights, cockpit/live fleet/trails/follow | Excluded | No tracking people, aircraft, vessels, drones or vehicles; no individual contact lookup, procedural model or live feed. |
| Live vessels / marine AIS; traffic | Excluded | No tracking vessel/person/vehicle movements. |
| CCTV mesh/public cameras/street-level/ALPR | Excluded | No camera monitoring, number-plate locations or surveillance feeds; third-party service terms and privacy constraints. |
| Transit buses/rail/bikeshare | Excluded / missing | No live individual resource tracking; public aggregate schedules not ported. |
| Directions / OSM places | Missing | Offline named cities only; no routing, OSM geocoder or tile reliance, no unreviewed new service. |
| Mapped military installations, drone/prohibited airspace, US temporary flight restrictions | Excluded | No military intelligence/targeting or airspace tracking functionality. |
| Detection overlay / sensor skins / military HUD | Excluded | No surveillance/targeting overlays, synthetic sensor looks or unrelated decorative gradients. |
| Voice Whiteboard / Draw / routes / scene Director / camera tours | Missing | Drawing, route geometry, scene packs, shareable cinematic camera tours not implemented. |
| Share links, scene import and authored camera move playback | Partial | Private persisted camera/layers/filters; explicit user Office/Learning/Chat handoff of supported data with provenance. No live target URLs or scene web bundles. |
| AI voice analyst and MCP tools | Partial | Existing Aksara Chat provider path and Brain approved Explore reader preserved, selected-data draft with source/age and no automatic execution. No separate Gemini/MCP/voice renderer from upstream. |
| UI/layer controls & search experience | Implemented scoped | Map-first native workspace, compact global family icons, contextual layers/settings/search/detail overlays, visible freshness/coverage and representative workflows. No external UI/brand. |

These exclusions and missing items are not 100% original upstream parity. Upstream feature catalog includes a web renderer (Cesium), API services, live tracking and third-party limitations; copying them would violate the owner's Kotlin/native and privacy constraints or require separate review. No new runtime/dependency/native library, account or paid service.

## Validation

- Pure native Kotlin tests: `WorldNavigationTest` strict coordinate syntax/ambiguity, orthographic inverse roundtrip, hidden hemisphere and antimeridian picking, flat wrap, bounded zoom/pan, offline ranking and actual 7,342-row pack.
- Existing `ExploreAdvancedDeviceTest` retains production saved snapshot/retrieval, thermal aggregation, map asset checks.
- New `WorldWorkspaceDeviceTest` opens real Compose workspace with explicitly saved local QA fixture. On-device coverage: offline named city search, actual map centre, zoom, switch modes/light-dark-glass, FIRMS layer, event detail, Office handoff, time range exceeding cached coverage. Screens saved for actual emulator, not fabricated. Test intentionally uses local sample data for repeatability, not a claim of live USGS or phone test.
- Device tests must be scheduled in Forge suite; full exact-head CI and owner physical APK validation remain pending. No metric or screenshot from this local workspace claims Android runtime proof.

## PR #350 — approved final workspace refinement

Combined main baseline `da91a045d88ed5b2bc9ed6244f4d8d30e2391071`. Rechecked actual upstream HEAD `661cd4479dfdfdf4caa777ae76b3a7211dd636a2` against the existing `28debdaf` pin: seven files differ (web HUD place-label thresholds, web SetupPlace styling, tests and changelog). The MIT LICENSE blob `fd010941da428f9a12340631493e2f416ff2dad2`, all seven adapted source blobs listed above and exact populated-place asset remain unchanged. Native orthographic zoom does not represent the web engine's physical camera altitude, so do not transplant its metre thresholds or pretend HUD changes are native feature parity. The existing reviewed source/asset pin and attribution remain valid. Verified installed pack SHA-256 `05c33420af47d44f9ff736393b327e3c2ca04a0aed44dc9033348187f1efc667` and land SHA-256 `9e0729ee253ca7d7a5c4ae9395fb1902264c5377c52e224d13dd85010e2835d9`.

- Globe gets the remaining weighted viewport, shared single-row time selector, two compact zoom controls, real selection/coverage card, and one Search / Layers / Locate / Inspect toolbar. Secondary menu retains actual USGS refresh, filter, event list/share, flat-map and reset. Search and all layer/inspect/weather/handoff flows remain actual working routes. Locate centres a user-selected public place/coordinate or map centre; it does not request device location.
- Private atomic v1 view record now optionally stores selected validated snapshot event ID and coarse thermal-bin ID, in addition to camera, layers, period and filters. Old files remain readable; no raw thermal detections or new permissions. Reduced optional geography failure impact: packaged land/cities failure no longer blocks cached observations and coordinate tools. Debounced place/event search runs only for the active panel on the existing cancellable worker, not on each UI frame; actual RAM/GPU/battery measurements remain unverified.
- Device regression covers the real selected card/magnitude, Locate and Inspect, More/event list/Office handoff, disposal/recreation restoring selected ID and layer, existing theme captures and explicit coverage warning. Emulator/physical/live provider evidence for this candidate is pending; no unsupported feature, data service or runtime is added.
