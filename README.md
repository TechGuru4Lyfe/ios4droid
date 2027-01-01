# iOS4Droid

Runs iOS 4.0 (8A293, 21 June 2010, the first public iOS 4) for the iPhone 4 inside an Android app, in an original handset
frame whose keys work: Home, power, volume and the ring switch.

**No Apple files are included.** The app asks for your own `iPhone3,1_4.0_8A293_Restore.ipsw`
(SHA-1 `171c2a3995fa149f2a369ccd87f82c5c30da3f88`) and prepares the device on the phone. Please don't add firmware to issues
or to this repository.

> 0.1.2 fixes the crash (signal 4, SIGILL) that stopped 0.1.0 and 0.1.1 early in the boot on newer Arm cores. The fix was
> checked on emulated Armv9 cores and **is not confirmed on a physical phone yet**. iOS itself was checked with the same
> emulator on a PC.

## Works (on the PC build)
Home screen, touch with up to five fingers, Settings, Phone, iPod, Safari (plain HTTP), Notes, Maps without tiles, volume,
ring switch, sound output, a simulated carrier, slide to power off, keeping changes between starts.

## Doesn't
GPU: everything is drawn in software, so animations are slow and OpenGL games won't run. Camera, real calls and texts,
Bluetooth, rotation. Most of today's web needs newer TLS than iOS 4.0 has.

## Needs
Android 10+, arm64, about 4 GB free for setup and 1.5 GB afterwards.

## How setup works
`Builder.java` decrypts the IPSW's parts and lays out the emulated flash. `assets/recipe.bin` (262 KB) lists which blocks
go where and what changes: a writable fstab, software compositing, Bluetooth off, `lockdownd`'s own development-activation
path, the catalog's new layout and the data-protection keybag of the emulated unit. `tools/check.sh` proves the result
equals the device that FirmwareKit prepares, byte for byte.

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
