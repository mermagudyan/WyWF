# Changelog

Written in plain language — every change, explained so anyone can understand.

## 2.0.1
**This update contains fixes and changes since WyWF 2.0.0.**
### Changed
- **Seed history uses the same world creation flow as Find.** After restarting
  Minecraft, reopen the results for the same search and pick a seed. WyWF
  restores the information needed to create and preview that world without
  rerunning the search.

### Fixed
- **WyWF appears in the world list.** Worlds created from search results keep
  their WyWF name when you return to Minecraft's world list.
- **3D maps fill in missing terrain.** The preview uses saved chunks where
  available and generates missing chunks, even when the world has already
  saved part of the area.
- **Saved 3D maps open on Minecraft 26.4.** WyWF reads terrain and biomes
  saved by 26.4 as well as worlds carried forward from 26.3.
- **Preview worlds keep their game rules.** WyWF copies saved game rules when
  it opens a temporary world for the map.
- **In-game maps use the current world's seed.** WyWF ignores saved map data
  that belongs to a different seed.
- **Distance limits keep their search conditions.** A request such as
  `never within 64 village` keeps the instruction to find an area without a village
  within 64 blocks. A count and distance can be combined in either order, such
  as `exactly 2 within 128 village` or `exactly 2 village within 128`.
  `only within 64 village` requires exactly one match in that area.
- **The in-game map refreshes changed terrain.** Surface tiles update when
  blocks change in a loaded chunk.
- **The atlas keeps more exploration history.** It reads large indexes and
  recovers from interrupted writes so new visits can still be recorded.
- **Saved maps read large chunks kept in separate files.** The preview can
  load chunks Minecraft stores in external `.mcc` files.
- **Search recovers from invalid settings.** WyWF falls back to a valid
  search mode when the saved value is unknown. A time limit or candidate count
  below the supported minimum is raised to that minimum when settings load.

## 2.0.0
### New
- **A visual search constructor.** The compass next to the seed field opens a
  map and a list of conditions. Place biome and structure markers, edit their
  distance ranges, and lock conditions you want to keep while revising a query.
  Use a preset to start with a prepared combination and its search center
- **More ways to express a search.** Combine conditions with `AND`, `OR`, `NOT`
  and parentheses, ask for exact or minimum and maximum structure counts,
  and narrow supported targets with structure tags. The syntax and suggestion
  screens help identify conflicting conditions and edit the request
- **More abandoned camp variants.** Search for a camp in a specific biome on
  versions that have camps. For example, look for a cherry grove camp, a
  dappled forest camp or a snowy taiga camp
- **Icons for structures.** The constructor and maps show matching icons for
  villages, witch huts, ruined portals, abandoned camp variants and other
  structures
- **Search for items in structure chests.** Use the item picker to select
  quantities and a container type where available. The game checks whether a
  single chest contains the requested items. Loot advice flags items or quantities
  the chosen chest cannot supply
- **Verify worlds with the local server.** Optional verification checks actual
  generation before presenting a candidate as confirmed. A verified preview can
  be opened as the world you play in. The map and results show which evidence
  comes from generation and which comes from offline estimates
- **Browse candidate cards.** View candidate maps, open the details, and copy the
  seed or search-center coordinates. `Search more` adds candidates to the list.
  `Verify on server` checks the collected candidates on every page. The layout
  is shared by offline and server-verified results
  Selected confirmed worlds have an animated border in the palette for the
  running Minecraft version
- **Reuse searches from history.** For the same query and world settings, reopen
  saved offline candidates with their positions and biome distances, or recheck
  saved server-mode seeds against the current world generation
- **Explore maps before creating the world.** Zoom and pan through General,
  Biomes, Top view and Terrain views. Switch between supported dimensions, show
  structure layers and biome borders, inspect a cave-biome slice, or color the
  terrain by temperature, water, steepness or coverage of the query conditions.
  Generated top blocks are shown where terrain is available
- **Inspect local terrain in 3D.** Open the relief view from the map and rotate,
  pan or zoom around the area. Underground shadows and underwater fog hide the
  edges of the terrain cut. The End view can also use GPU rendering when the
  option is enabled. Biome color variations are stable for the same seed,
  and nearby water colors blend across biome boundaries
