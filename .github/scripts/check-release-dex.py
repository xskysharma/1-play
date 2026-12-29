#!/usr/bin/env python3
"""Check actual defined player classes in a release APK's DEX, not mere string references.

This is evidence that critical class names are retained; it does not prove all
methods were unoptimized or that ART accepts every bytecode path.
"""
import re
import struct
import sys
import zipfile

REQUIRED_CLASSES = {
    'Lcom/streamtube/app/player/PlayerManager;',
    'Lcom/streamtube/app/ui/screens/watch/PlayerControlsKt;',
    'Lcom/streamtube/app/ui/screens/watch/PlayerSheetKt;',
    'Lcom/streamtube/app/ui/screens/watch/TelevisionPlayerKt;',
}


def defined_classes(dex):
    def u32(offset):
        return struct.unpack_from('<I', dex, offset)[0]

    if len(dex) < 112 or not re.fullmatch(rb'dex\n[0-9]{3}\x00', dex[:8]) or u32(40) != 0x12345678:
        raise ValueError('Unknown or invalid DEX header')
    strings, strings_off = u32(56), u32(60)
    types, types_off = u32(64), u32(68)
    classes, classes_off = u32(96), u32(100)
    for count, offset, stride in ((strings, strings_off, 4), (types, types_off, 4), (classes, classes_off, 32)):
        if count and (offset < 112 or offset + count * stride > len(dex)):
            raise ValueError('DEX table out of bounds')
    for i in range(classes):
        type_id = u32(classes_off + i * 32)
        if type_id >= types:
            raise ValueError('Invalid DEX class type index')
        string_id = u32(types_off + type_id * 4)
        if string_id >= strings:
            raise ValueError('Invalid DEX descriptor string index')
        offset = u32(strings_off + string_id * 4)
        # String data starts with a ULEB128 length, then modified UTF-8.
        for _ in range(5):
            b = dex[offset]
            offset += 1
            if not b & 0x80:
                break
        else:
            raise ValueError('Invalid DEX string length')
        end = dex.index(b'\x00', offset)
        yield dex[offset:end].decode('ascii', errors='replace')


def main(apk):
    found = set()
    with zipfile.ZipFile(apk) as archive:
        for entry in archive.infolist():
            if re.fullmatch(r'classes(?:[0-9]+)?\.dex', entry.filename):
                found.update(REQUIRED_CLASSES.intersection(defined_classes(archive.read(entry))))
    missing = REQUIRED_CLASSES - found
    if missing:
        raise ValueError(f'Critical player class names missing from actual APK DEX: {sorted(missing)}')
    print('Defined, non-obfuscated player classes:', ', '.join(sorted(found)))


if __name__ == '__main__':
    try:
        main(sys.argv[1])
    except (OSError, ValueError, IndexError, struct.error, zipfile.BadZipFile) as error:
        print(f'Release DEX check failed: {error}', file=sys.stderr)
        sys.exit(1)
