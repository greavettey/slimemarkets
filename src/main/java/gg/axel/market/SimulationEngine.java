package gg.axel.market;

import gg.axel.util.Config;

import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * This class implements the core simulation logic for the stock simulation added to the newest version of "World of Zuul"
 *
 * @author Axel Greavette 
 * @version 04-06-2026
 */
public class SimulationEngine {
    private final SimulationConfig simConfig;
    private final MarketConfig marketConfig;
	private final List<PricePoint> priceHistory = new LinkedList<>();
	private final ArrayList<MarketEvent> events = new ArrayList<>();
    private double currentPrice;
	private double volume;
	private final Config.MarketSettings settings;

    private Random RANDOM = new Random();

    /**
     * Create a new SimulationEngine instance. This simulation monitors a specific stock symbol and is continuously ticked by the game.
     * @param simConfig Config controlling the behaviour of the overall simulation.
     * @param marketConfig Config controlling the statistical behaviour of the stock.
     */
	public SimulationEngine(SimulationConfig simConfig, MarketConfig marketConfig, Config.MarketSettings settings) {
		Objects.requireNonNull(simConfig);
		Objects.requireNonNull(marketConfig);
		Objects.requireNonNull(settings);

		this.simConfig = simConfig;
		this.marketConfig = marketConfig;
		this.settings = settings;
	}

    /**
     * Calculate price movement based on a given Instant
     *
     * @param currentTimestamp Instant to calculate for
     * @return calculated price movement.
     */
    private double calculatePriceMovement(Instant currentTimestamp) {
        double volatilityMove = RANDOM.nextGaussian(0, this.marketConfig.volatility());
        double trendMove = this.marketConfig.trend();

        // should prevent prices from going too nuts
        double meanReversionStrength = 0.5;
        double meanPrice = this.marketConfig.initialPrice();

        // Only apply mean reversion if the stock is doing well, otherwise let it fall!
		double meanReversionMove = 0.0;
		if (this.currentPrice > meanPrice) {
			meanReversionMove = -this.settings.getMeanReversionStrength() * (this.currentPrice - meanPrice) / meanPrice;
		}
		this.events.removeIf(event -> {
			long diffMinutes = ChronoUnit.MINUTES.between(event.timestamp(), currentTimestamp);
			return diffMinutes > (event.duration() * 3);
		});

        double eventImpact = this.calculateEventImpact(currentTimestamp);

        // random movement
		double microNoise = RANDOM.nextGaussian(0, this.marketConfig.volatility() * this.settings.getMicroNoiseFactor());
        double totalMove = volatilityMove + trendMove + meanReversionMove + eventImpact + microNoise; // yes this local is redundant i left it for debugging

        return totalMove;
    }

	/**
	 * Inject a saved price from the database when loading the stateful market.
	 *
	 * @param savedPrice Saved price of the simulation.
	 */
	public void loadSavedPrice(double savedPrice) {
		this.currentPrice = savedPrice;
	}

	/**
	 * Retrieves the session's price history for trendlines and variance calculations.
	 */
	public List<PricePoint> getHistory() {
		return this.priceHistory;
	}

	/**
	 * Calculates the total trading volume over the most recent ticks.
	 * @param tickCount The number of historical ticks to sum up (e.g., 288 for 24 in-game hours if 1 tick = 5 mins)
	 * @return The cumulative volume.
	 */
	public long getRecentVolume(int tickCount) {
		if (priceHistory.isEmpty()) return 0;

		long totalVolume = 0;
		int size = priceHistory.size();

		// Only go as far back as we have data, or up to the requested tickCount
		int limit = Math.min(size, tickCount);

		// Iterate backwards from the most recent tick
		for (int i = 1; i <= limit; i++) {
			totalVolume += (long) priceHistory.get(size - i).volume();
		}

		return totalVolume;
	}

