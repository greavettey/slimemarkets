package gg.axel.market;

import gg.axel.util.Config;
import gg.axel.database.DatabaseManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.yaml.snakeyaml.Yaml;

import java.awt.*;
import java.io.FileInputStream;
import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Helper class to make it easier to create markets.
 *
 * Supplies base market configs for different stock sectors as well as random market events.
 * Integrates with SQLite for persistent market state.
 *
 * @author Axel Greavette 
 * @version 04-3-2026
 */
public class MarketManager {
	private static final Random RANDOM = new Random();

	SimulationConfig simulationConfig;
	private final Map<String, SimulationEngine> markets = new ConcurrentHashMap<>();
	private final Map<String, MarketConfig> configs = new ConcurrentHashMap<>();

	private final Map<String, String> marketNames = new HashMap<>();
	private final Map<String, java.awt.Color> marketColors = new HashMap<>(); // NEW!
	private final Map<String, String> companyNames = new HashMap<>();
	private final SimulationEngine indexEngine;

	private final DatabaseManager db;
	private final Config.MarketSettings settings;

	private static final Logger log = LoggerFactory.getLogger(MarketManager.class);

	private static final String ANSI_RESET = "\u001B[0m";
	private static final String ANSI_RED = "\u001B[31m";
	private static final String ANSI_GREEN = "\u001B[32m";
	private static final String ANSI_CYAN = "\u001B[36m";

	/**
	 * Instantiate a new market manager with a database connection.
	 */
	public MarketManager(DatabaseManager db, Config.MarketSettings settings) {
		this.settings = settings;
		this.db = db;

		LocalDate today = LocalDate.now();
		this.simulationConfig = new SimulationConfig(today, today.plusYears(1));

		this.indexEngine = new SimulationEngine(this.simulationConfig, new MarketConfig("INDEX", 0, 0, 0, 0, 0, 0, 0, 0, 0, 1.0), settings);

		System.out.println("Looking for YAML at: " + new java.io.File("markets.yml").getAbsolutePath());
		this.loadMarketsFromYaml("markets.yml");
	}

	/**
	 * Get the company name associated with a symbol.
	 * @param symbol Symbol to check
	 * @return String representation of the company name behind the symbol
	 */
	public String getCompanyName(String symbol) {
		// Returns the full name, or just defaults to the symbol if a name wasn't set
		return companyNames.getOrDefault(symbol, symbol);
	}

	/**
	 * Add a new stock to the simulation, manually creating the market config.
	 * Loads persistent state from the database if it exists.
	 * @param symbol String stock symbol to represent.
	 * @param config MarketConfig representing this stock.
	 */
	private void addStock(String symbol, String companyName, StockSector sector, MarketConfig config, Color color) {
		SimulationEngine engine = new SimulationEngine(this.simulationConfig, config, this.settings);

		// DB INTEGRATION: Restore state if the bot restarted!
		double savedPrice = db.getSavedMarketPrice(symbol);
		if (savedPrice > 0.0) {
			engine.loadSavedPrice(savedPrice);
		}

		marketNames.put(symbol, sector.name());
		markets.put(symbol, engine);
		marketColors.put(symbol, color);
		companyNames.put(symbol, companyName);

	}

	/**
	 * Get the color associated with a symbol. This is usually the brand color.
	 * @param symbol Symbol to search for
	 * @return Color of that symbol
	 */
	public Color getStockColor(String symbol) {
		return marketColors.getOrDefault(symbol, new Color(88, 101, 242));
	}

	/**
	 * Gets the sector name for a specific symbol.
	 * @return Sector name as a string
	 */
	public String getSectorName(String symbol) {
		return marketNames.getOrDefault(symbol, "Unknown");
	}

	/**
	 * Helper method to return all markets as an iterable.
	 * @return String iterable representation of markets
	 */
	public Iterable<String> getMarketsAsIterable() {
		return this.marketNames.keySet();
	}

