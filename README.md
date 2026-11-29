# Moonshiner

A moonshine lab simulation for **Minecraft 1.21.1 (Forge)**.

Drinks are not crafted here: you carry them through the whole process, and every stage affects the next one. Strength, quality and impurities travel from item to item and live in the bottle itself - miss the fermentation temperature and the wash comes out dirty; flip the receiver too early and the hearts are gone.

| | |
|---|---|
| **Version** | `1.1.0` |
| **Minecraft** | `1.21.1` |
| **Loader** | MinecraftForge `52.1.2+` |
| **Java** | 21 |
| **Mod ID** | `samogon` |
| **License** | MIT |

> Русская версия: [README.ru.md](README.ru.md)

## Features

- **Nine production stages** - mash tun, fermentation barrel, pot still with optional heads/hearts/tails cuts or a whole run, rectification column, charcoal filter, dilution basin, five-slot blending table, aging barrel and an open moonshine crate for four bottles.
- **Technology defines the drink, not the player** - wort sets the possible range, fermented wash is a drinkable but rough spirit, fraction separation is optional and shapes the type, and the column matures the spirit over up to six passes.
- **Nine raw materials** - malt, wheat, sugar, sweet berries, honey, potato, beetroot, sugar cane and apples, each with its own quality bonus, origin and wash strength.
- **Five-star quality** - the internal 0-100 score is shown everywhere as 0-5 stars with halves, and any operation may be repeated: filter, blend, infuse, distill or age the same bottle as often as you like.
- **Process physics instead of a progress bar** - boiling point of the ethanol–water mix, vapour enrichment, approach to the azeotrope, fermentation temperature, mandatory water cooling, mass balance.
- **Data carried in the item** - strength, quality, impurities, origin, number of distillations, fraction-separation flag, column passes, filtration, age and blend composition survive every transfer and are stored in the bottle.
- **Procedural spirits** - 26 additives, up to five per blend, 192 name/aroma variants; the same set always yields the same drink. An unaged blend is classified by its additives: rectified spirit with a botanical bundle is gin, wormwood makes absinthe, sugar plus berries or honey at 40% ABV makes liqueur, and any other maceration is a tincture.
- **A tasting table** - set a bottle in the drink slot and a hydrometer beside it to read the derived type, strength, quality and impurities, plus the intoxication level I-V, duration, infusion aura and any technical-fraction debuffs. The sample is never consumed.
- **Intoxication I-V** with nausea, vomiting (IV-V), staggering, drunken resilience, drunken strike, arrow deflection and four infusion types.
- **Nine working machines and a decorative condenser**, 33 items with original voxel models, parchment-and-oak GUI panels, an illustrated in-game guide with a recipe book that unlocks as you distil.
- **Fire and time** - heat is a network, not a lit block: a firebox feeds heat pipes that branch, a valve throttles the run behind it, and eight fireboxes stack into a 2x2x2 furnace with four fuel slots. Time spent in the careful window pays quality; a batch left at full flame soots, hisses and loses it. Bellows fan a fire, and a banya stove beside a hot pipe burns no fuel of its own.
- **Russian and English** localization.

## Download

