# Discord Market Simulation Engine

A trivially simple, event-driven virtual economy and stock market simulation bot for Discord, written in Java using JDA. It features real-time price physics, dynamic PNG chart generation, and a hot-reloadable configuration system.

## Features

* **Real-Time Simulation Engine:** Assets tick continuously based on configured volatility, trend lines, micro-noise, and mean-reversion ranges.
* **Event-Driven Economics:** Supports global macro events and local stock-specific news that dynamically impact asset prices and durations.
* **Dynamic Charting:** Generates real-time, Discord-native PNG graphs for asset price history and user portfolio performance using `Graphics2D`.
* **Hot-Reloading:** Modify stock behaviors, IPO new assets, or adjust simulation parameters in `markets.yml` without restarting the bot.
* **Segmented Market Indices:** Tracks the health of the traditional economy separately from volatile sectors like Crypto and Commodities to prevent index inflation.
* **SQLite Persistence:** Lightweight, embedded database for tracking user portfolios, liquid cash, and historical price points.

---

## Configuration (`config.yml`)

A valid config.yml file (which the bot requires to run) will look something like this:
```yaml
token: "DISCORD BOT TOKEN"
owner: "BOT OWNER'S ID"
developmentServer: "DEVELOPMENT SERVER'S ID" # Used only for command definition deployment to development environment

makerRole: "MAKER ROLE'S ID" # Used in the 'maker' command to create prediction markets
newsChannel: "NEWS CHANNEL'S ID" # Used for prediction market resolution announcements

database: "jdbc:sqlite:economy.db"

marketSettings:
  meanReversionStrength: 0.5
  microNoiseFactor: 0.1
  eventDecayDivisor: 3.0
  globalEventFrequency: 2
```

## Configuration (`markets.yml`)

Assets are defined and modified in `markets.yml`. The engine will parse this file on startup or via the `/marketconfig reload` command. 

```yaml
RCMP:
  name: "Royal Canadian Mounted Police"
  sector: "GOVT"
  color: [227, 24, 55]
  initialPrice: 18.73
  volatility: 0.02
  trend: 0.001
  minPrice: 2.25
  maxPrice: 1867.00
  avgVolume: 100000
  volumeVariability: 0.85
  meanReversionRange: 8.5
  microNoise: 0.01
  eventMultiplier: 3.5
```