	/**
	 * Retrieves the past events/news specifically for one stock.
	 * @param symbol Symbol to retrieve for
	 * @param currentTime Current instant to search for
	 */
	public List<MarketEvent> getStockEvents(String symbol, Instant currentTime) {
		if (markets.containsKey(symbol)) {
			return markets.get(symbol).getPastEvents();
		}
		return new ArrayList<>();
	}

	/**
	 * Loads or hot-reloads market configurations from a YAML file.
	 * If a market already exists, it updates the simulation parameters
	 * without resetting the current active price.
	 *
	 * @param filePath file path to load markets from
	 * @return A list of ANSI-formatted strings detailing the exact changes made
	 */
	public List<String> loadMarketsFromYaml(String filePath) {
		Yaml yaml = new Yaml();
		List<String> diffLog = new ArrayList<>();

		try (InputStream in = new FileInputStream(filePath)) {
			Map<String, Map<String, Object>> yamlData = yaml.load(in);
			int loadedCount = 0;

			for (Map.Entry<String, Map<String, Object>> entry : yamlData.entrySet()) {
				String symbol = entry.getKey();
				Map<String, Object> data = entry.getValue();
				String name = data.get("name").toString();

				Color color;

				String sectorStr = (String) data.get("sector");
				StockSector sector;

				try {
					sector = StockSector.valueOf(sectorStr.toUpperCase());
				} catch (IllegalArgumentException | NullPointerException e) {
					log.warn("Invalid or missing sector '{}' for {}. Defaulting to TECH.", sectorStr, symbol);
					sector = StockSector.TECH;
				}

				try {
					List<Integer> rgb = (List<Integer>) data.get("color");
					color = new Color(rgb.get(0), rgb.get(1), rgb.get(2));
				} catch (ClassCastException | NullPointerException e) {
					color = new Color(0, 0, 0);
					log.warn("Could not map color to valid RGB value for {}. Using default color.", symbol);
				}

				MarketConfig newConfig = new MarketConfig(
						symbol,
						((Number) data.get("initialPrice")).doubleValue(),
						((Number) data.get("volatility")).doubleValue(),
						((Number) data.get("trend")).doubleValue(),
						((Number) data.get("minPrice")).doubleValue(),
						((Number) data.get("maxPrice")).doubleValue(),
						((Number) data.get("avgVolume")).longValue(),
						((Number) data.get("volumeVariability")).doubleValue(),
						((Number) data.get("meanReversionRange")).doubleValue(),
						((Number) data.get("microNoise")).doubleValue(),
						((Number) data.get("eventMultiplier")).doubleValue()
				);

				if (this.hasStock(symbol)) {
					MarketConfig oldConfig = this.configs.get(symbol);

					// Check for numerical diffs
					checkDiff(diffLog, symbol, "volatility", oldConfig.volatility(), newConfig.volatility());
					checkDiff(diffLog, symbol, "trend", oldConfig.trend(), newConfig.trend());
					checkDiff(diffLog, symbol, "minPrice", oldConfig.minPrice(), newConfig.minPrice());
					checkDiff(diffLog, symbol, "maxPrice", oldConfig.maxPrice(), newConfig.maxPrice());
					checkDiff(diffLog, symbol, "volumeVar", oldConfig.volumeVariability(), newConfig.volumeVariability());
					checkDiff(diffLog, symbol, "meanReversion", oldConfig.meanReversionRange(), newConfig.meanReversionRange());
					checkDiff(diffLog, symbol, "microNoise", oldConfig.microNoise(), newConfig.microNoise());
					checkDiff(diffLog, symbol, "eventMult", oldConfig.eventMultiplier(), newConfig.eventMultiplier());

					// Handle avgVolume separately since it's a long
					if (oldConfig.avgVolume() != newConfig.avgVolume()) {
						diffLog.add(String.format("%s%s.avgVolume%s: %s%d%s ➔ %s%d%s",
								ANSI_CYAN, symbol, ANSI_RESET,
								ANSI_RED, oldConfig.avgVolume(), ANSI_RESET,
								ANSI_GREEN, newConfig.avgVolume(), ANSI_RESET));
					}

					this.configs.put(symbol, newConfig);
					log.info("Hot-reloaded config for existing market: {}", symbol);
				} else {
					this.configs.put(symbol, newConfig);
					this.addStock(symbol, name, sector, newConfig, color);
					diffLog.add(String.format("%s[NEW] %s:%s Added to the market exchange.", ANSI_GREEN, symbol, ANSI_RESET));
					log.info("Initialized brand new market: {}", symbol);
				}
				loadedCount++;
			}

			log.info("Successfully loaded {} markets from {}.", loadedCount, filePath);

		} catch (Exception e) {
			log.error("CRITICAL ERROR: Failed to parse markets.yml. Engine retaining previous configuration.", e);
			diffLog.add(ANSI_RED + "CRITICAL ERROR: Failed to parse markets.yml. Check console logs." + ANSI_RESET);
		}

		return diffLog;
	}

