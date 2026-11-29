"""Finds the End ships whose elytra has been taken, and the End gateways, for the End map.

Reads a folder made by sync_world.py --entities: region/ (the End's region files that changed) and
entities/ (all of the End's entity files). End ships come from the end_city structure starts in the
region files; the elytra is an item frame entity on the ship.

A ship counts as looted when its item frame is there but empty, or when every chunk of the ship has been
fully generated and no item frame is left (someone broke it). Ships that were never visited stay unknown.

The full ship list (with ships that still have their elytra) is kept in the render cache, so a run that
only downloaded the changed regions still knows every ship. Only the looted ones go on the website:

    docs/data/end-ships.json      [{"x": .., "z": ..}, ...]   one per looted ship, at its item frame
    docs/data/end-gateways.json   [{"x": .., "z": ..}, ...]   one per gateway (end_gateway block entity)

Usage: python3 tools/world/end_ships.py WORLD_FOLDER --cache CACHE_DIR [--out ...] [--gateways ...]
"""

import argparse
import gzip
import json
import os
import re
import struct
import sys
import zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import nbt  # noqa: E402

REGION_NAME = re.compile(r'^r\.(-?\d+)\.(-?\d+)\.mca$')
FULL = ('minecraft:full', 'full')


def chunks(path):
    """Yields (chunk_x, chunk_z, nbt) for every readable chunk in a region file."""
    with open(path, 'rb') as f:
        buf = f.read()
    for ci in range(1024):
        off = int.from_bytes(buf[ci * 4 : ci * 4 + 3], 'big')
        if not off:
            continue
        pos = off * 4096
        length = struct.unpack_from('>I', buf, pos)[0]
        comp = buf[pos + 4]
        body = buf[pos + 5 : pos + 4 + length]
        try:
            raw = (
                zlib.decompress(body)
                if comp == 2
                else gzip.decompress(body)
                if comp == 1
                else body
                if comp == 3
                else None
            )
            if raw is None:
                continue
            data = nbt.parse(raw)
        except Exception:
            continue
        pos_ = ints(data.get('Position') or b'')  # entity chunks: [x, z]
        if len(pos_) == 2:
            cx, cz = pos_
        else:
            cx, cz = data.get('xPos'), data.get('zPos')
        if cx is None or cz is None:
            continue
        yield int(cx), int(cz), data


def ints(v):
    """An NBT int array (nbt.py hands those over as raw big-endian bytes) or a list, as a list of ints."""
    if isinstance(v, (bytes, bytearray)):
        return list(struct.unpack(f'>{len(v) // 4}i', v))
    return [int(x) for x in v] if isinstance(v, (list, tuple)) else []


def region_files(folder):
    if not os.path.isdir(folder):
        return []
    return [os.path.join(folder, n) for n in sorted(os.listdir(folder)) if REGION_NAME.match(n)]


def item_id(item):
    return item.get('id') if isinstance(item, dict) else None


def scan_regions(folder):
    """Ship bounding boxes, gateways and fully generated chunks from the downloaded region files."""
    ships, full, gateways = {}, set(), {}
    for path in region_files(os.path.join(folder, 'region')):
        for cx, cz, ch in chunks(path):
            if ch.get('Status') in FULL:
                full.add((cx, cz))
            for be in ch.get('block_entities') or []:
                if be.get('id') == 'minecraft:end_gateway':
                    gateways[f"{be['x']},{be['y']},{be['z']}"] = [int(be['x']), int(be['z'])]
            starts = (ch.get('structures') or {}).get('starts') or {}
            city = starts.get('minecraft:end_city')
            if not isinstance(city, dict):
                continue
            if not ships and not getattr(scan_regions, 'shown', False):
                scan_regions.shown = True  # one sample in the log, in case a new version renames things
                kids = city.get('Children') or []
                first = sorted(kids[0]) if kids else None
                print(f'First end_city start: keys {sorted(city)}; first piece keys {first}')
            for piece in city.get('Children') or []:
                if 'ship' in str(piece.get('Template', '')):
                    bb = ints(piece.get('BB') or b'')
                    if len(bb) == 6:
                        ships[','.join(map(str, bb))] = {'bb': bb}
    return ships, full, gateways


