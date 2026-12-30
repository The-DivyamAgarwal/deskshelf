# DeskShelf

DeskShelf is a ChromeOS-style desktop launcher for Android. It gives a phone a proper desktop: icons you can place anywhere, a shelf/taskbar, an app drawer, folders, widgets and windowed apps.

It is built for using a phone like a small computer — for example on a scrcpy virtual display (1920×1080) with a keyboard and mouse. It starts when you open it and exits back to your normal home screen with Stop DeskShelf.

## Features

- Desktop with free icon placement, drag and drop, and folders by dropping one app onto another
- Shelf/taskbar with launcher button, pinned apps and system tray
- App drawer with search — Win/Super key opens it, Esc closes it
- Right-click desktop menu: view, sort, refresh, new folder/shortcut, display settings, personalize, UI settings
- Nova-style settings: home screen, app drawer, dock, folders, look & feel, gestures, search, backup & restore, advanced
- Themes, wallpapers (built-in or your own image), icon packs, per-app custom icons including photos
- Widgets with move, resize and remove
- Apps open in freeform windows, zoomed out to use the desktop
- Ctrl+Alt+T opens Termux
- No virtual keyboard and no custom cursor — Samsung shows its own pointer when a mouse connects

## Install

Install the APK and open DeskShelf like any app. Do not set it as the default Home app unless you want it always on. Exit with Stop DeskShelf in the right-click menu.

## Build

No Gradle. Needs JDK 17, Android SDK platform android-34, build-tools 34.0.0, and `zip`:

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
./build.sh        # -> dist/DeskShelf.apk
```

## How it works

DeskShelf draws its own desktop inside one Android activity: desktop icons, shelf, app drawer, folders, widgets and settings are all DeskShelf views. Tapping an app launches the real installed app with freeform window bounds requested, so Android/Samsung decides the final window — some apps may still open fullscreen. Layout, pins, folders, widgets and settings are saved on the device. Nothing is uploaded.

For a desktop-sized screen, run it on a scrcpy virtual display:

```bash
scrcpy --new-display=1920x1080/160 --start-app=com.divyam.deskshelf
```

## Install with ADB

Download `DeskShelf-v2.7.apk` from Releases, connect the phone with USB debugging on, then:

```bash
adb devices
adb install -r DeskShelf-v2.7.apk
adb shell monkey -p com.divyam.deskshelf -c android.intent.category.LAUNCHER 1
```

`-r` reinstalls over an older DeskShelf and keeps your layout/settings.

## Fork and build your own

Fork this repository on GitHub, clone your fork, make your changes, build, and install:

```bash
git clone https://github.com/YOUR-USERNAME/deskshelf.git
cd deskshelf
./build.sh
adb install -r dist/DeskShelf.apk
```

To contribute back, push to your fork and open a pull request. See CONTRIBUTING.md.