	/**
	 * Retrieves the MarketConfig object for a specific symbol.
	 * @return Market config of symbol if it exists.
	 */
	public MarketConfig getConfig(String symbol) {
		return this.configs.get(symbol);
	}

	/**
	 * Retrieves a set of all currently loaded market symbols.
	 * @return Set of all symbols active in the simulation
	 */
	public Set<String> getAllSymbols() {
		return this.configs.keySet();
	}

	/**
	 * Gets the price of a stock N ticks ago.
	 * @param symbol Symbol to retrieve
	 * @param ticksAgo Number of previous ticks to retrieve data from
	 * @return the price N ticks ago
	 */
	public double getPriceTicksAgo(String symbol, int ticksAgo) {
		if (!markets.containsKey(symbol)) return 0.0;
		List<PricePoint> history = markets.get(symbol).getHistory();
		int index = history.size() - 1 - ticksAgo;
		return (index >= 0) ? history.get(index).close() : history.getFirst().close();
	}

	/**
	 * Calculates the aggregate "Market Index" history by summing all stock prices
	 * at each point in time.
	 */
	public List<Double> getMarketIndexHistory(int maxPoints) {
		// Find the shortest history length among all stocks to keep them aligned
		int minHistory = 2000;
		for (SimulationEngine engine : markets.values()) {
			minHistory = Math.min(minHistory, engine.getHistory().size());
		}

		int pointsToProcess = Math.min(minHistory, maxPoints);
		List<Double> indexHistory = new ArrayList<>();

		// Iterate through time indices (from oldest to newest)
		for (int i = 0; i < pointsToProcess; i++) {
			double totalValueAtTick = 0;
			for (Map.Entry<String, SimulationEngine> entry : markets.entrySet()) {
				if (entry.getKey().startsWith("_")) continue; // Skip commodities

				// Get the point at the current 'i' relative to the end of the list
				List<PricePoint> history = entry.getValue().getHistory();
				int historyIndex = history.size() - pointsToProcess + i;
				totalValueAtTick += history.get(historyIndex).close();
			}
			indexHistory.add(totalValueAtTick);
		}
		return indexHistory;
	}

	/**
	 * Retrieve the price history for a specific stock.
	 * @param symbol Symbol to retrieve
	 */
	public List<PricePoint> getHistory(String symbol) {
		if (markets.containsKey(symbol)) {
			return markets.get(symbol).getHistory();
		}
		return new ArrayList<>();
	}

	/**
	 * Collects all unique events across all stocks within the current session.
	 * @param startTime Instant at which to collect events from
	 * @return List of market events occurring in from start time to infinity.
	 */
	public List<MarketEvent> getGlobalEvents(Instant startTime) {
		Set<MarketEvent> globalEvents = new HashSet<>();

		for (SimulationEngine engine : markets.values()) {
			for (MarketEvent event : engine.getPastEvents()) {
				// Only include if it falls within chart's time window
				if (event.timestamp().isAfter(startTime) || event.timestamp().equals(startTime)) {
					globalEvents.add(event);
				}
			}
		}

		List<MarketEvent> sortedEvents = new ArrayList<>(globalEvents);
		Collections.sort(sortedEvents);
		return sortedEvents;
	}

