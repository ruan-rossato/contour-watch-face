# Contour watch face

A Wear OS watch face that draws a map around you: streets, paths, railways, water and parks, and a blue dot where you are. It turns with you, so up is the way you face. The small arrowhead on the rim points north.

![The face in São Paulo, New York and San Francisco](docs/three-cities.png)

Also shown: 24-hour clock, weekday and date (dd/mm/yyyy), battery, steps and heart rate.

### Choose what you see

Open the *Contour map* app on the watch to tick the layers you want: main roads, side streets, paths, railways, water, parks, buildings and contour lines. The map width (1.2, 2 or 3 km) and the brightness of the lines are there too.

To change the colour of the dot, or put a ring around it, hold the face and choose Customize.

Contour lines are 5 to 100 m of height apart, depending on how steep the land is.

## Install

You need a round watch with **Wear OS 5 or newer** (Settings > About watch > Software information) and a computer on the same Wi-Fi. Tested on a Galaxy Watch6 Classic; other models should work but are untested.

1. Download both `.apk` files from the [latest release](../../releases/latest), and Google's [platform tools](https://developer.android.com/tools/releases/platform-tools), which contain `adb`. Unzip the tools and put the two files in the same folder.
2. On the watch, open Settings > About watch > Software information and tap *Software version* until developer mode is on.
3. In Settings > Developer options, turn on *ADB debugging* and *Wireless debugging*, then open *Wireless debugging* > *Pair new device*.
4. On the computer, open a terminal in that folder. The watch shows the addresses and the code; pairing and connecting use different ports. On Mac, Linux and PowerShell, write `./adb` instead of `adb`.

       adb pair <ip>:<pairing port> <code>
       adb connect <ip>:<port>
       adb install contour-map.apk
       adb install contour-face.apk

5. On the watch, open the *Contour map* app and tap *Allow location* twice: first allow it while using the app, then choose *All the time*.
6. Hold your current watch face and choose *Contour*. If the map stays empty, hold the face > Customize > Map > *Contour map*. If that does not bring it back, for example after *Contour map* was uninstalled, uninstall *Contour*, install it again and choose it: a fresh install connects to the map by itself.
7. Turn *Wireless debugging* off again.

Tap the map to redraw it straight away. To remove everything, uninstall *Contour map* and *Contour* from the watch.

### The arrow and your compass app disagree?

The arrow points to **true north**, like the top of a map. Many compass apps, including Samsung's, show **magnetic north** by default. The gap depends on where you are: about 21° in São Paulo, for example. Set the compass app to true north to compare them.

If they still differ, move the watch in a figure of eight to calibrate it, away from magnets and large metal objects.

## Privacy

There is no account, no advertising and no tracking. To draw the map, the watch downloads map squares a few kilometres wide from OpenFreeMap (streets, water, parks and buildings) and, if contour lines are on, Amazon (elevation), so those services can see roughly where you are. The position itself comes from Google's location service on the watch. Squares are kept on the watch, up to about 60 MB, so places you have been to recently work offline.

The compass is read only while the screen is on and this face is in use. Its effect on battery life has not been measured.

## How it is built

| Module | What it is |
| --- | --- |
| `watchface` | The face: Watch Face Format XML, no code (Wear OS allows nothing else). |
| `map-provider` | Companion app on the watch: finds the position, draws the map, reads the compass, hands both to the face. |
| `terrain-core` | Plain Kotlin street and contour engine, with tests. Needs no Android SDK. |
| `design` | Browser preview of the design. |

### Build and test

    ./gradlew :terrain-core:test :map-provider:assembleRelease :watchface:assembleRelease

Needs `local.properties` with `sdk.dir=<Android SDK path>`. The files end up in `map-provider/build/outputs/apk/release` and `watchface/build/outputs/apk/release`.

They are signed with your computer's debug key unless `local.properties` also names a key: `release.keystore`, `release.alias` and `release.password`. A watch only accepts an update signed with the same key as the version it has; otherwise uninstall that first.

### Turning

Faces cannot read the compass, so `CompassService` stays running and reads it while the screen is on and this face is in use. It sends the direction at most twice a second; Wear OS passes it on within half a second (0.2 s on a Watch6 Classic) and the face smooths the turn.

### Design preview

    ./gradlew :terrain-core:exportPreview --args="lines.json 'Name;lat;lon'"
    python design/build.py lines.json preview.html

## Data

- Elevation: Terrain Tiles, https://registry.opendata.aws/terrain-tiles. Mostly satellite radar with a point every 30 m, so in cities the contour lines partly follow buildings, and fine detail is approximate.
- Streets, water, parks and buildings: [OpenFreeMap](https://openfreemap.org) © [OpenMapTiles](https://www.openmaptiles.org), data from [OpenStreetMap](https://www.openstreetmap.org/copyright)
- Font: Jost, SIL Open Font License (`watchface/licenses`)

The code is under the MIT License (`LICENSE`).
