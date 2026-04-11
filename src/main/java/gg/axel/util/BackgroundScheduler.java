package gg.axel.util;

import gg.axel.prediction.PredictionManager;
import net.dv8tion.jda.api.JDA;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Manages scheduled background tasks for the bot's economy and prediction markets.
 *
 * @author Axel Greavette
 * @version 03-29-2026
 */
public class BackgroundScheduler {

	private final ScheduledExecutorService scheduler;
	private final PredictionManager predictionManager;
	private final JDA jda;
	private final String announcementChannelId;

	/**
	 * Constructs a new BackgroundScheduler.
	 *
	 * @param predictionManager The manager handling Manifold API interactions.
	 * @param jda The JDA instance used for broadcasting messages.
	 * @param announcementChannelId The Discord channel ID where market resolutions are announced.
	 */
	public BackgroundScheduler(PredictionManager predictionManager, JDA jda, String announcementChannelId) {
		this.scheduler = Executors.newScheduledThreadPool(2);
		this.predictionManager = predictionManager;
		this.jda = jda;
		this.announcementChannelId = announcementChannelId;
	}

	/**
	 * Starts all background polling tasks.
	 * Initializes the thread pool to execute market syncing and resolution polling at fixed intervals.
	 */
	public void start() {
		/*
		 * TRICKY BEHAVIOR EXPLANATION:
		 * If an uncaught exception is thrown inside a ScheduledExecutorService task,
		 * the scheduler permanently silently kills that specific repeating task.
		 * Wrapping the execution in a broad try-catch ensures that a temporary network timeout
		 * or API 500 error doesn't permanently break bot's polling loop.
		 */
		scheduler.scheduleAtFixedRate(() -> {
			try {
				predictionManager.syncTrendingMarkets();
			} catch (Exception e) {
				System.err.println("[POLLER] Error syncing trending markets:");
				e.printStackTrace();
			}
		}, 0, 10, TimeUnit.MINUTES);

		scheduler.scheduleAtFixedRate(() -> {
			try {
				predictionManager.pollResolutions(jda, announcementChannelId);
			} catch (Exception e) {
				System.err.println("[POLLER] Error polling market resolutions:");
				e.printStackTrace();
			}
		}, 1, 5, TimeUnit.MINUTES);
	}

	/**
	 * Safely shuts down the background threads.
	 * Allows currently executing tasks a brief window to finish before forcing termination.
	 */
	public void stop() {
		scheduler.shutdown();
		try {
			if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
				scheduler.shutdownNow();
			}
		} catch (InterruptedException e) {
			scheduler.shutdownNow();
			Thread.currentThread().interrupt();
		}
	}
}