	/**
	 * Simulate all markets forward by one tick and save the new states to the database.
	 * @param currentGameTime The current game time.
	 */
	public void tickAllMarkets(Instant currentGameTime) {
		double aggregatePrice = 0;
		int traditionalAssetCount = 0;

		MarketEvent globalEvent = (RANDOM.nextInt(1000) == 0) ? generateGlobalMacroEvent(currentGameTime) : null;

		for (Map.Entry<String, SimulationEngine> entry : markets.entrySet()) {
			String symbol = entry.getKey();
			SimulationEngine engine = entry.getValue();

			if (globalEvent != null) {
				engine.addEvent(globalEvent);
			}

			if (RANDOM.nextInt(300) == 0) {
				GenericEvent generic = GenericEventBuilder.randomEvent();

				MarketEvent localEvent = new MarketEvent(
						currentGameTime,
						generic.type(),
						(RANDOM.nextDouble() * 2) - 1, // Random magnitude between -1.0 and 1.0
						(RANDOM.nextInt(5) + 1) * 60,  // Random duration (1-5 hours)
						"[" + symbol + "] " + generic.description() // Prefix for clarity
				);

				engine.addEvent(localEvent);
				engine.sortEvents();
			}

			engine.tick(currentGameTime);

			if (engine.getCurrentPrice() <= 0.50) {
				this.bailoutCompany(symbol, currentGameTime);
			}

			db.saveMarketPrice(symbol, engine.getCurrentPrice());

			if (!symbol.startsWith("_") && this.getSector(symbol) != gg.axel.market.StockSector.CRYPTO) {
				aggregatePrice += engine.getCurrentPrice();
				traditionalAssetCount++;
			}
		}

		// Multiply by 50 so a raw average of ~200 becomes a slick 10,000 point index
		double INDEX_MULTIPLIER = 50.0;

		double indexValue = traditionalAssetCount > 0 ? (aggregatePrice / traditionalAssetCount) * INDEX_MULTIPLIER : 0;

		indexEngine.recordExternalPrice(currentGameTime, indexValue);

		if (globalEvent != null) {
			indexEngine.addEvent(globalEvent);
		}
	}

	/**
	 * Returns the sector of a specific symbol. Helper method.
	 * @param symbol Symbol to search for
	 * @return ENUM StockSector of target symbol
	 */
	private StockSector getSector(String symbol) {
		return StockSector.valueOf(marketNames.get(symbol));
	}

	/**
	 * Helper to get the recorded index history.
	 */
	public List<PricePoint> getIndexHistory() {
		return indexEngine.getHistory();
	}

	/**
	 * Get the current price of a stock on the market
	 * @param symbol Symbol to check
	 * @return double current price
	 */
	public double getPrice(String symbol) {
		if (!markets.containsKey(symbol)) return 0.0;
		return markets.get(symbol).getCurrentPrice();
	}

	/**
	 * Get the volume of a symbol on the market
	 * @param symbol Symbol to check
	 * @return double value of the current volume
	 */
	public long get24HourVolume(String symbol) {
		if (markets.containsKey(symbol)) {
			// Assuming 1 tick = 5 game minutes. 24 hours = 288 ticks.
			return markets.get(symbol).getRecentVolume(288);
		}
		return 0;
	}

	/**
	 * Check if a given symbol is a valid stock.
	 * @param symbol Symbol to check
	 * @return Boolean true if its valid, false otherwise
	 */
	public boolean hasStock(String symbol) {
		return markets.containsKey(symbol);
	}

