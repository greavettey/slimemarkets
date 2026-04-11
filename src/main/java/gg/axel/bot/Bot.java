package gg.axel.bot;

import gg.axel.prediction.PredictionManager;
import gg.axel.util.BackgroundScheduler;
import gg.axel.util.Config;
import gg.axel.util.ConfigLoader;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketManager;

import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class Bot {

	public static void main(String[] args) {
		// 1. Initialize the backend
		System.out.println("Loading configuration...");
		Config config = ConfigLoader.loadConfig("config.yml");

		// 2. Initialize the backend (Now using the dynamic DB path!)
		DatabaseManager db = new DatabaseManager(config.getDatabase());
		MarketManager marketManager = new MarketManager(db, config.getMarketSettings());
		PredictionManager predictionManager = new PredictionManager(db);

		// Create an artificial clock that starts right now
		final Instant[] gameClock = { Instant.now() };

		ScheduledExecutorService marketTicker = Executors.newSingleThreadScheduledExecutor();
		marketTicker.scheduleAtFixedRate(() -> {
			try {
				gameClock[0] = gameClock[0].plus(1, ChronoUnit.MINUTES);

				marketManager.tickAllMarkets(gameClock[0]);

				for (String symbol : marketManager.getMarketsAsIterable()) {
					db.saveMarketPrice(symbol, marketManager.getPrice(symbol));
				}
			} catch (Exception e) {
				e.printStackTrace();
			}
		}, 1, 1, TimeUnit.MINUTES);

		try {
			// 3. Connect to Discord and attach our Command Listener
			JDA jda = JDABuilder.createDefault(config.getToken())
					.addEventListeners(new CommandManager(marketManager, db, predictionManager, config))
					.build();

			// Wait for the bot to fully log in
			jda.awaitReady();
			BackgroundScheduler poller = new BackgroundScheduler(predictionManager, jda, config.getNewsChannel());
			poller.start();

// Optional: Register a shutdown hook to cleanly close the thread pool when the bot stops
			Runtime.getRuntime().addShutdownHook(new Thread(poller::stop));
			System.out.println("Bot is online and the market is ticking!");

		} catch (InterruptedException e) {
			e.printStackTrace();
		}
	}
}