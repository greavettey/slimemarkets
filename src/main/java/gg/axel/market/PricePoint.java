package gg.axel.market;

import java.time.Instant;
import java.util.Objects;
/**
 * Helper record to record price data over time. Used in the newfangled stock simulation added to the newest version of "World of Zuul"!
 *
 * @author Axel Greavette 
 * @version 03-15-2026
 */

/**
 * Construct a price point. This is a record and meant to act as a concrete event in the simulation timeline.
 * @param timestamp Instant that this event occurred.
 * @param open Open price at this point.
 * @param close Close price at this point.
 * @param high Price high.
 * @param low Price low.
 * @param volume Total volume at this point.
 */
public record PricePoint(Instant timestamp, double open, double close, double high, double low, double volume) {

    /**
     * Construct a price point at the current instant.
     * @param open Open price at this point.
     * @param close Close price at this point.
     * @param high Price high.
     * @param low Price low.
     * @param volume Total volume at this point.
     */
    public PricePoint(double open, double close, double high, double low, double volume) {
        this(Instant.now(), open, close, high, low, volume);
    }

    /**
     * Construct a price point. This is a record and meant to act as a concrete event in the simulation timeline.
     * @param timestamp Instant that this event occurred.
     * @param open Open price at this point.
     * @param close Close price at this point.
     * @param high Price high.
     * @param low Price low.
     * @param volume Total volume at this point.
     */
    public PricePoint {
        Objects.requireNonNull(timestamp);
    }
}

