# What you Want to Find (WyWF)

A client-side Fabric mod that turns the **Seed** field in the world-creation
screen into a natural-language search bar. Describe the world you want and the
mod looks for seeds that match. WyWF 2.0.0 adds a visual constructor, candidate
cards, local server verification, and 2D and 3D maps.

## Version compatibility

![In-game compatibility table preview](.github/assets/version-compatibility.gif)

Choose matching WyWF 2.0.0 and DIY Lib 0.1.0 JARs for your Minecraft version.

| Minecraft | JAR suffix | Java | Minimum Fabric Loader |
|-----------|------------|------|-----------------------|
| 1.20.1–1.20.4 | `1.20.x` | 17 | 0.17.0 |
| 1.20.5–1.20.6 | `1.20.x` | 21 | 0.17.0 |
| 1.21.1–1.21.11 | `1.21.x` | 21 | 0.18.4 |
| 26.1–26.2 | `26.x` | 25 | 0.19.5 |
| 26.3 | `26.3` | 25 | 0.19.5 |
| 26.4 RC1 | `26.4-rc-1` | 25 | 0.20.0 |

## What it does

In **Singleplayer → Create New World → World**, click the compass next to
**Seed** to open the constructor. Pick biomes and structures on the map, set
their distances from the search center, or start with a preset. You can also
type a query into the Seed field, for example:

```
village near warm ocean
between 0..64 village AND near cherry grove
(near village OR near ruined portal) AND NOT between 0..64 ancient city
spawn on sand
```

1. Click **Find** in the constructor, or start world creation with a text
   query in the Seed field. A numeric seed still creates a world normally.
2. WyWF lists matching seeds as candidate cards. Open **Details**, copy a
   seed, or search for more candidates. The local server can verify what
   actually generates, including supported structure variants and chest
   contents. Search history can restore results for the same query and
   compatible world settings.
3. Open **Map / 3D** to inspect a candidate, then click **Create** on the
   selected result to play that seed.

Keywords are recognized in **Russian and English**.

### Maps

- **2D.** Switch between General, Biomes, Top view and Terrain. Use
  **Layers** to choose which structures appear and right-click to copy
  coordinates or open **3D view here**.
- **3D relief.** Rotate, pan, and zoom. Change the map size in chunks, view
  the Overworld, Nether or End, or use **Caves** to look underground.
  **3D view here** moves the area being loaded to the spot you clicked.
  **Go to structure** centers the view on a structure.
- **In a world.** Open the map with **M** or the compass in the pause menu.
  Explored chunks and discovered structures can be saved locally.
- **Saved worlds.** Use the compass in the world list to view saved chunks in
  2D or 3D. For older saves, WyWF asks before making a temporary copy of the map
  data. Saves from a newer Minecraft version require a compatible client.

## Query language

A query is a list of keywords, each optionally preceded by a modifier. Use
`AND`, `OR`, `NOT` and parentheses to combine conditions:

