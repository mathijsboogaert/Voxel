# LagWatch

Paper 26.3 plugin for Voxel. Watches tick time, lowers the view distance step by step under load,
and explains lag to players.

- **View distance steps**: `view-distance.steps` (32/24/16), with a ceiling per world in
  `view-distance.world-max` (the Nether stays at 16).
- **Warning**: everyone gets a chat line `warning-seconds` before the view distance changes, both ways.
- **Lag check**: a player who mentions lag in chat gets a colored check. The server part goes to everyone
  (at most once per minute), the player's own side only to them. `/lag` gives the whole check privately.
- **Logs**: `plugins/LagWatch/logs/samples-YYYY-MM-DD.csv` (every 10 s) and `events.csv`.

Built by GitHub Actions (`.github/workflows/lagwatch.yml`); the jar lands in `dist/`.
Rebuilt from scratch as 0.3.0: the 0.2.0 source was lost, config keys and log columns stay the same.
