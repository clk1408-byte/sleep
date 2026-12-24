"""The build uses the Android 6 library, which doesn't know the newer foregroundServiceType attribute.
The manifest carries maxSdkVersion="2" on the service instead; this rewrites that attribute's id in the compiled
manifest to foregroundServiceType (0x01010599), where 2 means mediaPlayback."""
import struct, sys
p = sys.argv[1]; b = bytearray(open(p, 'rb').read())
old, new = struct.pack('<I', 0x01010271), struct.pack('<I', 0x01010599)
pos = struct.unpack_from('<I', b, 12)[0] + 8          # resource map follows the string pool
kind, _, size = struct.unpack_from('<HHI', b, pos)
assert kind == 0x0180
hits = [i for i in range(pos + 8, pos + size, 4) if b[i:i+4] == old]
assert len(hits) == 1
b[hits[0]:hits[0]+4] = new
open(p, 'wb').write(b)
