# Rick Technology Next

[简体中文](README.zh-CN.md) · [Downloads](../../releases) · [Companion add-on](https://github.com/hato521/rick-technology-next-addon)

## 1.0.4beta11 · What’s new

Works standalone or with [Next Addon 1.5.4beta15](https://github.com/hato521/rick-technology-next-addon/releases/tag/v1.5.4beta15-no-voice). Match client and server versions. BTC 0.0.2beta8 is optional.

- **Share a waypoint on paper.** Choose Imprint while editing a favorite. One sheet holds the coordinates, a message and an existing snapshot if the location and facing still match. Give it to a friend or put it in an item frame so visitors can save their own copy. The photo stays as printed.
- **Customize green Portal Guns.** Store shells in a Portal Gun Cabinet, hold a green gun to swap shells or sneak to browse the display. Open it empty-handed to organize the collection. Cabinets can connect and charge guns.
- **Open a portal underfoot.** Stand and shoot at the floor. If the entrance covers the center of your feet, you cross as soon as it is ready. Sneak while firing to stay put.
- **Review coordinates before saving.** Turn off automatic coordinate saving in settings to check the new target before confirming it.
- Added APIs for coordinates, gun appearances and portal access.

![A complete green portal captured in Minecraft](cover.png)

**Open a portal, lean through to scout the destination, and decide when to step across.**

Rick Technology Next is an independent, noncommercial fork of [Rick Technology by zzydd](https://github.com/zzydd/Rick-Technology-Mod), inspired by *Rick and Morty*. The original mod is by zzydd. This fork is maintained by ハト.

## Features

- **Animated portals rendered on the client.** Blue, green and yellow portals show varied flowing patterns and adjustable color and quality settings.
- **Scout through an open portal.** Sneak into a traversable portal to see the destination before crossing. The closing portal can injure or kill a player caught in its aperture, recreating a hazard from the show.
- **Control how you travel.** Use the revised gun panel, saved destinations, history, configurable coordinate ranges and optional hold-to-close controls.
- **Redesigned Portal Guns and effects.** In-game gun displays and updated models accompany new effects for firing, opening, crossing and closing.
- **Play solo or on a dedicated server.** The fork supports single-player and dedicated Forge servers, with server-side travel, permissions and chunk preparation.
- **Extend the experience.** The [companion add-on for this fork](https://github.com/hato521/rick-technology-next-addon) adds entity targeting, emergency escapes, upgrade modules and the Citadel of Ricks.

## Requirements

Minecraft Java 1.20.1, Forge 47.4.x and Java 17. Install the same 1.0.4beta11 fork build on the client and dedicated server. The companion add-on is optional. Use BTC 0.0.2beta8 if you need the optional integration.

This fork retains the existing mod ID for world compatibility. Install only one Rick Technology base JAR in each instance.

[License 1.1](LICENSE) · [Original project](https://github.com/zzydd/Rick-Technology-Mod)

## Compatibility tests

- **Xiaomi MIX 2S.** We ran both 1.0.3 and 1.0.4beta1 on this phone using native Windows 11 and ARM64 Java, without an emulator or changes to the base mod JAR. All three portal colors animated correctly in a local single-player world. In a follow-up test with the base mod, companion add-on and BTC loaded together, portals also rendered correctly on the High setting.
- **Distant Horizons (DH).** With DH 3.3.0 and 3.4.0, the base mod shows only loaded chunks when you peek through a portal at a distant exit or capture a waypoint snapshot. The main view retains DH terrain.
- **Traveler’s Backpack and BiggerStacks.** On a dedicated server with Traveler’s Backpack 9.1.56 and BiggerStacks 1.0.0, we verified that the [companion add-on](https://github.com/hato521/rick-technology-next-addon) applies decay only to items gained during a parallel universe trip, preserving the original count even in oversized stacks.

## Building from source

The [source tree](src/main) matches base 1.0.4beta11.

Use JDK 17 and Python 3.10 or later. The base and [companion add-on](https://github.com/hato521/rick-technology-next-addon) share a Forge toolchain.

1. Check out the companion under `toolchain/addon/rick-technology-next-addon`. Prepare an installed Forge 47.4.0 server under `toolchain/forge-server` for its patched libraries.
2. Follow the companion's build instructions with the published 1.0.4beta11 base JAR to prepare the mappings and dependencies.
3. Run the following command from the base repository with the path to the prepared companion checkout. The result goes into `dist/`.

```sh
python -X utf8 build.py --addon /path/to/toolchain/addon/rick-technology-next-addon
```

## Bug reports

Report bugs by [email at yufeif765@gmail.com](mailto:yufeif765@gmail.com) or by [direct message on Bilibili (mainland China)](https://bili2233.cn/B6XkjNz).

Please include either of the following:

1. **A reproduction video, a detailed written description, and your mod list with versions.** If you use a modpack, include its name and version if available.
2. **A complete startup log and a written description.** Attach the full log from the same run (usually `logs/latest.log`), from startup through the issue. Include the crash report if one was generated. For multiplayer issues, client and server logs can both help.

Describe the steps, the expected and actual results, and how often it happens. Include the Minecraft, Forge or NeoForge, base mod, and add-on versions. Say whether you were in single-player, on a LAN world, or on a dedicated server. You can redact tokens and private server addresses while keeping error messages and stack traces intact.
