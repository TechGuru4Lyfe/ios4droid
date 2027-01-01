#!/bin/bash
# writes the keybag into dev/nand and dev/nor.bin directly
D=/home/claude/fw/dev; mkdir -p run/kb
timeout ${1:-150} /home/claude/src/qemu-ios/build/qemu-system-arm -M iPhone-4,kboot=$D/kboot-restore.bin,nor-rw=$D/nor.bin,nand=$D/nand,die-id=0xf2463b86:0x5ae52661,wifi=off -display none -audio driver=none -monitor none -serial file:run/kb/serial.log -no-reboot > run/kb/qemu.log 2>&1; echo rc $?
