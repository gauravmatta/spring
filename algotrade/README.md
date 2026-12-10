# Index Option Screener

Recommends buyable **Nifty / Bank Nifty / Sensex** options with entry, max-buy, stop-loss and target.

- `backend/`  Spring Boot 3.5 (Java 21), Postgres + Flyway, REST under `/api`
- `frontend/` React 19 + Vite, proxies `/api` to the backend

## Run

```bash
# Postgres: database "algotrade", user/password postgres/postgres (override with DB_URL, DB_USER, DB_PASSWORD)
cd backend  && mvn spring-boot:run          # http://localhost:8090  (SERVER_PORT to change)
cd frontend && npm install && npm run dev   # http://localhost:5173  (VITE_API_TARGET to change backend)
```

## Rules a contract must pass (all thresholds in `application.properties`, prefix `screener.`)

| Requirement | Implementation |
|---|---|
| Index trend agrees | Close vs EMA21, EMA9 > EMA21, EMA21 rising, close vs session VWAP. Bullish -> only CE, bearish -> only PE |
| Breakout confirmed | Closed candle beyond prior 20-candle high/low by > 0.1 ATR, body >= 50% of range, volume >= 1.2x average, still holding on the latest closed candle, within last 2 candles |
| Not chasing | Index <= 1.0 ATR beyond the level, RSI <= 75 (>= 25 for puts), option premium <= 1.5 premium-ATR above its own breakout level; `Do not pay above` price shown |
| Last tick fresh (modeled: index tick age) | `now - lastTickTime <= 2 x timeframe` (`screener.max-stale-candles`) |
| Liquid & cheap (volume/OI/spread: simulated feed only) | premium >= 20, volume >= 50k, OI >= 100k, spread <= 2%, capital/lot <= 50,000, delta 0.30-0.70 |
| Risk / reward | Stop = index breakout level minus 0.5 ATR, target = spot + 2 ATR, both repriced via Black-Scholes at the contract's own IV; SL clamped to 12-35% of premium; reward:risk >= 1.5 |

Timeframes 1/3/5/15 min are selectable in the UI. Every non-signal shows why (trend, no breakout, chasing,
or per-reason contract rejection counts). Signals are stored once (de-duplicated by contract + timeframe + breakout candle).

## Data source - important

`screener.market-data` (env `MARKET_DATA`) selects the provider:

- **`yahoo` (default)** - `YahooMarketDataProvider`: live 1-minute candles for `^NSEI`, `^NSEBANK`, `^BSESN` and `^INDIAVIX`
  from Yahoo's public chart endpoint (Yahoo has no official Java SDK; may be delayed ~15 min for some indices).
  **Yahoo has no NSE/BSE option quotes**, so option premiums are **modeled**: Black-Scholes on the live index with
  IV = India VIX (x1.15 for Bank Nifty, configurable). Consequences, shown in the UI with a MODELED badge:
  - bid/ask, volume and open interest do not exist -> spread / volume / OI checks cannot be applied
  - "last tick age" is the age of the index's last trade, not of the option
  - Yahoo index volume is always 0 -> the volume-confirmation of the breakout and VWAP weighting are skipped
  - premiums are estimates; real premiums differ with skew, event IV and supply/demand - always verify in your broker
  - the market is treated as open Mon-Fri 09:15-15:30 IST only; exchange holidays are not known, and expiry holiday shifts are not modelled
- **`simulated`** - fully synthetic data for demos/tests.
- **`flattrade`** - real exchange data through the [Flattrade Pi API](https://pi.flattrade.in/docs); see below.

If Yahoo errors or rate-limits, the affected index shows IDLE with the reason instead of failing.
In `yahoo`/`simulated` mode Bank Nifty is assumed to have monthly expiries only (last Tuesday), Nifty weekly Tuesday,
Sensex weekly Thursday, with lot sizes from `Underlying.java` - verify those. In `flattrade` mode expiries, strikes and lot
sizes come from Flattrade's scrip master instead (lot size is per contract, e.g. Sensex is 20 for Dec-2026 but 25 from Jan-2027).

## Switching to Flattrade

```bash
export MARKET_DATA=flattrade            # or set screener.market-data=flattrade in application.properties
export FLATTRADE_API_KEY=...            # from wall.flattrade.in -> Pi -> Create new API key
export FLATTRADE_API_SECRET=...
export FLATTRADE_USER_ID=FZ00000        # optional, taken from the login response otherwise
cd backend && mvn spring-boot:run
```

1. Register `http://localhost:8090/api/flattrade/callback` as the **redirect URL** of your API key (adjust host/port if different).
2. Flattrade only issues tokens to the **static IP registered for the API key**, so run the backend from that IP.
3. Each trading day, open the UI: a banner shows a **log in to Flattrade** link (or `GET /api/flattrade/status` -> `loginUrl`).
   After you sign in, Flattrade redirects to the callback, the one-time `request_code` is exchanged for a session token
   (`api_secret = sha256(api_key + request_code + api_secret)`), and scans start returning real quotes.
   The token is kept in memory only and expires daily. Alternatively export today's token as `FLATTRADE_TOKEN`.
4. Without a valid session every index shows IDLE with "Flattrade session missing / expired".

What the provider uses: `GetIndexList` (index tokens), `TPSeries` (1-minute index and option candles), `GetQuotes`
(LTP, best bid/ask, volume, last-trade time/date) and the public scrip master CSVs. Rate limited to
`flattrade.max-requests-per-second` (default 5; a scan is ~14 `GetQuotes` calls per index, cached 2 s).
Tuning: `flattrade.strikes-each-side`, `flattrade.index-tokens.SENSEX=<token>` if the BSE index name lookup fails.

Caveats - please read:
- **Written from the public API docs and tested against fixtures in the documented response shapes, not against a live
  Flattrade session** (no credentials were available). Expect to adjust field names/edge cases on first live run.
- Open interest is not in the documented `GetQuotes` response, so it is treated as unknown: the OI filter is skipped
  for those contracts and the UI shows "n/a". Liquidity is judged by volume and bid/ask spread only.
- The doc lists only the NSE index names; the BSE `GetIndexList` name for Sensex is matched against a few aliases
  ("SENSEX", "BSE SENSEX", ...). If none match, the error lists what Flattrade returned - then set `flattrade.index-tokens.SENSEX`.
- Index volume from `TPSeries` is used for the breakout volume check only when non-zero.
- Exchange holidays are not known; the portal treats Mon-Fri 09:15-15:30 IST as open.
Note `ScreenerServiceIntegrationTest` clears the `recommendation` table of the configured database.
