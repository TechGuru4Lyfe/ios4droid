# iOS4Droid

Runs iOS for the iPhone 4 inside an Android app, in an original handset frame whose keys work: Home, power, volume and the
ring switch. The start screen chooses between four versions, each with its own data:

| | Build | Your own IPSW | SHA-1 |
| --- | --- | --- | --- |
| iOS 4.0, the first public iOS 4 (21 June 2010) | 8A293 | `iPhone3,1_4.0_8A293_Restore.ipsw` | `171c2a3995fa149f2a369ccd87f82c5c30da3f88` |
| iOS 5.0, the first with Notification Center (12 October 2011) | 9A334 | `iPhone3,1_5.0_9A334_Restore.ipsw` | `aacd559fee6652685c89de74b89a62de27ce938f` |
| iOS 6.0, the last with the classic look (19 September 2012) | 10A403 | `iPhone3,1_6.0_10A403_Restore.ipsw` | `4553077c61fd9c487c906ee419d2159f807a00fb` |
| iOS 7.0, the redesign, with Control Center (18 September 2013) | 11A465 | `iPhone3,1_7.0_11A465_Restore.ipsw` | `c4e75b4c2be8480c1b61cd1f1a0c9c3291b03db7` |

**No Apple files are included.** The app asks for your own IPSW and prepares the device on the phone. Please don't add firmware
to issues or to this repository.

> iOS 4.0 runs on a Pixel phone. iOS 5.0, 6.0 and 7.0 (the last two new in 0.5.0) ran from the app's own code on a PC and are
> not confirmed on a phone yet.

## Works
Home screen, touch with up to five fingers, Settings, Phone, iPod, Safari (plain HTTP), Notes, Maps without tiles, volume,
ring switch, sound output, sleep and wake, slide to power off, keeping changes between starts.

From the phone, since 0.2.0:

| The phone's | In iOS |
| --- | --- |
| battery level, plugged in or not | the battery, the bolt while charging, the plug when full |
| mobile signal, operator's name, no service | the bars, the name, Searching |
| Wi-Fi strength; on mobile data instead | the fan; 3G, with data over it |
| accelerometer, gyroscope, compass | rotation, tilt, shake, the Compass app |
| position | Maps, Compass, photos (with Android's location permission) |
| back and front cameras, microphone | Camera, Voice Memos (permission asked at first use) |
| vibration motor | buzzes |
| time zone | sent by the simulated network |

## iOS 5.0
Notification Center, banners, the new lock screen, Newsstand, Reminders and the rest of 5.0's own apps. On first start iOS's own
Setup asks for language, Wi-Fi and Apple's terms; choose Set Up as New iPhone and skip the Apple ID. Checked on a PC: all of
the table above, sound, apps, jailbreak, restarts. In Maps the location button kept spinning there, without internet, while
Compass showed the right position.

## iOS 6.0 and 7.0
Both start with iOS's own Setup, like 5.0. Checked on a PC: Home and lock screen, Notification Center, 7.0's Control Center,
Safari (plain HTTP), Mail's first page, Compass, sound, apps, jailbreak, restarts. Apple's Maps opens, but its map stays blank: it is
drawn with OpenGL. 7.0 is the heaviest: its first start takes several minutes, later ones longer than the others', and the first
slide to unlock after a start may have to be repeated. Its blur is a plain tint. Control Center comes up with a swipe from the
bottom edge; it may begin on the frame, beside the Home key.

## Apps and jailbreak
Press Back while iOS runs.

- **Install an IPA** hands the file to iOS's own installer, so the app gets a normal icon and is deleted the normal way. It must
  be 32-bit (armv6 or armv7), need no more than the iOS it goes into, and not be encrypted: App Store downloads are, and only run on their
  buyer's devices. Install only apps you have the right to use.
- **Jailbreak (Cydia)** downloads saurik's Cydia bootstrap that [Legacy iOS Kit](https://github.com/LukeZGD/Legacy-iOS-Kit) keeps
  (8 MB, fixed revision, SHA-256 checked; not part of this repository) and unpacks it. It survives restarts. Factory reset undoes
  it. Cydia needs its own servers for packages; whether they still answer is out of this project's hands.
  Until 0.4.0 the app used an older Cydia, which moves system folders to the data volume; after that Safari and Mail no longer
  opened. Choosing Jailbreak once more in 0.5.0 moves the folders back and keeps the installed packages.

## Doesn't
GPU: everything is drawn in software, so animations are slow and OpenGL games won't run. Real calls and texts, Bluetooth,
the proximity and light sensors. Most of today's web needs newer TLS than these versions have.
Position comes in place of Apple's Wi-Fi and cell location service, not as GPS, so it moves in steps: iOS asks again when it
scans for networks. The compass wants a figure eight first, as the real one did.

## Needs
Android 10+, arm64, 4 to 5 GB free for setup and about half of that afterwards, for each version.

## How setup works
`Builder.java` decrypts the IPSW's parts and lays out the emulated flash. `assets/recipe.bin` (4.0) and
`recipe5.bin` to `recipe7.bin` list which blocks go where and what changes: a writable fstab, software compositing, Bluetooth off, `lockdownd`'s own development-activation
path, the catalog's new layout and the data-protection keybag of the emulated unit. `tools/check.sh` proves the result
equals the device that FirmwareKit prepares, byte for byte.

iOS 5 keeps its system files compressed; the one that changes (`lockdownd`) is unpacked from your IPSW too. Its data volume has
content protection on, as a restore formats it: without it 5.0's location service can't open its cache.

6.0 and 7.0 come up as factory-activated units instead of with a changed `lockdownd`. In `installd` one instruction changes
(`prep/recipes/files6.txt`, `files7.txt`), 7.0's kernel may mount its system volume writable, and its CoreImage takes the CPU
renderer (`patches7.txt`). Some of 7.0's background services (updates, usage reports, Bluetooth's other servers) are off.

