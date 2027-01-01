# NX Car Home

A light home screen for Android car displays, with tyre pressure built in. It is [Car Home 1.3.0](https://github.com/mrtanmaypandey/car-home/tree/v1.3.0) by Tanmay Pandey with [NX TPMS](https://github.com/sachinxp/NX_tpms) in the place of the Map tile.

![Home screen with the tyre tile](docs/home.png)

| An alarm | The tyre page |
|---|---|
| ![Front right too low](docs/alarm.png) | ![Tyre pressure page](docs/tyres.png) |

## What the tyre part does

- Shows pressure and temperature for four tyres and the spare. The wheels on the small car change colour.
- Hears the sensors through the display's own Bluetooth, or through the NX TPMS **ESP32 USB adapter** when that is plugged in.
- Sounds an alarm for too low, too high or too hot, also while a map is in front. **Snooze** is on the tile.
- Sounds for six seconds, once, when a sensor has been silent for 10 minutes.
- Says once per drive how the tyres are.

It starts with the same limits and packet format as NX TPMS: 25 to 45 psi, 80 °C, 5 minutes snooze.

Left out, because they belong in NX TPMS itself: history and charts, CSV export, several vehicles, the floating overlay, and writing firmware to the ESP32.

## Set up

1. Switch off monitoring in the NX TPMS app, or remove the app. Only one app at a time can use the USB adapter.
2. Install NX Car Home and open it. Allow location: Android needs it to look for Bluetooth sensors. The USB adapter doesn't.
3. Tap the tyre tile, then a tyre, then its sensor in the list.
   Or copy everything from NX TPMS: export its settings there, then here **Tyre pressure, Settings, Copy from NX TPMS**.
4. Say yes when it asks to be your home screen. It then starts with the display, and the tyres are watched from then on.
5. With the ESP32 adapter, tick **always** when Android asks about the USB device.

**Want the Map, Work and Home back?** Tyre pressure, Settings, **Large tile**. That also stops the tyre monitoring. To have a maps app and the tyres together, hold one of the four app buttons, such as Radio, and choose your maps app.

## Build

Open the folder in Android Studio (JDK 21, SDK platform 36) and press Run, or:

```
./gradlew test assembleDebug
```

The app is then `build/outputs/apk/debug/NXCarHome-debug.apk`. GitHub also builds it after each push: open **Actions**, the newest run, **Artifacts**. Each of those is signed with a different test key, so Android won't install one over another. For updates that keep the settings, always build on the same computer or sign with your own key.

`./preview.sh` draws the screen at 15 display sizes and checks that every word fits, without a device or the Android SDK.

**Update NX Car Home** in Settings looks for releases at `github.com/sachinxp/nx-car-home`. Change `RELEASES` in `Install.java` if the project has another address. A release needs the tag `v1.0.1` and a file `CarHome-1.0.1.apk`.

## Safety

Tyre figures come by radio and can be late or missing. Check tyres with a gauge, and trust the car's own instruments.

## Licence

[MIT](LICENSE). **Don't merge Car Home 1.4.0 or later into this**: those versions have a licence that doesn't allow it. See [NOTICE.md](NOTICE.md).
