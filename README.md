# Contour watch face

A Wear OS watch face that draws the land around you: contour lines every 5 m of height (more in very steep mountains), water in dark blue, and a dot where you are. It turns with you, so up is the way you face. The small arrowhead on the rim points north.

![The face in São Paulo, New York and San Francisco](docs/three-cities.png)

Also shown: time, date, your altitude, battery, steps and heart rate.

**Tap the map to zoom**: normal, wide, close. The further out, the more height between the lines, so they stay easy to read. A label says how wide the map is and how far apart the lines are.

**Make it yours**: hold the watch face and choose *Customize*.

- Colours: grey, sand, moss, ice or night red
- Date: day/month/year, month/day/year or year-month-day
- Time: 24 or 12 hours
- Bottom strip: three places, each for battery, steps, heart rate, something from another app, or nothing
- Altitude: on or off

For metres or feet, open the *Contour map* app on the watch.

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
6. Hold your current watch face and choose *Contour*. If the map stays empty, hold the face > Customize > Map > *Contour map*.
7. Turn *Wireless debugging* off again.

**Updating:** install both files again the same way, with `adb install -r`. Version 1.1 needs both: with only the map app updated, lakes turn white.

To remove everything, uninstall *Contour map* and *Contour* from the watch.

### The arrow and your compass app disagree?

The arrow points to **true north**, like the top of a map. Many compass apps, including Samsung's, show **magnetic north** by default. The gap depends on where you are: about 21° in São Paulo, for example. Set the compass app to true north to compare them.

If they still differ, move the watch in a figure of eight to calibrate it, away from magnets and large metal objects.

## Privacy

There is no account, no advertising and no tracking. To draw the map, the watch downloads map squares a few kilometres wide from Amazon (elevation) and OpenFreeMap (water), so those two services can see roughly where you are. The position itself comes from Google's location service on the watch. Squares are kept on the watch, so places you have been to work offline, at the zoom levels you used there.

The compass is read only while the screen is on and this face is in use.

## How it is built

| Module | What it is |
| --- | --- |
| `watchface` | The face: Watch Face Format XML, no code (Wear OS allows nothing else). |
| `map-provider` | Companion app on the watch: finds the position, draws the map, reads the compass, hands both to the face. |
| `terrain-core` | Plain Kotlin contour and water engine, with tests. Needs no Android SDK. |
| `design` | Browser preview of the design. |

### Build and test

    ./gradlew :terrain-core:test :map-provider:assembleRelease :watchface:assembleRelease

Needs `local.properties` with `sdk.dir=<Android SDK path>`. The files end up in `map-provider/build/outputs/apk/release` and `watchface/build/outputs/apk/release`.

They are signed with your computer's debug key unless `local.properties` also names a key: `release.keystore`, `release.alias` and `release.password`. A watch only accepts an update signed with the same key as the version it has; otherwise uninstall that first.

### Turning

Faces cannot read the compass, so `CompassService` stays running and reads it while the screen is on and this face is in use. It sends the direction at most twice a second; Wear OS passes it on within half a second (0.2 s on a Watch6 Classic) and the face smooths the turn.

### Bottom strip

A face can read battery, steps and heart rate live, but a slot can only show what an app sends it. So for those three the map app sends just a word (`LiveSources.kt`), and the face shows the live value in its place.

### Design preview

    ./gradlew :terrain-core:exportPreview --args="lines.json 'Name;lat;lon' 'Name;lat;lon;WIDE' 'Name;lat;lon;CLOSE'"
    python design/build.py lines.json preview.html

## Data

- Elevation: Terrain Tiles, https://registry.opendata.aws/terrain-tiles. Mostly satellite radar with a point every 30 m, so in cities the lines partly follow buildings, and fine detail is approximate.
- Water: [OpenFreeMap](https://openfreemap.org) © [OpenMapTiles](https://www.openmaptiles.org), data from [OpenStreetMap](https://www.openstreetmap.org/copyright)
- Font: Jost, SIL Open Font License (`watchface/licenses`)

The code is under the MIT License (`LICENSE`).