	/**
	 * Aggregates the most recent headlines from all stocks and global macro events.
	 * @param limit Integer limit for list length
	 * @return List of events where length <= limit
	 */
	public List<MarketEvent> getRecentGlobalNews(int limit) {

		// 1. Get events from the Index (Macro news)
		Set<MarketEvent> uniqueEvents = new HashSet<>(indexEngine.getPastEvents());

		// 2. Get events from every individual stock (Local news)
		for (SimulationEngine engine : markets.values()) {
			uniqueEvents.addAll(engine.getPastEvents());
		}

		// 3. Sort by time (Newest first) and limit
		List<MarketEvent> sortedNews = new ArrayList<>(uniqueEvents);
		sortedNews.sort(Collections.reverseOrder());

		return sortedNews.stream().limit(limit).toList();
	}

	/**
	 * Trigger bailout event for specific stock, reset the price, and force a database save.
	 * @param symbol Stock to bailout.
	 * @param time Instant event occurs.
	 */
	public void bailoutCompany(String symbol, Instant time) {
		if (markets.containsKey(symbol)) {
			SimulationEngine engine = markets.get(symbol);

			// 1. Reset the price in the engine
			engine.bailout(time);

			// 2. LIQUIDATION PENALTY:
			// We notify the database to slash everyone's holdings for this ticker by 50%
			// This simulates the "Loss of Equity" during a bankruptcy restructuring.
			db.liquidateShares(symbol, 0.50);

			// 3. Log the event for the Inspect and Market graphs
			MarketEvent bailoutEvent = new MarketEvent(
					time,
					EventType.NEWS,
					0.0,
					0,
					"BANKRUPTCY: " + symbol + " equity liquidated. 50% share loss for holders."
			);

			engine.addEvent(bailoutEvent);
			indexEngine.addEvent(bailoutEvent);

			//System.out.println("[CRITICAL] " + symbol + " has flatlined. Initiating emergency IPO.");
		}
	}

	/**
	 * Generate a mew global market events. Global events affect all stocks over a long duration.
	 * @param time Instant at which the event occurs
	 * @return Global event that occurred.
	 */
	private MarketEvent generateGlobalMacroEvent(Instant time) {
		String[] headlines = {
				"Bank of Canada announces surprise interest rate hike!",
				"TSX halts trading briefly as global oil prices plummet.",
				"Statistics Canada reports record-breaking GDP growth!",
				"Federal budget revealed: Major infrastructure spending ahead.",
				"Global supply chain bottlenecks ease, boosting all sectors."
		};

		String headline = headlines[RANDOM.nextInt(headlines.length)];

		// Global events usually have lower magnitude but high duration (2-6 hours)
		double impact = (RANDOM.nextDouble() * 1.5) - 0.75;
		int duration = (RANDOM.nextInt(4) + 2) * 60;

		return new MarketEvent(time, EventType.NEWS, impact, duration, headline);
	}

	/**
	 * Helper method to check and compare differences in market configs.
	 * @param changes Changes made to configs
	 * @param symbol Symbol to check
	 * @param property Property to check
	 * @param oldVal Old value of property
	 * @param newVal New value of property
	 */
	private void checkDiff(List<String> changes, String symbol, String property, double oldVal, double newVal) {
		if (Math.abs(oldVal - newVal) > 0.00001) {
			changes.add(String.format("%s%s.%s%s: %s%s%s ➔ %s%s%s",
					ANSI_CYAN, symbol, property, ANSI_RESET,
					ANSI_RED, fmt(oldVal), ANSI_RESET,
					ANSI_GREEN, fmt(newVal), ANSI_RESET));
		}
	}

	/**
	 * Helper to cleanly format numbers for the diff output, dropping unnecessary decimals.
	 * @param d value to format
	 * @return string formatted value
	 */
	private String fmt(double d) {
		if (d == (long) d) return String.format("%d", (long) d);
		else return String.format("%s", d);
	}
}

/**
 * Defines a generic event record with a type and string. Makes my life easier AND ONLY USED IN THIS CLASS.
 * @param type EventType of the event.
 * @param description short string description of the event
 */
record GenericEvent(EventType type, String description) {}

/**
 * Helper class to get random generic events for use in the market. This was the best way to implement it because we don't have JavaScript's lovely all powerful objects.
 */
