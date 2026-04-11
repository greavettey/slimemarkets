package gg.axel.market;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * These classes implement a standard simulation config and market hours record for use in the stock simulation added in the newest version of "World of Zuul"
 *
 * @author Axel Greavette 
 * @version 03-15-2026
 */

/**
 * Initialize a new simulation config. This is immutable and a source of truth, so it must be overwritten for values to be changed.
 * @param startDate start date of simulation.
 * @param endDate end date of simulation.
 * @param intervalMinutes how many minutes each simulation interval lasts. Defaults to 1.
 * @param marketHours MarketHours config overseeing the hours of operation for our digital market.
 * @see MarketHours
 */
public record SimulationConfig(LocalDate startDate, LocalDate endDate, long intervalMinutes, MarketHours marketHours) {

    /**
     * New SimulationConfig with default intervalMinutes of 1 and default MarketHours.
     * @param startDate start date of simulation
     * @param endDate end date of simulation
     */
    public SimulationConfig(LocalDate startDate, LocalDate endDate) {
        this(startDate, endDate, 1, new MarketHours());
    }

}

/**
 * MarketHours record. Source of truth for the simulation.
 * @param open Market open in 24-hour time as an integer.
 * @param close Market close in 24-hour time as an integer.
 * @param weekendsOpen Whether or not this market operates on weekends.
 */
record MarketHours(int open, int close, boolean weekendsOpen) {
    /**
     * Creates a MarketHours record with default values of 8, 16, and false for open, close, and weekendsOpen respectively.
     */
    public MarketHours () {
        this(8, 16, false);
    }

    /**
     * Check if a market is open at the given Instant.
     *
     * @param timestamp Instant to check.
     * @return boolean true if open false otherwise.
     */
    public boolean isMarketOpen(Instant timestamp) {
        ZonedDateTime zonedDateTime = timestamp.atZone(ZoneId.systemDefault());
        int hour = zonedDateTime.getHour();
        int day = zonedDateTime.getDayOfWeek().getValue();

        // if the market is closed on weekends and its saturday or sunday haha no dice
        if (!this.weekendsOpen() && (day == 6 || day == 7)) return false;

        return hour >= this.open() && hour < this.close();
    }
}
