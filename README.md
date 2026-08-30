# FavoritTab

FavoritTab is a client-side Minecraft Forge mod for Minecraft 1.7.10. It adds a persistent Favorites tab to the Creative inventory and an optional full-screen grayscale mode.

## Features

- Adds items to a dedicated Favorites creative tab.
- Saves the favorites list between game sessions.
- Removes saved items directly from the Creative inventory.
- Applies true grayscale post-processing to the complete frame, including the world, HUD, item icons, inventories, menus, and other GUI screens.
- Restores grayscale mode automatically after a resource reload.

## Controls

| Key | Action |
| --- | --- |
| `F` | Add the item under the cursor to Favorites |
| `G` | Remove the item under the cursor from Favorites |
| `Alt` + `G` | Toggle full-screen grayscale mode |

The item actions are available while a Creative inventory screen is open. The base keys can be changed in Minecraft's Controls menu; grayscale mode always requires `Alt` together with its configured key.

## Requirements

- Minecraft 1.7.10
- Minecraft Forge 10.13.4.1614
- Java 8

Java 8 is also required for development because the legacy ForgeGradle toolchain uses `java.util.jar.Pack200`, which is not available in modern Java versions.

## Installation

1. Install Minecraft Forge 10.13.4.1614 for Minecraft 1.7.10.
2. Download the latest FavoritTab JAR.
3. Place the JAR in the Minecraft `mods` directory.
4. Start Minecraft with the Forge profile.

## Building from source

Clone the repository and run:

```powershell
.\gradlew.bat build
```

The compiled JAR is created in `build/libs`.

## License

FavoritTab is free software licensed under the [GNU General Public License v3.0 or later](LICENSE).
