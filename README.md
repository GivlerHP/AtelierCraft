# AtelierCraft

AtelierCraft is a client-side Minecraft Forge mod for Minecraft 1.7.10. It combines creative inventory management, persistent favorites, complete-frame grayscale rendering, texture extraction, and Blockbench model RIP tools.

Authors: **Givler** and **zxterProxy**.

## Creative inventory management

- A persistent Favorites creative tab.
- A separate Hidden tab for restoring hidden items.
- Edit mode for hiding and favoriting items without taking them.
- Drag-and-drop ordering within regular creative tabs.
- Per-tab order reset without restoring hidden items.
- Scroll-position preservation while editing a tab.
- A context menu for texture copying, model extraction, and opening the RIP output folder.

## Grayscale mode

Press `Alt + G` to toggle true grayscale rendering. The final post-processing pass covers the world, HUD, item icons, creative inventory, menus, text, and other GUI screens.

## Controls

| Input | Action |
| --- | --- |
| `<` over a creative slot | Add the item to Favorites |
| `>` over a creative slot | Remove it from Favorites; if it is not a favorite, hide it |
| `Alt + G` | Toggle full-screen grayscale |
| Edit button | Toggle creative editing mode |
| `R` | Toggle the world RIP tool |
| `Y` while looking at an entity or dropped item/block | Open its texture/model menu |
| `Alt + Y` while looking at a placed block | Open the block texture/model menu |
| Right-click a block with the RIP tool active | Export the block model |
| RIP/TEX overlay button, then middle-click a slot | Export a model or copy its texture |

Key bindings can be changed in Minecraft's Controls menu. Grayscale always requires `Alt` together with its configured key.

## RIP output

RIP operations produce a ZIP containing a `.bbmodel`, `rip_info.json`, captured textures, and diagnostics when available. Output is written to:

```text
.minecraft/ateliercraft/rips/
```

The exporter supports vanilla and Forge item/block render paths, Tessellator geometry, immediate-mode OpenGL, display lists, ModelRenderer/ModelBox hierarchy, pivots, rotations, UV data, and a mesh fallback for geometry that cannot be reconstructed as Blockbench cubes.

Some VBO, native OpenGL, or unusual third-party render paths may only be captured partially.

## Configuration

- All persistent data is stored in one `config/ateliercraft.json` file: favorites (including NBT), hidden items, and per-tab item order.

## Requirements

- Minecraft 1.7.10
- Minecraft Forge 10.13.4.1614
- Java 8

Java 8 is required for development because the legacy ForgeGradle toolchain depends on `java.util.jar.Pack200`, which was removed from newer Java versions.

## Installation

1. Install Minecraft Forge 10.13.4.1614 for Minecraft 1.7.10.
2. Place the AtelierCraft JAR in the Minecraft `mods` directory.
3. Start Minecraft using the Forge profile.

## Building from source

```powershell
.\gradlew.bat build
```

The compiled JAR is created in `build/libs`.

## License

AtelierCraft is licensed under the [GNU General Public License v3.0 or later](LICENSE).