	/**
	 * Manually records a price point for the engine.
	 * Used for aggregate engines like the Global Market Index.
	 */
	public void recordExternalPrice(Instant timestamp, double price) {
		this.currentPrice = price;

		// For an index, Open/High/Low/Close are all the same point
		PricePoint point = new PricePoint(timestamp, price, price, price, price, 0);
		this.priceHistory.add(point);

		// Maintain our memory-safe 2000-tick limit
		if (this.priceHistory.size() > 2000) {
			this.priceHistory.removeFirst();
		}
	}

    /**
     * Calculate the impact any events taking place at the current timestamp will have on the market
     *
     * @param currentTimestamp Instant to calculate for.
     * @return calculated market impact.
     */
	private double calculateEventImpact(Instant currentTimestamp) {
		double totalImpact = 0;

		for (MarketEvent event : this.events) {
			// Calculate how many minutes have passed since the event started
			long minutesPassed = java.time.Duration.between(event.timestamp(), currentTimestamp).toMinutes();

			// If the event is currently happening (within its duration)
			if (minutesPassed >= 0 && minutesPassed < event.duration()) {
				// We use the event's magnitude. Positive = Pump, Negative = Dump.
				// We multiply by the config's event multiplier to make some stocks more sensitive.
				totalImpact += (event.impact() * this.marketConfig.eventMultiplier());
			}
		}
		return totalImpact;
	}

    /**
     * Generate market volume based on price movement and the time.
     *
     * @param priceChange most recent price movement.
     * @param timestamp   instant to generate volume at.
     * @return random volume generated
     */
    private double generateVolume(double priceChange, Instant timestamp) {
        double volatilityMult = 1 + Math.abs(priceChange) * 2;

        int hour = timestamp.atZone(ZoneId.systemDefault()).getHour();
        double timeMult = 1;

        // marketHours will never not be defined lol
        if (hour == this.simConfig.marketHours().open() || hour == this.simConfig.marketHours().close() - 1) {
            timeMult = 1.5; // of course you have higher volume at open or close
        } else if (hour >= 12 && hour <= 14) {
            timeMult = 0.5; // lower volume when it lunch time #hot dogs
        }

        // we love adding random noise!
        double randomMult = 0.5 + RANDOM.nextDouble() * this.marketConfig.volumeVariability();

        return Math.floor(this.marketConfig.avgVolume() * volatilityMult * timeMult * randomMult); // floor and return the randomestest result!
    }


    /**
     * Advance the simulation by generating a single price point for the given timestamp.
     * @param timestamp The current game time.
     */
	public void tick(Instant timestamp) {
		// --- 1. EVENT CLEANUP (The "News-Shredder" Fix) ---
		// Instead of deleting when duration expires, we keep EVERYTHING for 24 hours.
		// This ensures Bailouts (0 duration) and expired news stay visible in /events.
		this.events.removeIf(event -> {
			long hoursOld = java.time.Duration.between(event.timestamp(), timestamp).toHours();
			return hoursOld >= 24;
		});

		// --- 2. PRICE GENERATION ---
		// Calculate the current impact of active events (those whose duration hasn't lapsed)
		double eventImpact = calculateEventImpact(timestamp);

		// Standard random walk + trend + event impact logic
		double nextPrice = generateNextPrice(eventImpact);
		this.currentPrice = Math.max(0.01, nextPrice); // Prevent the price from hitting true zero

		// --- 3. HISTORY MANAGEMENT (The Memory Guard) ---
		PricePoint newPoint = new PricePoint( timestamp, currentPrice, currentPrice,  currentPrice, currentPrice, generateRandomVolume());

		this.priceHistory.add(newPoint);

		// If history exceeds 2,000 ticks (~6-7 hours of real-time 1s ticks), remove the oldest.
		// This keeps your /inspect graphs fast and your RAM lean.
		if (this.priceHistory.size() > 2000) {
			this.priceHistory.remove(0);
		}
	}

    /**
     * Returns the current price of the stock.
     * @return double value price of the stock.
     */
    public double getCurrentPrice() {
        return this.currentPrice;
    }

