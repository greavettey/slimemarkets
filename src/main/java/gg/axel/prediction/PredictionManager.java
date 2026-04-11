package gg.axel.prediction;

import gg.axel.database.DatabaseManager;
import gg.axel.market.PricePoint;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import org.json.JSONArray;
import org.json.JSONObject;

import java.awt.Color;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.*;

/**
 * Class overseeing prediction markets. Acts like the "MarketManager" for predictions.
 *
 * @author Axel Greavette
 * @version 03-29-2026
 */
public class PredictionManager {
	private final DatabaseManager db;
	private final HttpClient client;
	private int marketIdCounter = 1;
	private int customMarketIdCounter = 1;

	/**
	 * Initialize a new prediction manager instance.
	 * @param db Database file url to use for predictions
	 */
	public PredictionManager(DatabaseManager db) {
		this.db = db;
		this.client = HttpClient.newHttpClient();
		this.db.createPredictionTables();

		this.customMarketIdCounter = db.getMaxCustomMarketId() + 1;
	}

	/**
	 * Fetches the top trending unresolved markets from Manifold and updates the local cache.
	 */
	public void syncTrendingMarkets() {
		try {
			HttpRequest request = HttpRequest.newBuilder()
					.uri(URI.create("https://api.manifold.markets/v0/search-markets?term=&sort=score&filter=open&contractType=BINARY&limit=10"))
					.GET()
					.build();

			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			JSONArray markets = new JSONArray(response.body());

			for (int i = 0; i < markets.length(); i++) {
				JSONObject market = markets.getJSONObject(i);

				if (db.isMarketResolved(market.getString("id"))) {
					continue;
				}

				if (market.optBoolean("isResolved", false)) {
					continue;
				}

				String manifoldId = market.getString("id");
				String question = market.getString("question");
				double yesPrice = market.optDouble("probability", 0.5);

				String shortId = "M" + marketIdCounter++;
				db.saveActiveMarket(shortId, manifoldId, question, yesPrice);
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
	}

	/**
	 * Polls the Manifold API to check if any tracked markets have resolved.
	 * If resolved, it distributes payouts and broadcasts the results.
	 *
	 * @param jda The Discord JDA instance
	 * @param channelId The channel ID to send resolution announcements to
	 */
	public void pollResolutions(JDA jda, String channelId) {
		List<Map<String, Object>> activeMarkets = db.getActiveMarkets();

		for (Map<String, Object> marketData : activeMarkets) {
			String manifoldId = (String) marketData.get("manifold_id");
			String shortId = (String) marketData.get("short_id");
			String question = (String) marketData.get("question");

			if (manifoldId.startsWith("CUSTOM_")) {
				continue;
			}

			try {
				HttpRequest request = HttpRequest.newBuilder()
						.uri(URI.create("https://api.manifold.markets/v0/market/" + manifoldId))
						.GET()
						.build();

				HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
				JSONObject market = new JSONObject(response.body());

				if (market.optBoolean("isResolved", false)) {
					String resolution = market.optString("resolution", "CANCEL");
					processResolution(jda, channelId, manifoldId, shortId, question, resolution);
				} else {
					db.saveActiveMarket(shortId, manifoldId, question, market.optDouble("probability", 0.5));
				}
			} catch (Exception e) { e.printStackTrace(); }
		}
	}

	/**
	 * Creates a locally hosted prediction market entirely contained within the bot.
	 *
	 * @param question The description of the event.
	 * @param initialProb The static probability/price (e.g., 0.50 for 50/50 odds).
	 * @return The generated short ID (e.g., "C1").
	 */
	public String createCustomMarket(String question, double initialProb) {
		String shortId = "C" + customMarketIdCounter++;
		String pseudoManifoldId = "CUSTOM_" + shortId;

		db.saveActiveMarket(shortId, pseudoManifoldId, question, initialProb);
		return shortId;
	}

	/**
	 * Manually triggers the resolution and payout phase for a custom market.
	 *
	 * @param jda The JDA instance for broadcasting.
	 * @param channelId The channel ID for announcements.
	 * @param shortId The local market ID (e.g., "C1").
	 * @param resolution The final outcome ("YES", "NO", "CANCEL").
	 * @return True if successful, false if the market was not found.
	 */
	public boolean resolveCustomMarket(JDA jda, String channelId, String shortId, String resolution) {
		List<Map<String, Object>> activeMarkets = db.getActiveMarkets();

		Map<String, Object> targetMarket = activeMarkets.stream()
				.filter(m -> m.get("short_id").equals(shortId) && m.get("manifold_id").toString().startsWith("CUSTOM_"))
				.findFirst()
				.orElse(null);

		if (targetMarket == null) return false;

		String pseudoManifoldId = (String) targetMarket.get("manifold_id");
		String question = (String) targetMarket.get("question");

		// We can completely reuse the existing robust payout and announcement logic!
		processResolution(jda, channelId, pseudoManifoldId, shortId, question, resolution);
		return true;
	}

	/**
	 * Processes prediction payouts and builds the leaderboard or something I don't remember.
	 * @param jda JDA instance (used to send market resolved messages)
	 * @param channelId ID of channel to send market resolved messages in
	 * @param manifoldId Manifold ID of resolved prediction market
	 * @param shortId Short ID of resolved prediction market
	 * @param question Prediction market title (question)
	 * @param resolution YES or NO resolution result
	 */
	private void processResolution(JDA jda, String channelId, String manifoldId, String shortId, String question, String resolution) {
		List<Map<String, Object>> bets = db.getBetsForMarket(manifoldId);
		Map<String, Double> userProfitLoss = new HashMap<>();

		for (Map<String, Object> bet : bets) {
			String userId = (String) bet.get("discord_id");
			String position = (String) bet.get("position");
			double wager = (Double) bet.get("wager");
			double shares = (Double) bet.get("shares");

			double payout = 0.0;

			/*
			 * RESOLUTION MATH EXPLANATION:
			 * Prediction markets sell shares that resolve to exactly $1.00 if correct, and $0.00 if incorrect.
			 * If a user bought $10 worth of YES at $0.80, they received 12.5 shares.
			 * If resolution == YES, payout is 12.5 * $1.00 = $12.50. Net profit is $2.50.
			 * If resolution == CANCEL, the market was voided, and users get their raw wager back (Net profit $0).
			 */
			if (resolution.equals(position)) {
				payout = shares * 1.0;
			} else if (resolution.equals("CANCEL")) {
				payout = wager;
			}

			if (payout > 0) {
				db.injectLiquidity(userId, payout);
			}

			db.logUserResolvedBet(userId, shortId, question, position, wager, payout, resolution);

			double netImpact = payout - wager;
			userProfitLoss.merge(userId, netImpact, Double::sum);
		}
		db.logResolvedMarket(shortId, manifoldId, question, resolution); // Added manifoldId argument
		db.cleanupResolvedMarket(manifoldId);
		announceResolution(jda, channelId, shortId, question, resolution, userProfitLoss);
	}

	/**
	 * Construct and send resolution announcement to Discord channel.
	 * @param jda JDA instance
	 * @param channelId Channel ID to send resolution announcement to
	 * @param shortId Short ID of resolved prediction market
	 * @param question Question that was resolved (title)
	 * @param resolution YES or NO resolution result
	 * @param results Affected user's prediction results
	 */
	private void announceResolution(JDA jda, String channelId, String shortId, String question, String resolution, Map<String, Double> results) {
		TextChannel channel = jda.getTextChannelById(channelId);
		if (channel == null) return;

		EmbedBuilder embed = new EmbedBuilder();
		embed.setTitle("Market Resolved: " + shortId);
		embed.setDescription("**" + question + "**\n\nResult: **" + resolution + "**");
		embed.setColor(resolution.equals("YES") ? new Color(87, 242, 135) : new Color(237, 66, 69));

		List<Map.Entry<String, Double>> sortedImpacts = new ArrayList<>(results.entrySet());
		sortedImpacts.sort(Map.Entry.<String, Double>comparingByValue().reversed());

		StringBuilder impactBoard = new StringBuilder();
		int count = 0;
		for (Map.Entry<String, Double> entry : sortedImpacts) {
			if (count >= 5) break;
			if (entry.getValue() == 0) continue;

			String symbol = entry.getValue() > 0 ? "📈" : "📉";
			impactBoard.append(String.format("%s <@%s>: **$%+,.2f**\n", symbol, entry.getKey(), entry.getValue()));
			count++;
		}

		if (!impactBoard.isEmpty()) {
			embed.addField("Top 5 Affected Portfolios", impactBoard.toString(), false);
		}

		channel.sendMessageEmbeds(embed.build()).queue();
	}

	/**
	 * Fetches the historical probability of a market by aggregating past bets from the Manifold API.
	 * The Manifold API returns bets in descending chronological order (newest first), so this method
	 * processes the JSON array in reverse to build a proper left-to-right historical timeline.
	 *
	 * @param manifoldId The unique contract ID for the market on Manifold.
	 * @return A chronological list of PricePoint objects representing the market's probability over time.
	 */
	public List<PricePoint> getMarketHistory(String manifoldId) {
		List<PricePoint> history = new ArrayList<>();
		try {
			HttpRequest request = HttpRequest.newBuilder()
					.uri(URI.create("https://api.manifold.markets/v0/bets?contractId=" + manifoldId + "&limit=1000"))
					.GET()
					.build();

			HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
			JSONArray bets = new JSONArray(response.body());

			/* * TRICKY BEHAVIOR EXPLANATION:
			 * The Manifold /v0/bets endpoint returns the newest bets at index 0.
			 * To draw a graph from left (past) to right (present), we MUST iterate
			 * through the array backward. We also use `probAfter` instead of `probBefore`
			 * to accurately reflect the market state resulting from the trade.
			 */
			for (int i = bets.length() - 1; i >= 0; i--) {
				JSONObject bet = bets.getJSONObject(i);

				if (bet.has("probAfter") && bet.has("createdTime")) {
					Instant ts = Instant.ofEpochMilli(bet.getLong("createdTime"));
					double val = bet.getDouble("probAfter") * 100.0;

					history.add(new PricePoint(ts, val, val, val, val, 0));
				}
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
		return history;
	}


}