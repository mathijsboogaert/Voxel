// The full map page: pan and zoom, spawn and zoom buttons, a position readout, a world switch
// (Overworld or The End) and search across borders, shops, markers and players.
// Deep links: ?find=Name, ?x=..&z=..&zoom=.., and ?dim=end for The End.
import {
  createWorldMap,
  DIMENSIONS,
  dimensionOf,
  wireMapButtons,
  worldToLatLng,
  latLngToWorld,
  DETAIL_ZOOM,
  DEFAULT_ZOOM,
} from './map-core.js?v=8952ad5f';
import { el, byId, faceEl, playerHref, findOnMapHref, colorDot, getJSON } from './ui.js?v=4d932c1e';
import { loadItems, findShops, matchItems, shopIconEl } from './shops-core.js?v=6be4719b';
import { mapSearch } from './map-search.js?v=d6d0b003';

const params = new URLSearchParams(location.search);
const dimension = dimensionOf(params.get('dim'));
const inOverworld = DIMENSIONS[dimension].places;
const center =
  params.has('x') && params.has('z')
    ? { x: Number(params.get('x')), z: Number(params.get('z')) }
    : DIMENSIONS[dimension].home;
byId('map').classList.add(`map--${dimension}`);
document.body.classList.add(`world--${dimension}`);
const { map, tiles, borders, shops, markers } = await createWorldMap(byId('map'), {
  center,
  zoom: Number(params.get('zoom')) || DEFAULT_ZOOM,
  dimension,
});
wireMapButtons(map, DIMENSIONS[dimension].home);
const mapFailed = !tiles;

/* ---- World switch ------------------------------------------------------------------- */

// Switching reloads the page with ?dim=, so every link to a world is a plain address.
const worldSelect = byId('world-select');
worldSelect.value = dimension;
worldSelect.addEventListener('change', () => {
  const next = new URL(location.href);
  next.search = '';
  if (worldSelect.value !== 'overworld') next.searchParams.set('dim', worldSelect.value);
  location.href = next.href;
});
byId('btn-spawn').setAttribute('aria-label', inOverworld ? 'Back to spawn' : 'Back to the main island');

/* ---- Position readout ------------------------------------------------------------- */

// The position under the cursor on a desktop, or of the centre of the map on a phone.
const info = byId('mapinfo');
const coord = (n) => String(Math.round(n)).replace('-', '−');
const showInfo = ({ x, z }) =>
  (info.textContent = mapFailed
    ? inOverworld
      ? "The map couldn't load. Try again in a moment."
      : "The End hasn't been drawn yet. It's redrawn once a week."
    : `X ${coord(x)}, Z ${coord(z)}`);
const showCenter = () => showInfo(latLngToWorld(map.getCenter()));
let hoverFrame = 0;
map.on('mousemove', (e) => {
  if (hoverFrame) return;
  hoverFrame = requestAnimationFrame(() => {
    hoverFrame = 0;
    showInfo(latLngToWorld(e.latlng));
  });
});
map.on('moveend zoomend mouseout', showCenter);
showCenter();

// When the tiles were last drawn, as a tag beside the position: "09/11 10:56" in Dutch time.
const updated = byId('map-updated');
const generated = tiles?.manifest.generated;
if (generated) {
  const part = Object.fromEntries(
    new Intl.DateTimeFormat('en-GB', {
      day: '2-digit',
      month: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
      hourCycle: 'h23',
      timeZone: 'Europe/Amsterdam',
    })
      .formatToParts(new Date(generated))
      .map((p) => [p.type, p.value]),
  );
  updated.textContent = `${part.day}/${part.month} ${part.hour}:${part.minute}`;
  updated.title = 'Map last updated';
  updated.hidden = false;
}

/* ---- Search ------------------------------------------------------------------------- */

let roster = [];
let items = null;
// In the End nothing is drawn, so the places come straight from their files and open on the Overworld map.
let places = { borders, shops, markers };

/** Borders, markers and players by name. */
const byName = () => [
  ...places.borders.filter((b) => b.label).map((b) => ({ type: 'border', label: b.label, ref: b })),
  ...places.markers.map((m) => ({ type: 'marker', label: m.label, ref: m })),
  ...roster.map((p) => ({ type: 'player', label: p.name, ref: p })),
];

/** A shop whose name matches comes first, then borders and players by name, then shops by what they sell. */
function search(q) {
  const named = (r) => r.label.toLowerCase().includes(q);
  const shopHits = findShops(
    items,
    places.shops.filter((s) => s.label),
    q,
  ).map((h) => ({
    type: 'shop',
    label: h.shop.label,
    ref: h.shop,
    sub: h.reason,
  }));
  const results = [
    ...shopHits.filter(named),
    ...byName().filter(named),
    ...shopHits.filter((r) => !named(r)),
  ];
  if (results.length) return results.slice(0, 8);
  const item = matchItems(items, q, 1)[0];
  return el('li', { class: 'msearch__empty' }, item ? `No shop sells ${item.name} yet` : 'No matches');
}

function row(r) {
  if (r.type === 'border') return [colorDot(r.ref.color), r.label, 'Border'];
  if (r.type === 'shop') return [shopIconEl(r.ref), r.label, r.sub || 'Shop'];
  if (r.type === 'marker') return [colorDot('#38d9a9'), r.label, 'Marker'];
  return [faceEl(r.label, 'sm'), r.label, 'Player'];
}

function choose(r) {
  if (r.type === 'player') {
    location.href = playerHref(r.label);
  } else if (!inOverworld) {
    location.href = findOnMapHref(r.label);
  } else if (r.type === 'marker') {
    map.setView(worldToLatLng(r.ref.x, r.ref.z), DETAIL_ZOOM - 1);
  } else if (r.type === 'border') {
    map.fitBounds(r.ref.layer.getBounds(), { maxZoom: DETAIL_ZOOM, padding: [60, 60] });
  } else {
    if (r.ref.bounds) map.fitBounds(r.ref.bounds, { maxZoom: DETAIL_ZOOM, padding: [60, 60] });
    else map.setView(worldToLatLng(r.ref.x, r.ref.z), DETAIL_ZOOM);
    map.once('moveend', () => r.ref.open());
  }
}

// The item list and the roster are only needed once someone searches, so they load when the search first opens.
let searchData = null;
const loadSearchData = () =>
  (searchData ||= Promise.all([
    loadItems(),
    getJSON('data/players.json', []),
    inOverworld
      ? places
      : Promise.all(['borders.json', 'shops.json', 'markers.json'].map((f) => getJSON(f, []))).then(
          ([b, s, m]) => ({ borders: b, shops: s, markers: m }),
        ),
  ]).then(([db, list, found]) => {
    items = db;
    roster = list;
    places = found;
    searchBox.render();
  }));
const searchBox = mapSearch({ search, row, choose, onOpen: loadSearchData });

/* ---- Deep link: ?find=Name ------------------------------------------------------------ */

const find = (params.get('find') || '').toLowerCase();
if (find && inOverworld) {
  const named = [
    ...shops.filter((s) => s.label).map((s) => ({ type: 'shop', label: s.label, ref: s })),
    ...borders.filter((b) => b.label).map((b) => ({ type: 'border', label: b.label, ref: b })),
    ...markers.map((m) => ({ type: 'marker', label: m.label, ref: m })),
  ];
  const hit =
    named.find((r) => r.label.toLowerCase() === find) ||
    named.find((r) => r.label.toLowerCase().includes(find));
  if (hit) choose(hit);
}
