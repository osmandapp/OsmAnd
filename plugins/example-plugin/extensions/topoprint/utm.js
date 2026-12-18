// UTM on WGS84 (Snyder / USGS series), Web Mercator helpers. Pure functions, no OsmAnd API.
const UTM = (() => {
  const a = 6378137, f = 1 / 298.257223563, k0 = 0.9996;
  const e2 = f * (2 - f), ep2 = e2 / (1 - e2);
  const rad = (d) => d * Math.PI / 180, deg = (r) => r * 180 / Math.PI;

  function zoneOf(lat, lon) {
    let z = Math.floor((lon + 180) / 6) + 1;
    if (lat >= 56 && lat < 64 && lon >= 3 && lon < 12) z = 32; // Norway
    return Math.min(60, Math.max(1, z));
  }
  function band(lat) {
    return 'CDEFGHJKLMNPQRSTUVWXX'[Math.max(0, Math.min(20, Math.floor((lat + 80) / 8)))];
  }
  function centralMeridian(zone) { return (zone - 1) * 6 - 180 + 3; }

  function forward(lat, lon, zone) {
    const phi = rad(lat), lam = rad(lon), lam0 = rad(centralMeridian(zone));
    const s = Math.sin(phi), c = Math.cos(phi), t = Math.tan(phi);
    const N = a / Math.sqrt(1 - e2 * s * s), T = t * t, C = ep2 * c * c, A = c * (lam - lam0);
    const M = a * ((1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 ** 3 / 256) * phi
      - (3 * e2 / 8 + 3 * e2 * e2 / 32 + 45 * e2 ** 3 / 1024) * Math.sin(2 * phi)
      + (15 * e2 * e2 / 256 + 45 * e2 ** 3 / 1024) * Math.sin(4 * phi)
      - (35 * e2 ** 3 / 3072) * Math.sin(6 * phi));
    const E = k0 * N * (A + (1 - T + C) * A ** 3 / 6 + (5 - 18 * T + T * T + 72 * C - 58 * ep2) * A ** 5 / 120) + 500000;
    let Nn = k0 * (M + N * t * (A * A / 2 + (5 - T + 9 * C + 4 * C * C) * A ** 4 / 24
      + (61 - 58 * T + T * T + 600 * C - 330 * ep2) * A ** 6 / 720));
    if (lat < 0) Nn += 10000000;
    return { E, N: Nn };
  }

  function inverse(E, Nn, zone, south) {
    const x = E - 500000, y = south ? Nn - 10000000 : Nn;
    const M = y / k0, mu = M / (a * (1 - e2 / 4 - 3 * e2 * e2 / 64 - 5 * e2 ** 3 / 256));
    const e1 = (1 - Math.sqrt(1 - e2)) / (1 + Math.sqrt(1 - e2));
    const p1 = mu + (3 * e1 / 2 - 27 * e1 ** 3 / 32) * Math.sin(2 * mu)
      + (21 * e1 * e1 / 16 - 55 * e1 ** 4 / 32) * Math.sin(4 * mu)
      + (151 * e1 ** 3 / 96) * Math.sin(6 * mu) + (1097 * e1 ** 4 / 512) * Math.sin(8 * mu);
    const s = Math.sin(p1), c = Math.cos(p1), t = Math.tan(p1);
    const N1 = a / Math.sqrt(1 - e2 * s * s), T1 = t * t, C1 = ep2 * c * c;
    const R1 = a * (1 - e2) / Math.pow(1 - e2 * s * s, 1.5), D = x / (N1 * k0);
    const lat = p1 - (N1 * t / R1) * (D * D / 2 - (5 + 3 * T1 + 10 * C1 - 4 * C1 * C1 - 9 * ep2) * D ** 4 / 24
      + (61 + 90 * T1 + 298 * C1 + 45 * T1 * T1 - 252 * ep2 - 3 * C1 * C1) * D ** 6 / 720);
    const lon = rad(centralMeridian(zone)) + (D - (1 + 2 * T1 + C1) * D ** 3 / 6
      + (5 - 2 * C1 + 28 * T1 - 3 * C1 * C1 + 8 * ep2 + 24 * T1 * T1) * D ** 5 / 120) / c;
    return { lat: deg(lat), lon: deg(lon) };
  }

  // Grid convergence: angle from true north to grid north, degrees (east positive).
  function convergence(lat, lon, zone) {
    return deg(Math.atan(Math.tan(rad(lon - centralMeridian(zone))) * Math.sin(rad(lat))));
  }

  // Web Mercator metres
  const R = 6378137;
  const merc = (lat, lon) => ({ x: R * rad(lon), y: R * Math.log(Math.tan(Math.PI / 4 + rad(lat) / 2)) });
  const unmerc = (x, y) => ({ lat: deg(2 * Math.atan(Math.exp(y / R)) - Math.PI / 2), lon: deg(x / R) });

  return { zoneOf, band, forward, inverse, convergence, merc, unmerc, centralMeridian };
})();