Prebuilt JAR: see [Releases](https://github.com/5rybley/Moonshiner-mod-for-Minecraft/releases). The repository itself holds sources only.

## Requirements

- Minecraft `1.21.1`
- MinecraftForge `52.1.2` or newer (within `52.1.x`)
- Java 21

The mod is required on both client and server. Drop the JAR into the `mods` folder.

## Building

JDK 21 must be installed and `JAVA_HOME` set to it. From the project root:

```powershell
.\gradlew.bat build
```

The artifact appears in `build/libs/moonshiner-1.1.0.jar`.

Verification tasks:

```powershell
.\gradlew.bat verifyAssets      # models, textures, recipes, effect icons
.\gradlew.bat verifyTypes       # drink-type classifier
.\gradlew.bat verifyChains      # full headless production chains
.\gradlew.bat verifySimulation  # gradual rectification and mass-balance smoke test
.\gradlew.bat verifyHeat        # heat curve, scorch line and quality bonus
.\gradlew.bat verifyHeatNetwork # pipe decay, branching and valve throughput
```

## Configuration

The first launch writes `config/samogon-common.toml`. It is a common config, so one file covers single-player and a dedicated server:

| Option | Default | Meaning |
|---|---|---|
| `gameplay.hangoverEnabled` | `true` | Apply a hangover after a session that reached intoxication level III or higher |
| `gameplay.hangoverDurationMultiplier` | `1.0` | Scales the hangover duration (`0.0` disables it, `0.5` halves it, `2.0` doubles it) |
| `gameplay.blackoutEnabled` | `true` | A level-V session ends with a blackout: the screen fades and the drinker comes to somewhere nearby |
| `machines.speedMultiplier` | `1.0` | Speed of every timed machine (`2.0` runs twice as fast, `0.5` at half speed) |

Changes apply the next time the config is loaded - through the in-game **Mods → Config** screen, or after a restart.

## Project layout

```
src/main/java/ru/samogon/    mod sources
src/main/resources/          assets, data, lang, models, textures
src/main/templates/          neoforge.mods.toml template
tools/                       reproducible asset and logo generators
previews/                    rendered model catalog and block previews
```

Models and textures are generated by the Java programs in `tools/`, so the asset set can be rebuilt from source at any time.

## Preview

`previews/models_catalog.png` - every block and item model in one sheet. Individual renders live in `previews/block_*.png`.

## Drink types

The type is never picked in a menu - it is derived from the production technology and raw material:

| Type | How it is made | Description |
|---|---|---|
| **Wort** | Unfermented sweet wort; an ingredient, not a drink | Sweet and raw; not a drink yet, just the base for fermentation |
| **Fermented wash** | Fermented wort; drinkable, but rough and low quality | Cloudy and rough; drinkable, but better distilled |
| **Moonshine** | Whole run without fraction separation, or unaged grain/sugar hearts | A plain home distillate with no fraction cut: simple and strong |
| **Chacha** | Berry hearts after a fractional pot run, no oak | A clear berry distillate with cuts but no oak |
| **Cachaca** | Sugar-cane hearts after a fractional pot run, with or without oak | A grassy, sharp cane distillate |
| **Potato spirit** | Potato hearts after a fractional pot run, with or without oak | A neutral distillate with an earthy finish |
| **Beet spirit** | Beetroot hearts after a fractional pot run, with or without oak | A faintly sweet, unusual distillate |
| **Mead** | Honey hearts after a fractional pot run, with or without oak | A floral, soft honey distillate |
| **Cocoa spirit** | Cocoa-bean hearts after a fractional pot run, with or without oak | A dark, chocolate-scented distillate |
| **Melon spirit** | Melon hearts after a fractional pot run, with or without oak | A light, green-fruited distillate |
| **Carrot spirit** | Carrot hearts after a fractional pot run, with or without oak | An earthy-sweet garden distillate |
| **Cactus spirit** | Cactus hearts after a fractional pot run, with or without oak | A bright, vegetal desert distillate |
| **Brandy** | Berry hearts after oak aging, one distillation | A single-pass berry distillate matured on oak |
| **Cognac** | Berry hearts after oak aging, two or more distillations | A double-pass berry distillate matured on oak |
| **Calvados** | Oak-aged apple hearts | An apple distillate with a soft orchard aroma |
| **Whiskey** | Oak-aged grain hearts, one distillation | A grain distillate matured on oak chips |
| **Scotch** | Oak-aged grain hearts, two or more distillations | A smoky, full-bodied double-pass grain distillate |
| **Rum** | Oak-aged sugar hearts | A sugar distillate matured on oak; warm and caramel-sweet |
| **Vodka** | Rectified, filtered and diluted spirit | Rectified, filtered spirit diluted to drinking strength |
| **Spirit** | Rectified spirit before filtration or dilution | High-strength rectified spirit: dilute or reprocess it |
| **Gin** | Rectified spirit macerated with a botanical bundle | A dry, juniper-forward botanical spirit |
| **Absinthe** | Rectified spirit macerated with a botanical bundle and wormwood (ferns) | A herbal, aniseed botanical spirit with a deep green colour |
| **Liqueur** | Spirit at 40% ABV blended with sugar and berries or honey | A sweet, aromatic drink of lowered strength |
| **Tincture** | Any other unaged spirit macerated with berries, herbs, spices or fruit | A flavoured spirit; the classic single-ingredient tinctures keep their own bottles |

Blending before oak aging now changes the type: rectified spirit plus a botanical bundle is gin, adding ferns makes absinthe, and sugar plus berries or honey at 40% ABV makes liqueur. Any other unaged maceration is a tincture. Oak-aged blends keep the aged identity, so a whiskey with apple stays whiskey.

## Fire and time

Heat used to be a lit block under a machine. Since 1.1.0 it is a network.

- **Firebox** - one block, one fuel slot and a continuously burning fire. Shift-right-click empty-handed turns the damper through five steps; the damper sets both the heat and the fuel burn rate.
- **Large furnace** - stack eight fireboxes into a 2x2x2 cube and the bottom corner becomes the master furnace: four fuel slots and a hotter run, while the other seven blocks are casing.
- **Heat pipes** - run from any face of the furnace and branch. A pipe grows a flange only on the faces where something actually joins it - another pipe, a valve, the furnace, or a machine that reads heat - so a line reads as a tube instead of a hedgehog of stubs. Every pipe carries a little less than the one behind it, so distance costs heat.
- **Heat valve** - set into a line it throttles everything behind it: three quarters, a half, a quarter, or shut.
- **Machines** - the mash tun, brewery and still read the heat around them exactly as they used to read a campfire or a lit furnace, and the more machines hang on one fire the less each of them gets. A banya stove beside a hot pipe heats its stones without burning its own fuel.
- **Consequences** - the mash tun and the brewery watch their own fire. Time inside the 0.55-0.80 window pays up to +8 quality; time above the 1.05 scorch line costs up to -20, with soot and hissing as the warning. The counter is saved with the block, so leaving the area mid-run costs nothing.
- **Bellows** - a short fan of the fire on a cooldown, and it saves fuel.

## Tasting table

The tasting table reads a finished drink without touching it. Place a bottle in the drink slot and a hydrometer in the tool slot; the panel then reports the derived **type**, volume, strength, quality and impurities, and what a glass would do - intoxication level I-V, duration, the infusion aura and technical-fraction debuffs. The sample is never consumed, so the same bottle can be checked before and after aging. An empty hand with nothing loaded prints the same summary to chat.

Craft it from three oak planks across the top, a glass bottle in the middle and copper ingot / paper / copper ingot along the bottom.

## Authors

- **5_Rybley** 
- **DeepSeek** 

## Safety

This is a game, not an instruction. Ethanol is flammable and toxic fractions are genuinely dangerous; real distillation requires ventilation, pressure control, fraction separation and compliance with local law. The mechanics here are deliberately simplified and **must not be reproduced in real life**.

## License

MIT — see [LICENSE](LICENSE).

Join our Discord: https://discord.gg/86gYzRSyd
