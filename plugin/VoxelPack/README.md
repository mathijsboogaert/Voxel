# VoxelPack

Paper 26.3 plugin for Voxel. Sends the server resource pack (`resourcepack/` in this repo, served by GitHub Pages)
to players, so `server.properties` needs no `resource-pack` lines.

- On start and on `/pack reload`, the plugin downloads the pack (a few KB) and works out its SHA1. Players cache the
  pack and only download it again when it changed.
- **`/pack reload`** (op): after pushing a new texture, wait for GitHub Pages (about a minute), then run this. A changed
  pack goes to everyone online straight away; no restart.
- **`/pack`** (anyone): get the pack again, for example after declining it.
- `check-minutes` in `config.yml` makes it look for a new pack on its own (off by default).

Built by GitHub Actions (`.github/workflows/voxelpack.yml`); the jar lands in `dist/`.
