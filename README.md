# Command Block Inspector & IDE

A **client-side** Fabric mod for **Minecraft 26.4** that combines a live **Inspector HUD** (Command Blocks, Structure Blocks, Jigsaw Blocks & Command Block Minecarts) with a modern translucent **Multi-Block Command Block IDE UI**, **Structure Block UI**, **3D Target & Sphere Previews**, and **Datapack `.mcfunction` tools** — all in one unified dark card artstyle.

```
┌──────────────────────────────────────────────────────────────────┐
│▌ ┌────┐   Command Block - Chain  [3/8]                           │
│▌ │████│   /setblock ~ ~1 ~ minecraft:stone                       │
│▌ │████│   X: 12  Y: 64  Z: -340                                  │
│▌ └────┘   Facing: West | Always Active: true | Success Count: 1  │
│▌          Last Output: Changed the block                         │
│▌ ── ── ██ ── ── ── ── ──                                         │
└──────────────────────────────────────────────────────────────────┘
```

## Inspector HUD Features

- **Live Command & Metadata Overlay**: Shows the command, variant (Impulse / Chain / Repeat), conditional state, axis-colored coordinates (`X` red, `Y` green, `Z` blue), facing direction, `Always Active`, `Success Count`, `Track Output`, `Update Last Execution`, and `Last Output`. Every line is individually toggleable.
- **Chain Overview Mini-Preview**: Shows your exact position in the chain (e.g. `[3/8]`) plus a compact color-coded chain strip along the bottom of the panel (with `+` overflow indicators on long chains).
- **Repeating Active Indicator**: Displays a pulsing red active badge on Repeating command blocks whenever they are **Always Active** or powered by redstone.
- **Technical Block & Entity HUD**: Inspects **Command Blocks**, **Structure Blocks** (mode, name, offset, size, entities), **Jigsaw Blocks** (pool, name → target, final state, joint), and **Command Block Minecarts** (syntax-highlighted command & last output) — all in matching dark translucent cards.
- **See-Through Block Outline & 3D World Previews**: Keeps vanilla's normal block outline intact while drawing an always-on-top colored inspector outline (with corner brackets and facing arrow) — plus live 3D previews for `setblock`, `fill`, `clone`, `summon` (using real entity hitbox dimensions), `tp`, `particle`, `positioned`, `if/unless block`, `if/unless blocks`, `forceload` chunk bounds, `spreadplayers` rings, and selector `distance=` influence spheres / `dx`/`dy`/`dz` volumes.
- **See Through Blocks & Inspect Range**: Optional voxel DDA raymarch to inspect command blocks through walls up to 64 blocks away.
- **Syntax Highlighting & Smooth Animations**: Highlights commands, numbers/`~`/`^`, selectors, strings, NBT, resource IDs, `#tags`, and booleans. Frame-rate-independent `System.nanoTime()` fade, slide, and marquee scrolling animations with 5 easing curves.
- **Quick Shortcuts**:
  - `H` — Toggle HUD overlay
  - `Ctrl + C` / `Ctrl + X` / `Ctrl + V` — Copy, cut, or paste on the inspected command block (and `Ctrl + C` / `Ctrl + V` to copy/paste Structure Block settings)
  - `B` — Append an always-active chain command block at the end of the inspected chain

## Command Block IDE & Structure Block UI

Right-clicking any command block or structure block opens the matching translucent UI (both controlled by a single **Replace Command & Structure UI** toggle in config, with a **Vanilla** button to switch back anytime):

- **Multi-Block Chain Editing**: Automatically discovers the entire connected chain (including corners, with configurable or unlimited max chain length) and displays every block in a compact, scrollable stack with downward-pointing command block icons.
- **Per-Block Inline Controls**:
  - Click the block icon to cycle **Impulse → Chain → Repeat**
  - **Shift + Click** the icon to toggle **Conditional / Unconditional**
  - **Right-Click** the icon (or click `A`/`R`) to toggle **Always Active / Needs Redstone**
  - Click `O`/`X` to toggle **Track Output**
- **Multiline Code Editor**: Syntax highlighting, line numbers, auto-indent, undo/redo (`Ctrl+Z`/`Ctrl+Y`), horizontal scrollbar for long commands, **Brigadier Tab Autocomplete**, and live **Syntax Error Badges** (`!#N` in red with hover tooltip).
- **Command Snippets & RGB Picker**: Insert reusable templates or save your own custom snippets (`Snippets`, persisted in `config/command-block-inspector-snippets.json`), and pick colors with 0–255 R/G/B sliders with one-click **Copy** or **Insert** for both **Hex** (`#RRGGBB`) and **Decimal** (`0–16777215`).
- **Advanced Mode (Optional, Off by Default)**: Enable **IDE Advanced Mode** in config to unlock **Find & Replace** (`Ctrl+F`/`Ctrl+H`), **Export Chain**, **Format** (auto-splitting `execute` chains), and inline chain reordering (`▲`, `▼`, `Ins`, `Del`).
- **Datapack `.mcfunction` Integration**:
  - **Inline Function Editor**: Any command calling `function namespace:path` gets an `fn` chip that opens the unpacked `.mcfunction` file right inside the IDE with `#` comment highlighting, recursive **`Ctrl + Click`** traversal into nested `/function` calls, **`Save`**, and **`Save & Reload`** (`/reload`).
  - **Export Chain** *(Advanced Mode)*: Export the entire open chain as a `.mcfunction` to your clipboard or save it directly into a singleplayer world datapack (auto-creating `pack.mcmeta` if needed) with optional `/reload`.
- **Modern Structure Block UI**: Translucent dark card with `Save` / `Load` / `Corner` / `Data` tabs, live 3D bounding box preview behind the UI, keyboard + scroll-wheel + `±` axis steppers, and a saved `.nbt` structure browser scanning `generated/` and `datapacks/`.

## Configuration

Open settings from **Mod Menu**, via **`/cmdi-config`**, or from the **Config** button inside the IDE. Stored in `config/command-block-inspector.json` (with multiline layouts saved in `config/command-block-inspector-layouts.json`).

## Requirements

| Component     | Version            |
|---------------|--------------------|
| Minecraft     | 26.4               |
| Fabric Loader | 0.20.1 or newer    |
| Fabric API    | 0.169.3+26.4       |
| Java          | 25                 |
| Side          | Client only        |
| Mod Menu      | 22.0.0-rc.1 (optional) |

## Building

```powershell
.\gradlew.bat build
```

The built jar is written to `build/libs/`.
