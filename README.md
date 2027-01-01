# iOS4Droid

Runs iOS 4.0 (8A293, 21 June 2010, the first public iOS 4) for the iPhone 4 inside an Android app, in an original handset
frame whose keys work: Home, power, volume and the ring switch.

**No Apple files are included.** The app asks for your own `iPhone3,1_4.0_8A293_Restore.ipsw`
(SHA-1 `171c2a3995fa149f2a369ccd87f82c5c30da3f88`) and prepares the device on the phone. Please don't add firmware to issues
or to this repository.

> Runs on a Pixel phone. What is new in 0.3.0 (apps, jailbreak) ran from the app's own code against iOS 4.0 on a PC and is not
> confirmed on a phone yet.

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

## Apps and jailbreak
Press Back while iOS runs.

- **Install an IPA** hands the file to iOS's own installer, so the app gets a normal icon and is deleted the normal way. It must
  be 32-bit (armv6 or armv7), need no more than iOS 4.0, and not be encrypted: App Store downloads are, and only run on their
  buyer's devices. Install only apps you have the right to use.
- **Jailbreak (Cydia)** downloads the Cydia bootstrap that [gala](https://github.com/codyd51/gala) keeps for this firmware
  (15 MB, fixed revision, SHA-256 checked; not part of this repository), unpacks it and lets `/private/var` keep set-user-ID
  programs. It survives restarts. Factory reset undoes it. Cydia needs its own servers for packages; whether they still answer
  is out of this project's hands.

## Doesn't
GPU: everything is drawn in software, so animations are slow and OpenGL games won't run. Real calls and texts, Bluetooth,
the proximity and light sensors. Most of today's web needs newer TLS than iOS 4.0 has.
Position comes in place of Apple's Wi-Fi and cell location service, not as GPS, so it moves in steps: iOS asks again when it
scans for networks. The compass wants a figure eight first, as the real one did.

## Needs
Android 10+, arm64, about 4 GB free for setup and 1.5 GB afterwards.

## How setup works
`Builder.java` decrypts the IPSW's parts and lays out the emulated flash. `assets/recipe.bin` (262 KB) lists which blocks
go where and what changes: a writable fstab, software compositing, Bluetooth off, `lockdownd`'s own development-activation
path, the catalog's new layout and the data-protection keybag of the emulated unit. `tools/check.sh` proves the result
equals the device that FirmwareKit prepares, byte for byte.

## How the phone's hardware gets in
`Link.java` listens to Android and sets the emulator's properties over its control socket; `hw/misc/ios_bridge.c` (in the
patch) hands back what iOS switches on, and takes camera pictures from a mapped file and the microphone from a pipe.
iOS's location service is pointed at an address inside the emulator's own network (one string in the prepared device, changed
on the phone at start), where `Als.java` answers with the phone's position. The app itself sends none of it anywhere.

## How the app reaches into iOS
`guest/agent.c` lies in the prepared flash where iOS has `CrashHousekeeping`, a start-up job that only tidies crash logs, and so
runs as root. It takes orders from the emulator alone, over a coprocessor instruction the emulator traps, and opens no socket.
`Guest.java` gives the orders. Signature checks are off in this emulated kernel; for an install `guest/install.c` also creates
`/var/mobile/tdmtanf`, a switch Apple's `installd` has for skipping them, and removes it afterwards. Both programs are built
with `guest/mkmacho.py` (clang and lld, no Apple tools): `mkmacho.py agent.c agent CrashHousekeeping` and
`mkmacho.py install.c install com.techguru.ios4droid.install`, into `assets/guest/`.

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

## Credits and license
GPL-2.0. The emulator is QEMU with devos50's and samhenrigold's qemu-ios work; device preparation follows FirmwareKit from
[LightTouchMac](https://github.com/samhenrigold/LightTouchMac) (GPL-2.0-or-later). It also links glib and proxy-libintl
(LGPL-2.1+), nettle (LGPL-3+/GPL-2+), libffi and pixman (MIT), PCRE2 and libslirp (BSD), libfdt (GPL-2.0/BSD) and OpenSSL 3
(Apache-2.0). Not affiliated with Apple.