- **Open maps for worlds you already have.** The world list can open saved WyWF
  maps with the original search details. The in-world map marks your position
  and can show visited chunks, matching structures and recorded discoveries
- **New menu controls.** Target editors and context menus share layered controls.
  Dropdowns reveal text and icons inside their borders as they open, and can
  open upward when there is more room there. DIY Lib supplies the shared controls,
  vanilla-style buttons and keyboard navigation
- **Ice Caves on Minecraft 26.4.** Find them through seed search, pick them in
  the constructor, or view them on the underground biome map

### Changed
- **Minecraft-specific builds.** For WyWF to work, you need the DIY Lib
  build for the same Minecraft version
- **Search filters do less expensive work.** If a candidate already fails a
  structure condition, the search can skip the biome samples. Fast placement
  checks narrow the pool before deeper offline validation and optional local
  server generation
- **Choose a seed before creating the world.** A completed search opens the
  results screen instead of going straight to world creation. You pick the seed
  and confirm before creating an unchecked world with server verification off
- **The progress screen shows each stage.** The new layout displays the query
  as WyWF understood it, the scan rate and active threads, and how many seeds
  remain to be verified. If the search hits a limit, you can review found seeds,
  revise the query or keep searching
- **Settings are grouped inside the constructor.** Related options have gold
  headings and ordinary labels are easier to read. Sliders expose their current
  value and show clearly when another setting locks them
- **“Did you mean?” and related dialogs use the same style.** Text wraps in a
  textured panel with an animated accent and standard Minecraft buttons. The suggested
  words are highlighted so you can see what would change before applying them

