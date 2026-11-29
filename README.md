# AtelierCraft

[Русская версия](README.ru.md)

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
- A texture source action that identifies the active resource pack and the exact path inside it.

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
| `P` while looking at a block face | Open its texture in Blockbench LivePaint |
| `Alt + P` over the same targets | Open a standalone reference copy in Blockbench |
| `P` over an inventory slot or while looking at a dropped item | Open the item's primary texture in Blockbench LivePaint |
| `O` | End all LivePaint sessions and restore the textures from active resources |
| Right-click a block with the RIP tool active | Export the block model |
| RIP/TEX overlay button, then middle-click a slot | Export a model or copy its texture |

All bindings are in Minecraft's Controls → AtelierCraft, including the shared modifier for grayscale and block RIP. Its default is Alt. The Favorites keys use the physical comma and period keys on a US keyboard (`<` and `>`).

## LivePaint in Blockbench

In Blockbench Desktop 5.x, open File → Plugins → Load Plugin from File and select [ateliercraft_livepaint.js](blockbench_plugin/ateliercraft_livepaint.js). Run Blockbench and Minecraft under the same OS account. Point at a block face, a dropped item, or an occupied inventory slot and press `P`, then paint in the project that opens in Blockbench. Edits appear in-game as you paint. The **LivePaint** menu in the top bar provides manual sending, PNG export, restore, connection controls, and diagnostics.

LivePaint supports up to 16 simultaneous sessions for static square block and item sprites, up to 512×512. Each texture gets its own project tab. The preview affects every use of that sprite on the client. Reloading resources ends all sessions. The bridge uses local files in `~/.minecraft-livepaint`.

LivePaint uses the highest-priority enabled resource pack in Minecraft. Put an unpacked folder pack at the top of the list to enable saving. In Blockbench, **LivePaint → Save to Resource Pack** writes the selected project's PNG. If the texture is missing there, LivePaint starts from the base texture when its size matches the atlas and creates the required folders at the first save. **Toggle Auto-Save to Resource Pack** writes subsequent edits after a 500 ms pause for each project independently. Save manually before ending the session if an edit is still pending. LivePaint pauses auto-save if the target changes on disk. The menus and messages follow Blockbench's English or Russian interface language.

The atlas preview updates independently of disk writes. After ending the preview or reloading resources, Minecraft uses its active pack order.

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

The compiled JAR and Blockbench plugin are created in `build/libs`.

## License

AtelierCraft is licensed under the [GNU General Public License v3.0 or later](LICENSE).
