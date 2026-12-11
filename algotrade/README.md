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
| Market open | Mon-Fri 09:15-15:30 IST and not within the last 15 min (`screener.no-entry-last-minutes`); otherwise the index shows IDLE with the reason and no picks |
| Index trend agrees | Close vs EMA21, EMA9 > EMA21, EMA21 rising, close vs session VWAP. Bullish -> only CE, bearish -> only PE |
| Breakout confirmed | Closed candle beyond prior 12-candle high/low by > 0.05 ATR, body >= 40% of range, volume >= 1.2x average, still holding on the latest closed candle, within last 3 candles (selectable 1-3 in the UI) |
| Not chasing | Index <= 1.5 ATR and <= 75% of the consolidation height beyond the level, RSI <= 80 (>= 20 for puts), option premium <= 2.5 premium-ATR above its own breakout level; `Do not pay above` price shown |
| Last tick fresh (modeled: index tick age) | `now - lastTickTime <= 2 x timeframe` (`screener.max-stale-candles`) |
| Liquid & cheap (volume/OI/spread: not available from Yahoo, skipped) | premium >= 20, volume >= 50k, OI >= 100k, spread (ask-bid)/ask <= 3%, capital/lot <= 50,000, delta 0.30-0.70 |
| Risk / reward | Stop = the broken index level, target = level + consolidation height (ATR fallback if height is 0), both repriced via Black-Scholes at the contract's own IV; SL clamped to 12-35% of premium; reward:risk >= 1.5 |

Timeframes 1/3/5/15 min are selectable in the UI. Every non-signal shows why (trend, no breakout, chasing,
or per-reason contract rejection counts). Signals are stored once (de-duplicated by contract + timeframe + breakout candle).

## Data source - important

Live 1-minute candles for `^NSEI`, `^NSEBANK`, `^BSESN` and `^INDIAVIX` come from Yahoo's public chart endpoint
(Yahoo has no official Java SDK; may be delayed ~15 min for some indices).
**Yahoo has no NSE/BSE option quotes**, so option premiums are **modeled**: Black-Scholes on the live index with
IV = India VIX (x1.15 for Bank Nifty, configurable). Consequences, shown in the UI with a MODELED badge:
- bid/ask, volume and open interest do not exist -> spread / volume / OI checks cannot be applied
- "last tick age" is the age of the index's last trade, not of the option
- Yahoo index volume is always 0 -> the volume-confirmation of the breakout and VWAP weighting are skipped
- premiums are estimates; real premiums differ with skew, event IV and supply/demand - always verify in your broker
- the market is treated as open Mon-Fri 09:15-15:30 IST only; exchange holidays are not known, and expiry holiday shifts are not modelled

If Yahoo errors or rate-limits, the affected index shows IDLE with the reason instead of failing.
Bank Nifty is assumed to have monthly expiries only (last Tuesday), Nifty weekly Tuesday,
Sensex weekly Thursday, with lot sizes from `Underlying.java` - verify those.

Note `ScreenerServiceIntegrationTest` clears the `recommendation` table of the configured database.
