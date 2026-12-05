# What you Want to Find (WyWF)

A client-side Fabric mod for Minecraft Java Edition that turns the **Seed**
field into a search bar. Describe the world you want, compare the seeds WyWF
finds, and choose which one to play. In 2.0.0 you can also build a search on
a map, preview candidates in 2D or 3D, and check them with a local server.

> What you want, where you want — find, explore, and play

## How it works

Open **Singleplayer → Create New World → World**. Type a query into **Seed**
and start world creation, or click the compass next to the field to open the
constructor. In the constructor, pick biomes and structures, set their
distances, or start from a preset. Click **Find** to run the search.

```text
village near warm ocean
between 0..64 village AND near cherry grove
(near village OR near ruined portal) AND NOT between 0..64 ancient city
at least 2 within 500 village
spawn on sand
```

Keywords work in **English and Russian**. You can combine conditions with
`AND`, `OR`, `NOT`, and parentheses. Entering a numeric seed still creates a
world as usual.

WyWF shows each match on a candidate card. Open **Details**, copy the seed,
or choose **Search more**. **Verify on server** uses Minecraft's local world
generator to check the candidate, including supported structure variants and
chest contents. When you've picked a result, click **Create** to play that
seed. Search history can restore results for the same query and compatible
world settings.

## Maps

- **2D.** Open **Map / 3D** on a candidate and switch between **General**,
  **Biomes**, **Top view**, and **Terrain**. Use **Layers** to select structures
  and right-click to copy coordinates or open **3D view here**.
- **3D.** Rotate, pan, and zoom the terrain. Switch dimensions, change the
  map size, or use **Caves** to look underground. **Go to structure** centers
  the view on the selected location.
- **In a world.** Press **M** or use the compass in the pause menu. The map
  can save explored chunks and discovered structures locally.

## Modifiers

Distances are measured in blocks from your search center.

| Modifier                                                            | Meaning |
|---------------------------------------------------------------------|---|
| `between 500..800` (used by default in the constructor) / между, от | Use a custom distance range |
| No modifier                                                         | Use the search radius in Settings |
| `near` / рядом, около                                               | Within 200 blocks |
| `in` / в, на                                                        | Within 64 blocks |
| `at` / у                                                            | Within 128 blocks |
| `far` / далеко, вдали                                               | Between 500 and 1,000 blocks |
| `under` / под, снизу                                                | Check the biome at the search center |
| `some N` / несколько                                                | Find at least N matching structures |
| `only` / только, лишь                                               | Find exactly one matching structure within 500 blocks |
| `exactly N`, `at least N`, `at most N`                              | Count matching structures, with an optional radius such as `within 500` |
| `no`, `not`, `without`, `never` / нет, без                          | Exclude a match within the search radius |

## What works

- **Biomes.** Search for surface biomes such as `warm ocean` and
  `cherry grove`, or underground biomes such as `deep dark`, `lush caves`,
  and `dripstone caves`. The available list depends on your Minecraft version.
- **Structures.** Find villages, ruined portals, trial chambers, ancient
  cities, Nether fortresses, and more. Use a specific variant such as
  `plains village`, or add a chest loot requirement in the constructor.
- **Spawn blocks.** Use a condition like `spawn on sand` to search for the
  block at your starting position. In **Settings**, choose world spawn or
  the origin `(0, 0)` as your search center.

## Features

Seed search and local server verification use vanilla singleplayer
generation. When you search around spawn, WyWF estimates its position first.
Server verification checks it against the generated world. Objects such as
trees, water, and lava are recognized as words but aren't searchable on their
own. WyWF uses Java sampling when the native library is unavailable.

## License

Apache License 2.0.

## Credits

Native biome and structure sampling uses
[Cubiomes by Cubitect](https://github.com/Cubitect/cubiomes), via
[xpple's fork](https://github.com/xpple/cubiomes). 
