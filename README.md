![Create: Hopper Plus](docs/branding/CHP_README_Banner.png)

# Create: Hopper Plus

A five-slot filtering hopper for Create.

[한국어](README_ko.md)


## Gallery
![Hopper Plus](docs/gallery/01_Hopper_Plus.png)
*Brass-and-andesite hopper. The open intake and compact spout show the direction of item flow.*

![Five configurable slots](docs/gallery/02_Slot_Controls.png)
*Independent pull and push, plain items, Create list and attribute filters, and Filter Plus. Coral corners mark a blocked output; a gold padlock marks a slot that takes no new items.*

![Status at a glance](docs/gallery/03_Status.png)
*Green windows show which slots hold items. A redstone signal pauses transfer.*

![Downward and side output](docs/gallery/04_Installation.png)
*Downward and side output share the same body, with the outlet facing the destination.*

Screenshots were taken in Minecraft with the release art loaded. The filter shown comes from Create: Filter Plus, an optional add-on.

## Features
- Five slots, each with its own filter, pull amount and push amount (1–64) and lock.
- Filters accept plain items, Create list and attribute filters, and Filter Plus filters (optional).
- Locked slots take no new items but still push out what they hold. Slots that are blocked ahead are skipped.
- Create wrench turns the output direction. Create clipboard copies and pastes settings.
- Redstone stops it, comparators read it, JEI can drag plain items into filter slots.
- Throughput is capped at 64 items per 8 ticks (160 items per second).
- Green side windows show which slots hold items.

## Recipe
Brass sheet, electron tube, brass sheet / iron sheet, hopper, iron sheet.

## Requirements
- Minecraft 1.21.1, NeoForge 21.1.266
- Create 6.0.10 (required)
- Filter Plus, JEI (optional)

## License
MIT, for both the code and the art (textures, models, GUI, icon and gallery). See [LICENSE](LICENSE).
Create and its assets belong to their respective owners and are not included in this mod.

## Building
```
./gradlew build                      # build/libs/create_hopper_plus-<version>.jar
./gradlew runGameTestServer          # automated tests (add libs/cuf-0.10.7.jar to include Filter Plus; -PnoCfp to leave it out)
xvfb-run -a ./gradlew runClientSmoke -Pjei   # client smoke test: GUI, wrench, clipboard, JEI drag
```
