#!/usr/bin/env python3
"""Turn the seed's ice cave areas into an MCA Selector selection of chunks that are safe to trim.

Usage:  python3 trim/trim_list.py trim/targets.json trim/out [--visited-seconds 60] [--pad 1]

targets.json lists the 26.4 ice cave areas from the seed (cubiomes), already without the chunks within
48 blocks of a border, shop or marker on the Voxel map. This script downloads only the region files
those chunks are in (same SFTP settings as tools/sync_logs.py) and drops every chunk a player has spent
more than --visited-seconds in, plus --pad chunks around it (roads, bridges, flight paths). What is left
has never really been visited, so deleting it loses nothing and lets 26.4 generate it again.

Writes, per area and for all of them together, an MCA Selector selection file (Selection -> Import
selection), plus summary.json with the counts.
"""

import argparse
import gzip
import json
import os
import re
import struct
import sys
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, '..', 'tools'))
sys.path.insert(0, os.path.join(HERE, '..', 'tools', 'world'))
import nbt  # noqa: E402
from sync_logs import connect  # noqa: E402


def chunk_info(buf):
    """(cx, cz) -> inhabited ticks for every full chunk in a region file; -1 if it can't be read."""
    out = {}
    for ci in range(1024):
        off = int.from_bytes(buf[ci * 4 : ci * 4 + 3], 'big')
        if not off:
            continue
        pos = off * 4096
        length = struct.unpack_from('>I', buf, pos)[0]
        comp = buf[pos + 4]
        body = buf[pos + 5 : pos + 4 + length]
        try:
            raw = {1: gzip.decompress, 2: zlib.decompress, 3: lambda b: b}[comp](body)
            c = nbt.parse(raw)
            out[(c['xPos'], c['zPos'])] = c.get('InhabitedTime', 0)
        except Exception:
            out[('?', ci)] = -1
    return out


def slug(name):
    return re.sub(r'[^a-z0-9]+', '-', name.lower()).strip('-')


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('targets')
    ap.add_argument('out')
    ap.add_argument('--visited-seconds', type=int, default=60)
    ap.add_argument('--pad', type=int, default=1)
    a = ap.parse_args()
    with open(a.targets) as f:
        t = json.load(f)
    os.makedirs(a.out, exist_ok=True)

    regions = sorted({(cx >> 5, cz >> 5) for ar in t['areas'] for cx, cz in ar['targets']})
    remote_dir = (os.environ.get('SFTP_REGION_DIR') or 'world/dimensions/minecraft/overworld/region').strip('/')
    inhabited, unreadable, missing = {}, 0, 0
    transport, sftp = connect()
    try:
        for i, (rx, rz) in enumerate(regions, 1):
            name = f'r.{rx}.{rz}.mca'
            try:
                with sftp.open(f'{remote_dir}/{name}', 'rb') as f:
                    f.prefetch()
                    buf = f.read()
            except OSError:
                missing += 1
                continue
            for k, v in chunk_info(buf).items():
                if k[0] == '?':
                    unreadable += 1
                else:
                    inhabited[k] = v
            print(f'  [{i}/{len(regions)}] {name}', flush=True)
    finally:
        sftp.close()
        transport.close()

    limit = a.visited_seconds * 20
    visited = {k for k, v in inhabited.items() if v > limit or v < 0}
    keep = {(x + dx, z + dz) for x, z in visited for dx in range(-a.pad, a.pad + 1) for dz in range(-a.pad, a.pad + 1)}

    summary, every = [], []
    for ar in t['areas']:
        sel = [(x, z) for x, z in ar['targets'] if (x, z) in inhabited and (x, z) not in keep]
        fname = f'{slug(ar["name"])}-{ar["center"][0]}_{ar["center"][1]}.csv'
        summary.append(
            dict(
                name=ar['name'], center=ar['center'], dist=ar['dist'], ice_chunks=ar['chunks'],
                candidates=len(ar['targets']), trim=len(sel), file=fname,
                visited=[[x, z] for x, z in ar['targets'] if (x, z) in visited],
                minutes=[[x, z, round(inhabited[(x, z)] / 1200, 1)] for x, z in ar['targets'] if (x, z) in inhabited],
            )
        )  # fmt: skip
        lines = [f'{x >> 5};{z >> 5};{x};{z}' for x, z in sorted(sel)]
        if lines:
            with open(os.path.join(a.out, summary[-1]['file']), 'w') as f:
                f.write('\n'.join(lines) + '\n')
        every += lines
    with open(os.path.join(a.out, 'all-areas.csv'), 'w') as f:
        f.write('\n'.join(every) + '\n')
    with open(os.path.join(a.out, 'summary.json'), 'w') as f:
        json.dump(
            dict(visited_seconds=a.visited_seconds, pad=a.pad, regions=len(regions), missing_regions=missing,
                 unreadable_chunks=unreadable, areas=summary), f, indent=1,
        )  # fmt: skip
    for s in summary:
        print(f'{s["name"]:34} {s["candidates"]:5} candidates, {len(s["visited"]):4} visited, {s["trim"]:5} to trim')
    print(f'{len(every)} chunks in all-areas.csv; {missing} regions missing, {unreadable} unreadable chunks (kept)')


if __name__ == '__main__':
    main()