def frames(folder):
    """Every item frame in the End: (x, y, z) -> the id of the item in it, or None."""
    out = {}
    for path in region_files(os.path.join(folder, 'entities')):
        for _, _, ch in chunks(path):
            for e in ch.get('Entities') or []:
                if e.get('id') not in ('minecraft:item_frame', 'minecraft:glow_item_frame'):
                    continue
                if all(k in e for k in ('TileX', 'TileY', 'TileZ')):
                    p = (int(e['TileX']), int(e['TileY']), int(e['TileZ']))
                else:
                    p = tuple(int(v // 1) for v in (e.get('Pos') or [0, 0, 0]))
                out[p] = item_id(e.get('Item'))
    return out


def ship_chunks(bb):
    x0, _, z0, x1, _, z1 = bb
    return {(cx, cz) for cx in range(x0 >> 4, (x1 >> 4) + 1) for cz in range(z0 >> 4, (z1 >> 4) + 1)}


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('folder')
    ap.add_argument('--cache', required=True)
    ap.add_argument('--out', default='docs/data/end-ships.json')
    ap.add_argument('--gateways', default='docs/data/end-gateways.json')
    a = ap.parse_args()

    state_file = os.path.join(a.cache, 'end-ships.json')
    try:
        with open(state_file) as f:
            state = json.load(f)
    except (OSError, ValueError):
        state = {}

    found, full, gateways = scan_regions(a.folder)
    # Gateways are kept like ships: once there, always there. Older state files hold only ships.
    gw_state = state.pop('_gateways', {})
    gw_state.update(gateways)
    # Ships stay in the list once found: they never disappear from the world.
    for key, ship in found.items():
        state.setdefault(key, {}).update(bb=ship['bb'])

    fr = frames(a.folder)
    counts = {'elytra': 0, 'taken': 0, 'unknown': 0}
    for ship in state.values():
        x0, y0, z0, x1, y1, z1 = ship['bb']
        on_ship = {p: item for p, item in fr.items() if x0 <= p[0] <= x1 and y0 <= p[1] <= y1 and z0 <= p[2] <= z1}
        cks = ship_chunks(ship['bb'])
        if any(item == 'minecraft:elytra' for item in on_ship.values()):
            ship['status'] = 'elytra'
            ship['frame'] = next(p for p, item in on_ship.items() if item == 'minecraft:elytra')
        elif on_ship:
            ship['status'] = 'taken'
            ship['frame'] = next(iter(on_ship))
        elif ship.get('frame') or cks <= full:
            # Its frame was seen before and is gone now, or the ship is fully generated without one.
            ship['status'] = 'taken'
        else:
            ship.setdefault('status', 'unknown')
        counts[ship['status']] += 1

    os.makedirs(a.cache, exist_ok=True)
    with open(state_file, 'w') as f:
        json.dump({**state, '_gateways': gw_state}, f)
    gw_out = sorted({tuple(v) for v in gw_state.values()})
    with open(a.gateways, 'w') as f:
        json.dump([{'x': x, 'z': z} for x, z in gw_out], f, indent=2)
        f.write('\n')

    looted = []
    for ship in state.values():
        if ship['status'] != 'taken':
            continue
        if ship.get('frame'):
            x, _, z = ship['frame']
        else:
            x0, _, z0, x1, _, z1 = ship['bb']
            x, z = (x0 + x1) // 2, (z0 + z1) // 2
        looted.append({'x': x, 'z': z})
    looted.sort(key=lambda s: (s['x'], s['z']))
    os.makedirs(os.path.dirname(a.out), exist_ok=True)
    with open(a.out, 'w') as f:
        json.dump(looted, f, indent=2)
        f.write('\n')
    print(
        f'{len(state)} End ships: {counts["taken"]} looted, {counts["elytra"]} with elytra, '
        f'{counts["unknown"]} not visited. {len(fr)} item frames read. {len(gw_out)} gateways.'
    )


if __name__ == '__main__':
    main()
