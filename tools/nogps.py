# nogps.py KBOOT: iOS 5's location service restarts for ever when the GPS chip, which the emulator lacks, doesn't answer.
# Under another name in the device tree it is taken for absent, and Wi-Fi and cell positions come through.
import sys
d = bytearray(open(sys.argv[1], 'rb').read())
at = d.find(b'name' + bytes(28) + b'\x04\0\0\0gps\0')
assert at >= 0, 'no gps node'
d[at + 38] = ord('x')
open(sys.argv[1], 'wb').write(d)
