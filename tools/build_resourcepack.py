"""Builds the server resource pack: zips resourcepack/ into docs/resourcepack/Voxel-pack.zip (served by GitHub
Pages) and writes its SHA1 to docs/resourcepack/sha1.txt. The zip is deterministic (sorted files, fixed timestamps),
so the SHA1 only changes when a file in the pack changes, and players only download it again then. Files are stored
uncompressed, because compression output differs between machines (zlib versions) and would change the SHA1.

Run: python3 tools/build_resourcepack.py
server.properties only needs the resource-pack URL (no SHA1), so a new build reaches players on their next join.
"""

import hashlib
import os
import zipfile

ROOT = os.path.join(os.path.dirname(__file__), '..')
SRC = os.path.join(ROOT, 'resourcepack')
OUT_DIR = os.path.join(ROOT, 'docs', 'resourcepack')
ZIP = os.path.join(OUT_DIR, 'Voxel-pack.zip')
URL = 'https://mathijsboogaert.github.io/Voxel/resourcepack/Voxel-pack.zip'


def main():
    files = []
    for dirpath, _, names in os.walk(SRC):
        for name in names:
            if name.startswith('.'):
                continue
            full = os.path.join(dirpath, name)
            files.append((os.path.relpath(full, SRC).replace(os.sep, '/'), full))
    files.sort()

    os.makedirs(OUT_DIR, exist_ok=True)
    with zipfile.ZipFile(ZIP, 'w', zipfile.ZIP_STORED) as z:
        for arc, full in files:
            info = zipfile.ZipInfo(arc, date_time=(2026, 1, 1, 0, 0, 0))
            info.external_attr = 0o644 << 16
            with open(full, 'rb') as f:
                z.writestr(info, f.read())

    with open(ZIP, 'rb') as f:
        sha1 = hashlib.sha1(f.read()).hexdigest()
    with open(os.path.join(OUT_DIR, 'sha1.txt'), 'w') as f:
        f.write(sha1 + '\n')

    print(f'{len(files)} files -> {os.path.relpath(ZIP, ROOT)}')
    print()
    print('server.properties:')
    print(f'resource-pack={URL}')
    print(f'(sha1: {sha1})')


if __name__ == '__main__':
    main()