    /**
     * Generate a price point at the Instant given
     *
     * @param timestamp Instant at which to generate price point
     * @return new PricePoint for the given time
     */
    private PricePoint generatePricePoint(Instant timestamp) {
        //if (!this.simConfig.marketHours().isMarketOpen(timestamp))
        //    return null; // market is closed. i dont think i ever actually do this but its better to return it for edge cases.

        double openPrice = this.currentPrice;

        ArrayList<Double> movements = new ArrayList<>();
        // start by generating multiple movements cause its sooooo realistic that way
        for (int i = 0; i < 4; i++) {
            movements.add(this.calculatePriceMovement(timestamp));
        }

        double currentPrice = openPrice;
        ArrayList<Double> prices = new ArrayList<>();
        prices.add(currentPrice);

        for (double movement : movements) {
            double movePercent = movement / 100;

            double calculationWeight = Math.max(Math.abs(currentPrice), 1.0); // this fixes stocks getting stuck at $0 by weighting it
            double moveAmount = calculationWeight * movePercent;

            currentPrice += moveAmount;

            currentPrice = Math.max(this.marketConfig.minPrice(), Math.min(this.marketConfig.maxPrice(), currentPrice));
            prices.add(currentPrice);
        }

        double high = Collections.max(prices);
        double low = Collections.min(prices);
        double close = prices.getLast();

        this.currentPrice = close;

        double priceChange = (openPrice == 0.0) ? 0.0 : ((close - openPrice) / Math.abs(openPrice)) * 100; // stocks can go negative so i dont want division by 0
        double volume = this.generateVolume(priceChange, timestamp);

        return new PricePoint(timestamp, Math.round(openPrice * 100) / 100f, Math.round(high * 100) / 100f, Math.round(low * 100) / 100f, Math.round(close * 100) / 100f, volume);
    }

    /**
     * Add an event to the event list and resort the list based on ascending chronological order.
     *
     * @param event MarketEvent to add to the event list.
     */
    public void addEvent(MarketEvent event) {
        if (event != null) {
            this.events.add(event);
        }
    }

    /**
     * Sort events in ascending chronological order. I could do this in the loop but it seemed like a bottleneck. No idea if I'd ever notice it though.
     */
    public void sortEvents() {
        this.events.sort(null); // Lists have they own sort method and null just tells it to use the compareTo override on MarketEvent
    }

    /**
     * Implement special bailout event.
     * @param currentTime Instant event occurred.
     */
    public void bailout(Instant currentTime) {
        // Reset the price back to its initial safe configuration
        this.currentPrice = this.marketConfig.initialPrice();

        // Add a massive, positive impact event to the timeline
        this.events.add(new MarketEvent(currentTime, EventType.ECONOMIC, 0.8,120, "CRISIS AVERTED: Government passes emergency bailout package to save failing company!"));

        // Resort the events list since we just injected a new one
        this.sortEvents();
    }

    /**
     * Get all events that have occurred up to the current game time.
     */
    public List<MarketEvent> getPastEvents() {
		return new ArrayList<>(this.events);
    }

	/**
	 * Generate the next price of a symbol given an event impact value.
	 * @param eventImpact Value of impact event had on this symbol
	 * @return Next price of this symbol
	 */
	private double generateNextPrice(double eventImpact) {
		double price = this.currentPrice;

		price += this.marketConfig.trend();
		
		double noise = (RANDOM.nextDouble() * 2 - 1) * this.marketConfig.volatility();
		price += noise;

		double drift = (this.marketConfig.initialPrice() - price) * 0.01; // 1% pull per tick
		price += drift;

		price += eventImpact;

		return price;
	}

	/**
	 * Generate random symbol volume based on config values.
	 * @return Volume of symbol
	 */
	private long generateRandomVolume() {
		double baseVolume = this.marketConfig.avgVolume();

		double variance = (RANDOM.nextDouble() * 0.4 - 0.2) * baseVolume;
		long finalVolume = Math.round(baseVolume + variance);

		if (!this.events.isEmpty()) {
			finalVolume *= 2;
		}

		return Math.max(100, finalVolume); // Ensure there's always at least some activity
	}
}