## How the phone's hardware gets in
`Link.java` listens to Android and sets the emulator's properties over its control socket; `hw/misc/ios_bridge.c` (in the
patch) hands back what iOS switches on, and takes camera pictures from a mapped file and the microphone from a pipe.
iOS's location service is pointed at an address inside the emulator's own network (4.0: one string in the prepared device,
changed on the phone at start; later ones: the service's own preference), where `Als.java` answers with the phone's position. The app itself sends none of it anywhere.

## How the app reaches into iOS
`guest/agent.c` lies in the prepared flash where iOS has `CrashHousekeeping`, a start-up job that only tidies crash logs, and so
runs as root. It takes orders from the emulator alone, over a coprocessor instruction the emulator traps, and opens no socket.
`Guest.java` gives the orders. Signature checks are off in this emulated kernel; for an install `guest/install.c` also creates
`/var/mobile/tdmtanf`, a switch Apple's `installd` has for skipping them, and removes it afterwards (4.0 and 5.0). Both programs are built
with `guest/mkmacho.py` (clang and lld, no Apple tools): `mkmacho.py agent.c agent CrashHousekeeping` and
`mkmacho.py install.c install com.techguru.ios4droid.install install.ent`, into `assets/guest/`.

## Building
1. Check out [qemu-ios](https://github.com/samhenrigold/qemu-ios) at `3225de2b8ca2af2872eea0c1565f5e4eeb19ca43`, apply
   `engine/qemu-ios-ios4.patch`; put libslirp 4.9.5 in `subprojects/slirp` with the three patches from
   `subprojects/packagefiles` and `engine/libslirp-android-dns.patch`.
2. Cross-build the libraries with NDK r28c (`engine/deps.sh`, `deps2.sh`, `cross.txt`; `compat.c` and `jmp.S` as `librt.a`), then
   QEMU with `engine/bq.sh`. Paths are the original build machine's.
3. Strip `qemu-system-arm` into `lib/arm64-v8a/libqemu_ios4.so`.
4. `ANDROID_HOME=... ./build.sh` (makes its own `key.jks` the first time; keep it out of git).

`prep/` holds what made the recipe: a cut-down Linux port of FirmwareKit (needs
[swift-binary-parsing](https://github.com/apple/swift-binary-parsing) 0.0.4 in `dep/`) and the keybag helper.

A recipe: `fwprep` (with a `files.txt` and `patches.txt` beside the entry, if any), from 5.0 on `tools/nogps.py` on `kboot.bin`, a copy of the store, `prep/keybag.sh`, another copy, `tools/layout.py`,
`tools/sources.py` (for 5.0 with `usr/libexec/lockdownd`, later `usr/libexec/installd`), then `tools/check.sh V4` to `V7`.

## Credits and license
GPL-2.0. The emulator is QEMU with devos50's and samhenrigold's qemu-ios work; device preparation follows FirmwareKit from
[LightTouchMac](https://github.com/samhenrigold/LightTouchMac) (GPL-2.0-or-later). It also links glib and proxy-libintl
(LGPL-2.1+), nettle (LGPL-3+/GPL-2+), libffi and pixman (MIT), PCRE2 and libslirp (BSD), libfdt (GPL-2.0/BSD) and OpenSSL 3
(Apache-2.0). Not affiliated with Apple.