class GenericEventBuilder {
    private static final Random RANDOM = new Random();
    private static final GenericEvent[] MARKET_EVENTS = new GenericEvent[] {
            new GenericEvent(EventType.EARNINGS, "Quarterly earnings report"),
            new GenericEvent(EventType.NEWS, "Major company announcement"),
            new GenericEvent(EventType.ECONOMIC, "Economic indicator release"),
            new GenericEvent(EventType.TECHNICAL, "Technical breakout/breakdown"),
            new GenericEvent(EventType.NEWS, "CEO has been mauled by a bear"),
            new GenericEvent(EventType.NEWS, "CEO has been blessed by a bull"),
            new GenericEvent(EventType.NEWS, "CEO has been the target of a hit"),
            new GenericEvent(EventType.ECONOMIC, "Jennifer Lopez has died"),
            new GenericEvent(EventType.NEWS, "CEO apparently got \"eepy\", and went home to bed early"),
            new GenericEvent(EventType.NEWS, "Dr. Marshall has been elected Prime Minister of Canada."),

            // Additional events
            new GenericEvent(EventType.EARNINGS, "Company misses earnings expectations by 1 cent"),
            new GenericEvent(EventType.NEWS, "New product launch delayed due to supply chain issues"),
            new GenericEvent(EventType.ECONOMIC, "Interest rates unchanged by central bank"),
            new GenericEvent(EventType.TECHNICAL, "Golden cross detected on daily chart"),
            new GenericEvent(EventType.NEWS, "Boardroom coffee machine breaks down, panic ensues"),
            new GenericEvent(EventType.ECONOMIC, "Unexpected inflation spike reported"),
            new GenericEvent(EventType.TECHNICAL, "Flash crash triggers circuit breakers"),
            new GenericEvent(EventType.NEWS, "CEO claims to have spoken with extraterrestrials about market strategy"),
            new GenericEvent(EventType.ECONOMIC, "Global currency realignment announced"),
            new GenericEvent(EventType.NEWS, "Company's stock surges after viral meme"),
            new GenericEvent(EventType.TECHNICAL, "Algorithmic trading bot achieves sentience"),
            new GenericEvent(EventType.NEWS, "CEO teleports to annual meeting using unknown technology"),
            new GenericEvent(EventType.ECONOMIC, "Time travelers disrupt quarterly forecasts"),
            new GenericEvent(EventType.NEWS, "Company acquires rival in alternate dimension"),
            new GenericEvent(EventType.TECHNICAL, "Market enters quantum superposition, price is both up and down"),
            new GenericEvent(EventType.NEWS, "CEO replaced by AI clone, shareholders approve"),
            new GenericEvent(EventType.ECONOMIC, "Global economy pauses for intergalactic summit"),
            new GenericEvent(EventType.NEWS, "Company's headquarters levitate during press conference"),

            // More events
            new GenericEvent(EventType.EARNINGS, "Company beats earnings expectations by 10%"),
            new GenericEvent(EventType.NEWS, "CEO resigns unexpectedly"),
            new GenericEvent(EventType.ECONOMIC, "Unemployment rate drops to record low"),
            new GenericEvent(EventType.TECHNICAL, "Death cross detected on weekly chart"),
            new GenericEvent(EventType.NEWS, "Company merges with competitor"),
            new GenericEvent(EventType.ECONOMIC, "Government announces new stimulus package"),
            new GenericEvent(EventType.TECHNICAL, "Trading volume spikes to all-time high"),
            new GenericEvent(EventType.NEWS, "CEO wins Nobel Prize for Economics"),
            new GenericEvent(EventType.ECONOMIC, "Global recession officially declared"),
            new GenericEvent(EventType.NEWS, "Company launches eco-friendly initiative"),
            new GenericEvent(EventType.TECHNICAL, "Market volatility index reaches historic levels"),
            new GenericEvent(EventType.NEWS, "CEO found meditating on rooftop during trading hours"),
            new GenericEvent(EventType.ECONOMIC, "Cryptocurrency adopted as national currency"),
            new GenericEvent(EventType.NEWS, "Company's mascot elected to board of directors"),
            new GenericEvent(EventType.TECHNICAL, "All stocks simultaneously hit 52-week high"),
            new GenericEvent(EventType.NEWS, "CEO reveals company's secret plan to colonize Mars"),
            new GenericEvent(EventType.ECONOMIC, "Inflation rate turns negative for first time"),
            new GenericEvent(EventType.NEWS, "Company's annual report written entirely in emojis"),
            new GenericEvent(EventType.TECHNICAL, "Trading halted due to solar flare interference"),
            new GenericEvent(EventType.NEWS, "CEO spotted riding a unicorn to work"),
            new GenericEvent(EventType.ECONOMIC, "World governments agree to abolish taxes"),
            new GenericEvent(EventType.NEWS, "Company's stock splits into infinite shares"),
            new GenericEvent(EventType.TECHNICAL, "Market index replaced by random number generator"),
            new GenericEvent(EventType.NEWS, "CEO communicates exclusively via interpretive dance"),
            new GenericEvent(EventType.ECONOMIC, "Economy transitions to barter system overnight"),
            new GenericEvent(EventType.NEWS, "Company's logo changes color every minute"),
            new GenericEvent(EventType.TECHNICAL, "Trading algorithms begin composing poetry"),
            new GenericEvent(EventType.NEWS, "CEO announces partnership with parallel universe"),
            new GenericEvent(EventType.ECONOMIC, "Global debt forgiven by mysterious benefactor"),
            new GenericEvent(EventType.NEWS, "Company's headquarters disappear for 24 hours"),
            new GenericEvent(EventType.TECHNICAL, "Stock prices determined by weather patterns"),
            new GenericEvent(EventType.NEWS, "CEO hosts press conference from the moon"),
            new GenericEvent(EventType.ECONOMIC, "Market closed for planetary alignment ceremony"),
            new GenericEvent(EventType.NEWS, "Company's annual meeting held in virtual reality"),
            new GenericEvent(EventType.TECHNICAL, "Trading floor replaced by holographic projections"),
            new GenericEvent(EventType.NEWS, "CEO wins intergalactic chess tournament"),
            new GenericEvent(EventType.ECONOMIC, "Economy measured in units of happiness"),
            new GenericEvent(EventType.NEWS, "Company's stock traded on Mars exchange"),
            new GenericEvent(EventType.TECHNICAL, "Market data transmitted via telepathy"),
            new GenericEvent(EventType.NEWS, "CEO launches time travel division"),
            new GenericEvent(EventType.ECONOMIC, "Global trade conducted in dreams"),
            new GenericEvent(EventType.NEWS, "Company's products become self-aware"),
            new GenericEvent(EventType.TECHNICAL, "Stock ticker displays in ancient runes"),
            new GenericEvent(EventType.NEWS, "CEO addresses shareholders from alternate timeline"),
            new GenericEvent(EventType.ECONOMIC, "Economy powered by collective imagination"),
            new GenericEvent(EventType.NEWS, "Company's headquarters orbit the Earth"),
            new GenericEvent(EventType.TECHNICAL, "Trading algorithms develop sense of humor"),
            new GenericEvent(EventType.NEWS, "CEO negotiates merger with alien civilization"),
            new GenericEvent(EventType.ECONOMIC, "Global currency replaced by universal credits"),
            new GenericEvent(EventType.NEWS, "Company's stock price determined by dice roll"),
            new GenericEvent(EventType.TECHNICAL, "Market closes for quantum entanglement maintenance")
    };

    /**
     * Get a random event
     * @return a GenericEvent record containing the type of event and a short description.
     */
    static GenericEvent randomEvent() {
        return MARKET_EVENTS[RANDOM.nextInt(MARKET_EVENTS.length)];
    }
}

/**
 * This enum encodes standard stock sectors.
 */
enum StockSector {
    TECH,
    FINANCE,
    TRANSPORT,
    HEALTHCARE,
    PHARMACEUTICALS,
	ENERGY,
	COMMODITIES,
	CRYPTO
}
