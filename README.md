# Caravans & Convoys × Village Expansion Compat

![Logo](src/main/resources/cacxvelogo.png)

Bridges **[Caravans & Convoys](https://www.curseforge.com/minecraft/mc-mods/caravans-convoys-automatic-trade)** wagon trade with **[Villager Recruits: Village Expansion](https://www.curseforge.com/minecraft/mc-mods/villager-recruits-village-expansion)**, letting your caravans run real, continuous trade routes between your docks and Villager Recruits villages — and between players.

**Minecraft 1.20.1 · Forge 47.4+ · MIT licensed**

## Features

### Village trade docks with typed catalogs
Every Villager Recruits village automatically gets a caravan dock with a trade catalog based on its specialization — **Farming, Forestry, Mining, Merchant, or Military**. Villages sell goods matching their type and always pay emeralds for items they buy. Village docks use the village names Village Expansion gives its villages.

### Sell anything with a defined price
Villages buy any item that has a configured price, regardless of village type, at half the emerald value of the forward trade. Village *sales* stay type-restricted, so a mining village never sells you wheat.

### Find Trades
With empty sample slots, **Find Trades** lists every village once, with its distance and specialty. Put an item in **Export** (what you give) and/or **Import** (what you want) and it lists the matching village offers instead, each with a **Select** button that starts the route. The list is paginated.

### Computed barter offers
Put any priced item in the dock's **Export** sample slot and any item the village sells in the **Import** sample slot — no pre-defined trade needed. The server computes whole-number quantities by equalizing emerald value via least common multiple:

> 1 iron block sells for 2 emeralds, 16 oak logs cost 3 emeralds → the generated offer is **3 iron blocks for 32 oak logs** (6 emerald value each side).

### Bulk trade multipliers
The dock UI offers **1×, 2×, 3×, 5×, and 10×** buttons that scale both sides of any village trade. Pick a multiplier before or after selecting a route — the dock remembers it and every wagon trip honors it.

### Player-to-player market
The dock screen has two tabs: **Villages** and **Players**.

- **Post your own offer:** on the Players tab, put the item you give in the top sample slot and the item you want in the second slot, enter both amounts and press **Post Offer**. The dock becomes a market stall: buyers see the offer while your chest next to the dock holds the goods *and* has room for the payment. You never need a caravan to sell.
- **Buy from an offer:** press **Browse Offers**, pick an offer and press **Trade**. *Your* caravan carries your payment to the seller's chest and brings their goods back, repeating while both chests can fulfil the deal. You need a wagon in the dock's Caravan slot (or a caravan already working from that dock) and the payment in your chest.
- **Trade between your own docks:** your other docks' offers are listed first (marked *your dock*), so a deal between two of your docks moves goods both ways between locations. For one-way hauling with no payment, use Caravans & Convoys' own **Freight Dock**.
- **Trade limits:** a seller can set **Max trades** on an offer (total fills, all buyers); the offer is withdrawn when it is reached. A buyer can set **Max trades** in the market before pressing Trade; the deal stops after that many trips. Blank or 0 means no limit. Progress ("3/10 trades") shows in the dock status and the market.
- Payments already on the road count against the seller's free chest space, so a seller's chest never overflows.
- **Withdraw** removes your offer and ends every deal with it; destroying the dock does the same.

### Dock names
Every player dock has a name, shown in the market, deal lines and route status. New docks are named *"&lt;player&gt; Dock 1"*, *"&lt;player&gt; Dock 2"*, … (lowest free number). The owner can **Rename** a dock from the title bar of its screen; clearing the name restores the default. Village docks use their village's name.

### Stop a route or deal
The **Stop** button ends the dock's village route or player deal. A caravan already on the road finishes its current trip and then waits at the dock.

### Reliable wagon dispatch
Wagons are redispatched the moment they return home, a safety-net poll recovers stalled routes, and routes, player deals, offers and dock names survive server restarts and updates of this mod (see *Save data compatibility* below).

### Public player docks (optional)
Server config can allow any player to access and edit player-owned caravan docks (village docks always stay protected).

## Screenshots

| | |
|---|---|
| ![Selecting a village route](tradeoptions.png) | ![Dock UI with bulk multipliers](caravanmenu.png) |
| ![Caravan arriving at a village](caravanatvillage.png) | |

## Requirements

| Mod | Version |
|---|---|
| Minecraft | 1.20.1 |
| Forge | 47.4 or newer |
| [Caravans & Convoys](https://www.curseforge.com/minecraft/mc-mods/caravans-convoys-automatic-trade) | 1.0.14+ |
| [Villager Recruits: Village Expansion](https://www.curseforge.com/minecraft/mc-mods/villager-recruits-village-expansion) | 1.0.7.17+ (file `village_recruits-1.0.7.93TC-127` or newer) |

Last tested with Caravans & Convoys **1.0.14** and Village Expansion **1.0.7.23** (`village_recruits-1.0.7.93TC-210.jar`), Villager Recruits 1.15.2, Villager Workers 2.0.3.

(GeckoLib, Trotting Wagons, and other dependencies of the mods above install automatically when your launcher resolves their requirements.)

## How to use

1. Place a **Caravan Dock** (from Caravans & Convoys), attach an inventory (chest) next to it, and put a wagon in the caravan slot.
2. **Villages tab:** put an item in Export (what you give) and/or Import (what you want), then press **Find Trades** to list matching village offers (with both slots empty it shows one overview row per village). *(Optional)* press a multiplier button (1×–10×) to trade in bulk. **Select** an offer — the wagon loads from your chest, drives to the village, trades, and comes back with the goods. It redispatches automatically while stock lasts.
3. For **barter**, place a sample item you want to *give* in Export and a sample item you want to *receive* in Import, then Find Trades to see catalog or computed offers.
4. **Players tab:** post your own offer (samples + amounts + optional **Max trades** + **Post Offer**) or press **Browse Offers** to trade with any offer, including your other docks'. The market's **Max trades** box limits the next deal you accept.
5. Press **Stop** to end the dock's route or deal. A dock either runs a route/deal *or* hosts a market offer, not both.
6. Press **Rename** in the title bar to name the dock.

## Configuration

All config lives in `config/cacxvecompat/` (plus the server config `cacxvecompat-server.toml` in each world's `serverconfig/`):

- **`cacxvecompat-server.toml`**
  - `allowPublicCaravanDocks` (default `false`) — when true, anyone can use player-owned docks.
- **`trades/*.json`** — the trade catalogs, one file per village type (`generic`, `farming`, `forestry`, `mining`, `merchant`, `military`). Each entry maps a village-export item + quantity to an emerald price; the mod automatically adds the reverse (sell-to-village) trade at half value. Edit or add entries to customize your economy; changes apply on the next server start or world load.
- **`village-types.json`** — optional overrides pinning specific villages to specific types.

Village names come from Village Expansion (`villageNamesEnabled` in its config). Player offers are limited to what one caravan trip can carry (Caravans & Convoys `wagonCargoStacks`, default 6 stacks per side).

## Building from source

```
gradlew build
```

The build expects the dependency jars in `libs/`. They are third-party mods and are intentionally not committed — download these exact files from CurseForge:

| File in `libs/` | Gradle coordinate in `build.gradle` |
|---|---|
| `caravansconvoys-forge-1.0.14-1.20.1-java17.jar` | `blank:caravansconvoys-forge-1.0.14-1.20.1:java17` |
| `village_recruits-1.0.7.93TC-210.jar` | `blank:village_recruits-1.0.7.93TC:210` |
| `recruits-1.20.1-1.15.2.jar` | `blank:recruits-1.20.1:1.15.2` |
| `workers-1.20.1-2.0.3.jar` | `blank:workers-1.20.1:2.0.3` |
| `trotting_wagons-1.0.4.jar` | `blank:trotting_wagons:1.0.4` |
| `geckolib-forge-1.20.1-4.8.4.jar` | `blank:geckolib-forge-1.20.1:4.8.4` |
| `jei-1.20.1-forge-15.20.0.112.jar` | `blank:jei-1.20.1-forge:15.20.0.112` |

- `gradlew test` — unit tests (pure logic, real `DockRegistry.Record` objects, NBT round trips, and `SaveCompatibilityTest`, which loads real save files from every released version).
- `gradlew runGameTestServer` — live GameTests on a real server with real docks, chests and wagons. Look for `All N required tests passed :)` / `N required tests failed :(` in the output. Runs in its own `run-gametest/` folder; its `world/` is deleted before every run (stale dock/faction data from an old world caused flaky results) and templates are synced from `src/main/resources/gameteststructures/` automatically.
- `gradlew runClient -PuiSmoke=true` — scripted UI walkthrough (`src/devui`, never shipped in the jar) in a 1600×900 window. Creates a throwaway flat world under `run/saves/cacxve-ui-smoke-*` with the player's two docks and three seller stalls along a road, renames a dock, fills the Players tab, browses the market (own dock + limited offer), accepts a 5-trade deal, films the caravan on the road, saves screenshots to `run/screenshots/cacxve-*.png`, then quits. Delete the smoke worlds afterwards.
- GameTests cannot run in a production (reobfuscated) environment — Forge disables them. To check the release jar, start a plain Forge 1.20.1 server with the jar and dependencies and confirm it reaches `Done` without `Mixin apply failed`.
- The release jar is `build/libs/cacxvecompat-<version>.jar` (reobfuscated by `reobfJar`, which `build` runs).

## Maintainer notes (architecture, compatibility checklist)

These notes are for whoever (human or agent) updates this mod next.

### Source map (`src/main/java/com/cacxve`)

| File | Role |
|---|---|
| `core/CaravansAndConvoysCompat` | `@Mod` entry: menu registration, server lifecycle (start/stop/tick) hooks |
| `core/VillageTradeManager` | Village docks (creation, catalogs, types, names), route state (`route()`, `putRoute`, `stopRoute`), wagon (re)dispatch and the 5-tick safety-net poll |
| `core/RouteEntry`, `RouteKind`, `RouteData` | A dock's selected route (`VILLAGE` or `PLAYER` target, plus a player deal's trade limit and count) and its persisted form (`cacxvecompat_routes` SavedData) |
| `core/PlayerMarket` | Market server logic: post/withdraw/accept, seller/buyer checks, in-flight payment reservation, trade counting and limits, client views, cleanup |
| `core/MarketListing`, `MarketData`, `MarketRules` | Offer record (with trade limit/count), its SavedData (`cacxvecompat_player_market`), and pure rules (validation, mirroring, seller proxy, limits) |
| `core/DockNames`, `DockNameData` | Dock display names: village name, custom name, or default "&lt;owner&gt; Dock &lt;n&gt;"; rename rules; SavedData `cacxvecompat_dock_names` |
| `core/SaveFormat` | `FormatVersion` stamp and per-entry fault tolerance shared by the SavedData classes |
| `core/RouteCandidates`, `ServiceContext` | Which partner docks `DockRegistry.serviceDock` may see (pure rules + live wiring) |
| `core/RouteNetwork`, `MarketNetwork` | The `cacxvecompat:routes` channel. Bump `RouteNetwork.PROTOCOL` when any message changes |
| `core/CompatCaravanDockMenu`, `CompatCaravanDockScreen` | Replacement dock UI (Villages / Players tabs) for plain `caravan_dock` blocks |
| `client/PlayerMarketScreen`, `client/MarketClient` | Market list screen; client-only, reached through `DistExecutor` |
| `core/VillageOffers`, `client/VillageOffersScreen` | Find Trades: server builds the village list (overview or sample-filtered offers, pure `build`/`matching` rules), sent on the `routes` channel to a paginated screen |
| `gametest/*` | GameTests (shipped in the jar but only registered when GameTests are enabled) |

### How routing works
- Native C&C pairs docks in `DockRegistry.serviceDock`, which loops over `docks.entrySet()`. `DockRegistryRouteMixin` redirects that call to `RouteCandidates`:
  - a dock with a route sees only its target (village record as-is; for player deals a **passive proxy** built from the listing: never `operating`, no wagon, so native code neither waits for the seller nor sends both wagons to a rendezvous — the buyer drives to the seller's dock);
  - a dock without a route never sees village docks, market stalls, or docks running a route.
- `DockRegistry.whitelisted` is forced true for village partners and for the proxy of the running service call (`ServiceContext`), so market deals need no native whitelist.
- Native `serviceDock` extracts the partner's goods at dispatch (they ride back as the wagon's return load) and deposits cargo with `depositToDock` on arrival; the market's room check guarantees the seller's chest can take the payment.
- A market trade is counted when the buyer's wagon is dispatched (both chests are debited then): `WagonDispatchMixin` → `PlayerMarket.onWagonDispatched`, which only counts while `ServiceContext` holds a market partner. Reaching the buyer's limit stops the route; reaching the seller's limit withdraws the offer. Either way the trip in progress completes.
- Own-dock deals work because the native same-owner check (`selfTrade`) lives in `whitelisted`, which is bypassed for the market proxy; only a dock buying from its own offer is refused (`MarketRules.BuyerBlock.SAME_DOCK`).

### Save data compatibility (routes must never be lost on update)
Compat state lives in three SavedData files in the overworld's `data/` folder: `cacxvecompat_routes`, `cacxvecompat_player_market`, `cacxvecompat_dock_names`. When changing any of them:
1. Never rename a SavedData ID or an existing NBT key, and never change what an existing key means. Only add keys, and give them defaults that keep old data working (e.g. a missing `MaxTrades` reads as 0 = unlimited).
2. If a change can't be done by adding keys, bump the class's `FORMAT_VERSION` and migrate in `load()` based on `SaveFormat.read(...)` (format 1 is the 1.2.0 layout; files without a stamp count as format 1).
3. `load()` must never throw: Minecraft replaces a file whose load fails with an empty one on the next save. Skip bad entries (`SaveFormat.skipped`) instead.
4. Before releasing a version that changes a format, copy its `.dat` files from a test world (e.g. `run-gametest/world/data/` after `runGameTestServer`) to `src/test/resources/savedata/<version>/` and add the version to `SaveCompatibilityTest.RELEASES`. Never delete fixtures of released versions: every release must load all of them.

### Mixins (`cacxvecompat.mixins.json`) and the hand-written refmap
| Mixin | Target |
|---|---|
| `CaravanDockOpenMixin` | `CaravanDockBlock.use` (MC override → refmap `m_6227_`); only plain `caravan_dock` blocks get the compat screen |
| `DockRegistryMixin` | `depositToDock(ServerLevel,BlockPos,ItemStack)`, `onDockDestroyed`, `startOperation`, `whitelisted` |
| `DockRegistryAccessor` | `docks` field (village dock discovery for Find Trades) |
| `DockRegistryRouteMixin` | `serviceDock(ServerLevel,BlockPos,CaravanDockBlockEntity,boolean)` HEAD/RETURN + `Map.entrySet` redirect |
| `WagonArrivalMixin` | second `9.0D` constant in `WagonCoachEntity.tick` (MC override → refmap `m_8119_`) |
| `WagonCoachAccessor` | `phase`, `destPos`, `serviceOutbound`, `serviceDockPos` fields |
| `WagonDispatchMixin` | `dispatch(BlockPos,List,List)` TAIL: test probe, log, market trade counting |
| `WagonReturnMixin` | `completeArrival(ServerLevel)` TAIL → immediate redispatch |

There are no client mixins: the compat screens are our own classes.

`src/main/resources/cacxvecompat.refmap.json` is **hand-maintained** (no mixin annotation processor). Any mixin target that is a Minecraft (SRG-obfuscated) name — including C&C methods that *override* Minecraft methods such as `tick`/`use`/`init`/`render` — needs an entry in both `mappings` and `data.searge`, or it works in dev but crashes in production. C&C's own methods and fields need no entry. Always give overloaded targets a full descriptor.

### Updating to a new Caravans & Convoys or Village Expansion release
1. Download the new jar into `libs/` and update the coordinate in `build.gradle` (and the table above).
2. Decompile old and new jars with ForgeFlower (`java -jar forgeflower.jar -dgs=1 <jar> <outdir>`; the jar ships in the ForgeGradle cache under `net/minecraftforge/forgeflower`) and diff `trade/DockRegistry`, `entity/WagonCoachEntity`, `block/*`.
3. Re-check every row of the mixin table: method names, descriptors, overloads, the `9.0D` ordinal (`javap -c` on `m_8119_`), and the native `serviceDock` partner filter/rendezvous logic `RouteCandidatesTest` mirrors.
4. `gradlew build` then `gradlew runGameTestServer` — mixin failures surface as `Mixin apply failed … InvalidInjectionException` at startup.
5. Update the `versionRange`s in `META-INF/mods.toml`, `changelog.txt` and the tested-with line above.

## Issues & source

- Source: https://github.com/AnthonyNGarcia/CACVXECompat
- Bug reports: https://github.com/AnthonyNGarcia/CACVXECompat/issues
