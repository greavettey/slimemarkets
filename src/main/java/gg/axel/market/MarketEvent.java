package gg.axel.market;

import java.time.Instant;

/**
 * This class outlines a standard market event record for use in the stock market simulation added in the newest version of "World of Zuul".
 *
 * @author Axel Greavette 
 * @version 03-15-2026
 */


/**
 * MarketEvent record. Source of truth for events affecting the market.
 * @param timestamp Instant this event occurred.
 * @param type Type of event that occurred.
 * @param impact Impact of this event on the market, ranging from -1 to 1 inclusive.
 * @param duration Number of simulation cycles this event affected.
 * @param description String description of this market event.
 */
public record MarketEvent(Instant timestamp, EventType type, double impact, int duration, String description) implements Comparable<MarketEvent> {
    /**
     * Creates a MarketEvent at the current instant.
     * @param type Type of event that occurred.
     * @param impact Impact of this event on the market, ranging from -1 to 1 inclusive.
     * @param duration Number of simulation cycles this event affected.
     * @param description String description of this market event.
     */
    public MarketEvent(EventType type, double impact, int duration, String description) {
        this(Instant.now(), type, impact, duration, description);
    }

    /**
     * Makes it so we can sort market events based on timestamp by implementing the Comparable interface's compareTo method.
     * @param o the MarketEvent to be compared.
     * @return integer representing relative order.
     */
    @Override
    public int compareTo(MarketEvent o) {
        return this.timestamp.compareTo(o.timestamp);
    }
}