| Modifier (EN / RU)                            | Meaning                                                                                                                                 |
|-----------------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------|
| *(none)*                                      | present within the default radius                                                                                                       |
| `near` / рядом, около, возле…                 | within ~200 blocks                                                                                                                      |
| `in` / в, на…                                 | within ~64 blocks (right where you spawn)                                                                                               |
| `far` / далеко, вдали…                        | far away (~500–1000 blocks)                                                                                                             |
| `some N` / несколько, много…                  | N or more structures nearby (if the number of structures is not specified (i.e., N structures), it searches for 2 structures by default |
| `only` / только, лишь, одна…                  | exactly one structure nearby (~500 blocks)                                                                                              |
| `between x1 to x2 (x1..x2)` / между, от…      | target within a distance range                                                                                                       |
| `under` / под, снизу                          | the surface biome at that spot                                                                                                          |
| `exactly N` / `at most N`                    | count matching structures within the chosen distance                                                                                    |
| `no`, `not`, `without` `never` / нет, не, без | must **not** be present (~500-1000 blocks)                                                                                              |

Keywords fall into four categories:

- **Biomes** — `warm ocean`, `desert`, `dark forest`, `deep dark`, `lush caves`,
  `sulfur_caves` (near-only)…
- **Structures** — `village`, `mansion`, `desert temple`, `monument`,
  `ruined_portal` (incl. `ruined_portal_nether`), `nether fossil`…
- **Spawn blocks** — `grass`, `dirt`, `sand`, `stone`, `snow`, `podzol`,
  `mycelium`, `gravel`, or `any solid` block, prefixed by a trigger such as
  `spawn on`, `on the … block`, `на блоке …` (see below).
- **Objects** — `tree`, `water`, `lava` (recognized, but not searchable yet — ignored)

The dictionary lives in `KeywordDictionary` and holds many synonyms per keyword.
Multi-word keywords win over shorter ones (`dark forest` is matched as the
dark-forest biome, not `forest`).

### Spawn block

You can ask for the block at the chosen search center. This defaults to spawn.
The query must contain a *trigger* (`spawn`, `on`, `на`, `блок`, `block`,
`onto`, `встань`, `стоять`) immediately followed by a block name:

```
spawn on sand
on the stone block
на блоке песок
на любых твёрдых блоках     (any solid block)
```

- `on` / `на` here mean *spawn on*, **not** the (removed) `ON` modifier.
- If the requested block can never be a world-origin surface block (e.g.
  `spawn on lava`), the term is ignored rather than failing the search.
- `any solid` always matches.
- The search can estimate the surface block before generation. A local server
  check can use the generated world, including beaches, rivers and snow layers.

## How the search works

The search runs on a fixed thread pool (`SeedSearcher` + `SearchWorker`) and
never blocks the game thread. For every seed a `WorldContext` is built and
checked by `SeedValidator`:

- **Structures** are located from placement math
  (`getPotentialStructureChunk` + `applyAdditionalChunkRestrictions` +
  exclusion zones) — no chunk generation. Where a structure requires a
  specific biome, the biome at that spot is verified (via tags when
  available). Nether structures use a dedicated nether generator.
- **Biomes** are sampled from the vanilla `MultiNoiseBiomeSource`. When the
  native library is present, `CubiomesBridge` accelerates `getBiomeAt`. A reusable Java sampler is available when the
  native library cannot be loaded. Cave biomes
  (`deep dark`, `lush caves`, `dripstone caves` and `sulfur_caves` with
  `near`) are sampled underground at `Y≈-50`.

### Search strategy

The seed space is split 48/16: an outer loop over the low 48-bit base and an
inner loop over the high 16 bits. Before scanning the 65 536 inner seeds, a
cheap placement-only prefilter (region-scan, no biome check) can skip the
whole group. Biome-only queries at origin may optionally use a linear walk
(`0, +1, -1, …`) for small memorable seeds. Candidates go through `DeepVerifier`. The local server check can then
generate the relevant chunks and verify conditions that need block or
structure data.

### Fast sampling

Biome lookups need a `Climate.Sampler`. Building the full vanilla
`RandomState` per seed is expensive, so `ReusableClimateSampler` (and the
matching `ReusableTerrainSampler` for heights) builds the density-function
graph **once per thread** and, for each new seed, only re-creates the noise
leaves. Results are **bit-identical** to vanilla (verified by tests) while
being several times faster. When available, the native cubiomes path is even
faster.

## Configuration

Open the constructor’s **Settings** tab to configure search and map options,
or open it through **Mods → What you Want to Find → Configure** with Mod Menu.

Defaults (`SearchConfig`):

- Threads: `MAX` (all CPU cores, or `manualThreads` if set). Other modes:
  `HIGH` 75%, `AUTO` 65%, `ECONOMY` 25%.
- Structure search radius: 40 chunks. Biome check radius: 16 chunks,
  sampled every 4 chunks (configurable).
- Seed limit: 10M seeds, time limit: 30 min (either stops the search; set
  `infiniteSeeds` to ignore the seed limit). Candidate count: collects up to
  `8` matching seeds, then stops. For slow / rare queries the target **ramps
  down to `3` after 10 s** (`minCandidates`, `candidateRampDownSeconds`).
- Start position: randomized across the 48-bit space by default
  (`randomizeStart`), so a re-run explores different seeds.
- Search center: `SPAWN` (default) or `ORIGIN`.
- Native acceleration: `AUTO` (use DLL if present, otherwise Java),
  `NATIVE` (require DLL) or `CLASSIC` (Java-only).
- Query language: `EN` (default), `RU`, or `AUTO` (both).
- Local server checks, search history and GPU relief rendering are enabled
  by default. The 3D map can fall back to CPU rendering.

### Logging

Normal play logs almost nothing. The full per-search log (query echo,
worker lifecycle, progress, deep-verify verdicts) prints only with
the Java argument `-Dwywf.debug=true` — add it when reporting a bug
and attach the block from `===== Starting seed search =====` to
`Search finished`.

## Example: a seed found by WyWF

To show the mod in action, here is a real seed it discovered while running a
natural-language search (not a typed number), verified on 1.1.0:

> **Seed:** `3033784457675282057`
>
> - Query: `in village near mushroom`
> - Seeds checked: `1 665 924`
> - Search time: `62 552 ms` (~1 minute)
> - Candidates found: `3` (the search ramped down to 3 after 10 s, then stopped)

What you'll find in this world:
- You spawn on a **snowy beach**, right next to a **snowy village**.
- A **mushroom biome** lies in the middle of a `deep frozen ocean`, stretching
  from about `(-181, -159)` to `(-586, -862)`. It is made of **2 large islands**
  and **2–3 smaller ones** between them.


Copy-paste the seed:

```
3033784457675282057
```

## Limitations

- **Objects** (`tree`, `water`, `lava`) are recognized but not searched yet.
- Matches are checked around your chosen center (`SPAWN` by default). When
  `SPAWN` is used, the mod estimates the world spawn from the seed before
  checking. The local server can verify it against the generated world.

## Building

### Prerequisites

- **JDK 25.** The mod is compiled against Java 25 (`sourceCompatibility` /
  `targetCompatibility = VERSION_25`, `options.release = 25`). Any JDK 25 works
  (e.g. Eclipse Temurin 25, Oracle, GraalVM). Set `JAVA_HOME` to it before
  building so Gradle uses the right compiler:

  ```bash
  # Linux / macOS
  export JAVA_HOME=/path/to/jdk-25

  # Windows (PowerShell)
  $env:JAVA_HOME = "C:\path\to\jdk-25"
  ```

- **No manual Gradle install needed.** The project ships the Gradle Wrapper
  (`gradlew` / `gradlew.bat`), which downloads the correct Gradle version
  automatically.
- **Internet access on the first build.** Fabric Loom downloads the branch's
  Minecraft, Fabric Loader and Fabric API build dependencies. Later builds can use `--offline` once dependencies are cached.

### Commands

Run the wrapper from the project root. On Windows use `gradlew.bat` instead of
`./gradlew`.

```bash
# Build the mod jar (compiles main + tests, runs the test suite)
./gradlew build

# Run the unit tests only (JUnit 5)
./gradlew test

# Launch a Minecraft client with the mod loaded (dev run)
./gradlew runClient

# Same with the full debug log enabled
./gradlew runClient -Pdebug

# Enable the DIY Lib console and UI debug screen
./gradlew runClient -Ddiylib.debug=true

# List all available tasks
./gradlew tasks

# Wipe the build output and caches for a clean rebuild
./gradlew clean
```

`runClient` uses the `client` run configuration defined in `build.gradle`
(Loom) and needs Fabric API, which is already declared as an `implementation`
dependency, so it works out of the box.

### Capture the compatibility table

Run these commands from the `26.3` checkout.
The test screen opens on the Minecraft panorama and stays open until you leave it.
Its border uses a ten-second loop.

```bash
./gradlew runClient -I tools/compatibility-preview/run.gradle

./gradlew runClient -I tools/compatibility-preview/run.gradle -Dwywf.compatibility.gif=build/compatibility-recording/version-compatibility.gif
```

Relative output paths are resolved from the project directory.

### Output

The development JAR is written to:

```
build/libs/wywf-2.0.0+26.4-rc-1.jar
```

Build DIY Lib with its own Gradle wrapper to get `diylib-0.1.0+26.4-rc-1.jar`
in its `build/libs/` directory. The regular Gradle build targets the Minecraft
version in `gradle.properties`. Use the release builder below for the
multiversion packages. The matching DIY Lib checkout can be set with
`-PdiyLibDir=<path>`.

### Build all release branches on Windows

Run the script from the `26.3` checkout with the WyWF and DIY Lib working
trees alongside it.

```powershell
foreach ($line in '26.3','26.x','1.21.x','1.20.x') {
    & .\build-all\Build-All.ps1 -BuildTarget $line `
        -Wywf121x ..\WyWF_1.21.x -Wywf120x ..\WyWF_1.20.x
}
```

Use `-Offline` once dependencies are cached. Release JARs are written beside
the script.

### Troubleshooting

- **`invalid source release: 25` / `release version 25 not supported`** — your
  `JAVA_HOME` points at an older JDK. Point it at a JDK 25.
- **First build is slow / downloads a lot** — that is Loom fetching Minecraft
  and the mappings once; subsequent builds are much faster.
- **Outdated mappings / dependency caches** — run `./gradlew clean` and rebuild.

## Installation

1. Install Fabric Loader for your Minecraft version using the compatibility table above.
2. Put Fabric API, WyWF and DIY Lib in `mods/` as three separate JARs.
3. Optionally install Mod Menu to open WyWF's settings and project links.

## Extending the dictionary

Add keywords/synonyms via `KeywordDictionary` and call `rebuildIndex()`:

```java
WYWFClient.dictionary().register(
    new KeywordDictionary.Entry("minecraft:my_biome",
        KeywordDictionary.Category.BIOME, "my biome"),
    "synonym one", "synonym two");
WYWFClient.dictionary().rebuildIndex();
```

## Credits

Fast native biome/structure math is based on
[cubiomes by Cubitect](https://github.com/Cubitect/cubiomes),
via the active fork by [xpple](https://github.com/xpple/cubiomes).

## License

Apache License 2.0 — see [LICENSE](LICENSE) and [NOTICE](NOTICE).
