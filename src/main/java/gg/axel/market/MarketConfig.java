package gg.axel.market;

/**
 * This class outlines a standard market config for use in the stock market simulation added in the newest version of "World of Zuul".
 *
 * @author Axel Greavette 
 * @version 03-15-2026
 */

/**
 * Market config record. Source of truth for simulation.
 * @param symbol Market symbol.
 * @param initialPrice Initial price of market.
 * @param volatility Volatility of market.
 * @param trend Market trend.
 * @param minPrice Minimum price of items on market.
 * @param maxPrice Maximum price of items on market.
 * @param avgVolume Average volume of market.
 * @param volumeVariability Variability between volume of market.
 * @param eventMultiplier Event multiplier
 * @param meanReversionRange Mean reversion band range
 * @param microNoise random noise and jitters
 */
public record MarketConfig(String symbol, double initialPrice, double volatility, double trend, double minPrice, double maxPrice, long avgVolume, double volumeVariability, double meanReversionRange, double microNoise, double eventMultiplier) {  }