### Fixed
- **Nearby abandoned camps are found correctly.** `abandoned camp near me`
  checks the nearby placements against the search center and reports the
  nearest matching camp within range [(#1)](https://github.com/mermagudyan/WyWF/issues/1)
- **Cave-biome distance ranges are respected.** A search for lush caves
  between two distances now checks that interval during both the first search
  and the deeper check, so a nearby patch outside the requested range cannot
  stand in for a match
- **Closing a search stops that run.** Leaving the progress screen cancels the
  work. A result that finishes after cancellation can no longer change the
  current screen or mix into the next search

## 1.4.1

Two jars, one native library. `1.4.1+26.x` is for Minecraft 26.1–26.2
(`>=26.1 <26.3`) and `1.4.1+26.3` is for Minecraft 26.3 and later
(`>=26.3`) — the loader enforces the split, so a jar simply refuses
to start on the wrong game. The cubiomes DLL inside both jars is
byte-identical: one library carries the generation for every 26.x
slot, and the slot follows the running game (26.1 vs 26.2 vs 26.3),
so a newer slot never invents content the game does not have yet.
(The 1.21.x line ships separately at version 1.4.1.)

### New
- **26.3 content is searchable.** `dappled forest` /
  `пятнистый лес` and `abandoned camp` / `заброшенный лагерь`
  work on 26.3, including in the speed-up mode. On older versions
  these words are skipped with a log note instead of breaking
  the search.
- **Nether fossils can be found.** `nether fossil` /
  `незер-ископаемое` is now a searchable structure, including in the
  speed-up mode.
- **Sulfur caves use the speed-up mode.** `near sulfur caves` now runs
  through the fast native library instead of the slow fallback path —
  before, these searches never touched it.

### Changed
- **Correct world generation for 26.x.** The built-in speed-up library
  is rebuilt from the current cubiomes fork, so it computes actual
  26.x generation instead of 1.21-era math. In practice this means
  sulfur caves and pale-garden placement now match the game. A
  300-seed audit against the old library showed zero unexplained
  differences — every change is new 26.x content.
- **26.3 port of the Java samplers.** Mojang refactored the density
  API in 26.3, so the reusable climate and terrain samplers are
  rewritten on the vanilla per-seed calls; the hand-mirrored
  internals are deleted and the access widener is empty. Parity
  tests prove bit-identical climate sampling and exact heights.
- **Quiet logs, opt-in debug.** Normal play logs almost nothing now:
  the per-search chatter (query echo, worker lifecycle, progress,
  deep-verify verdicts) prints only with `-Dwywf.debug=true`.
  Genuine failures still log loudly, with details.
- **Spawn-centered search is ~4× faster.** Each seed costs about 5ms
  instead of 22ms: a cheap spawn estimate goes first, the last-resort
  land hunt samples one biome grid instead of up to 512 individual
  lookups, the game's own sampler almost never fires, and bulk mode
  skips a height lookup whose result it threw away anyway.
- **Village variants are ~3× faster.** `plains village`,
  `desert village` and friends now check only their own variant
  instead of all five — with identical verdicts by construction.
- **Fewer trips into the speed-up library.** Biome checks cross over
  once per search area instead of once per sampled point, and
  structure viability for a whole area resolves in one call instead
  of one call per candidate.
- **No wasted fallback hunt.** When the native finder already returned
  a usable spawn point (even over water, where the game itself would
  spawn you too), the search takes it instead of running a full
  spiral search.
- **The BOTH search center is retired.** It silently preferred ORIGIN
  matches and hid SPAWN ones, which confused more than it helped.
  Existing BOTH settings automatically become ORIGIN. Per-term search
  centers arrive in 2.0.0.

### Fixed
- Searches for flower forests, windswept forests, trail ruins, trial
  chambers, mineshafts, warm/lukewarm/cold/frozen oceans, snowy
  beaches and stony shores used the wrong internal numbers, so they
  silently never matched (or matched the wrong place) when the
  speed-up mode was active. All resolve correctly now.
- A forbidden-structure check in the final verification was stricter
  than the main search and could reject good candidates.
- **Placements no longer veto each other.** When one placement of a
  structure fails its biome check, the remaining placements are still
  tried — before, a single failing placement could throw away a good
  seed.
- **No more phantom structures near sulfur caves.** On 26.2 the native
  library reports witch huts and buried treasures that do not exist in
  the game when sulfur reaches the surface (upstream issue). Such
  candidates are now vetoed when sulfur is their surface biome;
  underground structures and deep sulfur are unaffected. Regression
  seeds included.
- The native version slot now follows the running game (26.1 vs 26.2
  vs 26.3): one library carries every version, and a newer slot than
  the game would invent content that does not exist yet.

### Credits
- Fast native math is cubiomes by
  [Cubitect](https://github.com/Cubitect/cubiomes), via the active
  fork by [xpple](https://github.com/xpple/cubiomes). The library
  ships inside the mod — nothing is ever downloaded at runtime.
  Build sources, the build script and SHA-256 hashes are published
  with each release for verification.

## 1.4.0


### New
- **Much faster searches.** The mod now uses a built-in speed-up library
  when available. Biome checks become up to ~50× faster. It turns on by
  itself, and if the library is missing, the mod quietly keeps working
  the old way.
- **Nether structures finally work.** Searching for `nether fortress`
  or `bastion` now finds real seeds. Before, these searches almost
  always came back empty when the speed-up mode was active.
- **Cave biomes work with "under".** Queries like `under lush caves`
  now return results — before this version, they never did.
- **Smarter spawn fallback.** When the game's own spawn finder comes up
  empty, the mod now searches around for the nearest sensible spot
  (plains, forest, taiga, meadow, sunflower plains) within a few
  thousand blocks, instead of just guessing next to the origin.

### Changed
- **Spawn-centered search is more accurate.** Each seed now gets its own
  spawn position and terrain height (before, many seeds shared the same
  wrong height and an approximate position). When the predicted point
  lands in water, nearby dry ground is preferred.
- **Strongholds are placed correctly.** Each seed now gets its own true
  ring positions. Before, seeds that differed only in their upper bits
  shared one wrong set, giving both false finds and missed finds.
- **Renamed biomes match again.** Looking for snowy plains, windswept
  hills, old growth pine taiga, wooded badlands and friends now works
  together with the speed-up mode — before, these biomes silently
  never matched there.
- **Village phrases work again.** Combinations like `plains village`,
  `desert temple`, `snowy village` are recognized as one thing again,
  and asking for a nether fortress, bastion or end city by name works.
- **`some` counts honestly.** Asking for `some 2 stronghold`,
  `some 2 mansion` and similar now truly requires that many — before,
  one instance was enough.
- **Even faster.** Removed hidden disk writing inside the speed-up
  library that slowed down every checked seed, and sorted query parts
  once per search instead of once per seed.
- **More reliable caching.** An internal mix-up that could rarely swap
  two different search results has been eliminated.
- **Calmer logs.** Normal, successful events no longer shout like
  warnings; genuine failures now report full details.
- Small cleanup in the settings screen layout.

### Fixed
- Searches centered on the spawn point no longer reject every seed up
  front when structures are requested.
- A crash while predicting the spawn point could silently stop a whole
  search thread mid-run. It now skips just that one seed.
- Very rare race: clicking "Create World" at exactly the wrong moment
  could create a world with the wrong (or zero) seed.
- Rare freezes and corrupted results when many search threads shared
  one lookup table.
- Saved search reports no longer scramble when several threads write
  them at once.
- The speed-up library's helper objects are properly released after
  each search instead of leaking memory.
## 1.3.0

### New
- **`only` modifier** (`only`, `just`, `single`, `только`, `лишь`,
  `одна`): accept seeds with exactly one instance of the structure
  nearby. Example: `only desert pyramid` — exactly one pyramid within
  roughly 500 blocks.
- **`between` modifier** (`between`, `mid`, `middle`, `от`, `между`,
  `диапазон`): the structure must be within a specific distance range.
  Examples: `village between 500 to 800`, `500..800 village`,
  `деревня от 500 до 800`. Separators `..`, `to`, `do`, `до` all work,
  including glued forms like `500..800`.
- **`some N` count**: choose how many you need.
  Example: `some 4 village` — at least 4 villages within ~320 blocks.
  Plain `some village` still means "at least 2".
- **Modifiers shown in the search log**: you can see exactly how your
  request was understood, e.g. `some 4 minecraft:village`.
- **Settings screen via Mod Menu.** All options in a tidy categorized
  menu with sliders and toggles. Uses optional companion libraries —
  without them everything still works through the config file. Options
  include: query language, thread mode, scan radii, sample step,
  candidate count, stop-at-first, sort-by-distance.
- **"Did you mean?" suggestions.** Misspelled words get corrected using
  letter-skeleton matching: "vllg" → village, "dsert" → desert,
  "mnsn" → mansion. Shows all corrections at once, even when every
  word in the query is misspelled.
- **Exclusion zones respected.** Structures that vanilla blocks because
  another structure set sits too close are now correctly rejected.
- **Wider spawn-block scanning.** The block you will stand on is now
  predicted across a ±32 block area (matching how the game itself
  hunts for a spawn spot), not just the exact corner.
- **Sort candidates by distance.** Optional: the final seed is picked
  so the nearest structure is as close as possible, instead of random
  among candidates.
- **Time limit.** Maximum search time before stopping (default
  30 minutes, minimum 5). When reached, a dialog offers: take the best
  candidate so far, double the limits and continue, or cancel.
- **Seed limit.** Hard cap on how many seeds may be checked (default
  10 million). Same dialog when reached. Values below the minimums snap
  up to the minimum.
- **Automatic biome for structures.** If a structure lives in one
  obvious biome and your query doesn't name one, it is added for you:
  mansion → dark forest, desert pyramid → desert, witch hut → swamp,
  ocean monument → ocean, desert village → desert, plains village →
  plains, taiga village → taiga, savanna village → savanna, snowy
  village → snowy plains, and so on.
- **Village variants resolve correctly.** Named variants (desert
  village, plains village…) are matched back to the general village
  when checking placement, so requesting them no longer discards every
  seed by mistake.

### Changed
- **Clearer distances.** `near` = 200 blocks, `in` = 64 blocks,
  `far` = 500–1000 blocks (used to be ~1000–2000), `some` scans within
  320 blocks, `only` within 500.
- The "never" check no longer runs a pointless extra pass that could
  never help; the main check handles it fully.
- Re-counting structures for `some`/`only` now respects which biomes
  they may generate in.

### Fixed
- `never plains village` wrongly accepted seeds that DID have a village
  nearby.
- `some 4 village` counted villages much farther away than promised
  (up to 640+ blocks instead of 320).
- A trailing range like `village 500 to 800` sometimes wasn't attached
  to the village.
- Distances outside your chosen range were shown in results for
  `between` queries; now filtered.
- Cave-biome sampling for `only`/`between` used too coarse a grid and
  could miss underground biomes entirely.
- Range checks for cave biomes measured the wrong thing and could
  accept wrong seeds.
- Glued ranges written as one word (`500..800`, `500до800`, `500to800`)
  now parse everywhere.
- Several rare crashes/freezes when multiple search threads shared one
  lookup table.
- Another race where two threads could briefly see a half-built
  sampler.
- A leftover "search stopped because…" message could leak into the next
  search's summary.
- Asking for two structures that share a natural biome added that biome
  twice.
- In "near xyz village", the word `near` could stick to `village`
  instead of being dropped along with the unknown word `xyz`. Modifiers
  now reset when a word is ignored.
- All search threads were named identically, making problem reports
  harder to read. They are numbered now.
- The progress counter undercounted in one search mode when a seed
  errored out.
- Startup warnings about duplicate word definitions removed (the
  duplicates were merged into the surviving entries).
- The word "woodland" belonged to the forest biome but was also claimed
  by "mansion"; it now means forest only.
- Two data files lived in a folder where Minecraft tried to read them
  as translations and printed warnings; they moved somewhere safe.
- An empty (or fully unsupported) query froze the search screen on
  "Preparing…" forever; it now finishes cleanly with a message.
- Invisible text on Minecraft 26.x: text colors were written without
  the transparency byte, which made whole labels disappear. All UI text
  now renders.

## 1.2.0

### New
- **Every search word now lives in editable language files**
  (English and Russian). Words for modifiers, biomes, structures,
  objects and spawn blocks are loaded from data files instead of being
  welded into the code. The query language setting supports EN / RU /
  AUTO (AUTO merges both).
- **Many new spawn blocks** for `spawn on …`: clay, terracotta,
  red sand, netherrack, soul sand, basalt, blackstone, end stone,
  obsidian, ice, packed ice, cobblestone, moss, rooted dirt — Russian
  names included.
- **Combined phrases** resolve to the exact structure variant:
  `plains village` → plains village, `desert temple` → desert pyramid,
  `jungle temple`, `snowy village`, and the same in Russian.
- **Unknown words are reported.** Words the mod doesn't recognize are
  collected and shown, so you know part of your request was skipped
  instead of wondering why nothing matched.
- **Your settings persist.** Choices are saved to `config/wywf.json`
  and restored next time.
- **Richer results.** Each found seed lists the structures and biomes
  that matched, plus the reason the search stopped.

### Changed
- The word dictionary is fully driven by the language files; old
  built-in lists were removed.
- Revisiting the same seed reuses earlier structure lookups instead of
  recomputing them (no visible behavior change, just faster).

### Known limitation in this release
- Only English is selectable in the language menu yet; Russian and AUTO
  arrive in a later update.

## 1.1.1

### Fixed
- **Structure search rebuilt from scratch.** The old approach depended
  on a game system that simply cannot work outside a running world, and
  crashed on startup. The mod now computes structure positions itself,
  exactly like the game does:
  - evenly-spread structures (villages, temples, monuments, mineshafts,
    fortresses, bastions, end cities, ruined portals and more) via the
    game's own placement math;
  - stronghold rings recalculated per seed, including the land-search
    step, with a safe fallback when the game's tag data is unavailable;
  - rare "frequency reduction" restrictions honored;
  - each structure still checks that its biome fits.
- Internal plumbing modernized alongside the rebuild.

## 1.1.0

### New
- **Search by the block you land on.** Find worlds by spawn surface:
  `spawn on sand`, `on the stone block`, `на блоке песок`, or just
  `any solid`. (Predicted from the area's biome — close, though not
  voxel-perfect.)
- **Ruined portals in the nether** are included in portal searches.
- **Sulfur caves** are searchable — with `near`, since they only exist
  deep underground.
- **Stop at first find.** A new option ends the search the moment one
  matching seed appears — fastest possible result, fewer alternatives.
- **Patient searches relax automatically.** If a query is hard, the
  number of candidates the mod waits for ramps down from 8 to 3 after
  10 seconds, so rare queries still produce an answer soon.

### Changed
- **Faster biome searching:**
  - "near" checks stop at the first hit instead of scanning everything;
  - when a query names several biomes, the map of the surroundings is
    sampled once and shared between them;
  - cheap checks run before expensive ones, so most wrong seeds are
    rejected sooner.
- The old `on` modifier merged into `in` (~64 blocks); `on` now belongs
  to spawn-block search (`spawn on sand`).
- Dead code around spawn offsets removed.

### Misc
- The mod page now lists issue-tracker and homepage links.
