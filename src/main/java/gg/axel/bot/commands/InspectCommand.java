package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketEvent;
import gg.axel.market.MarketManager;
import gg.axel.market.PricePoint;
import gg.axel.prediction.PredictionManager;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.utils.FileUpload;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class InspectCommand extends Command {
	private final PredictionManager predictionManager;

	public InspectCommand(MarketManager mm, DatabaseManager db, PredictionManager pm) {
		super(mm, db);
		this.predictionManager = pm;
	}

	@Override
	public String getName() { return "inspect"; }

	/**
	 * Entry point for the inspect command. Determines if the target is a stock or prediction.
	 *
	 * @param event The slash command interaction event.
	 */
	@Override
	public void execute(SlashCommandInteractionEvent event) {
		String input = event.getOption("symbol").getAsString().toUpperCase();

		// Check if it's a prediction ID first (e.g., M1, M2)
		Map<String, Object> pred = db.getActiveMarkets().stream()
				.filter(m -> m.get("short_id").equals(input))
				.findFirst().orElse(null);

		if (pred != null) {
			handlePredictionInspect(event, pred);
		} else if (marketManager.hasStock(input)) {
			handleStockInspect(event, input);
		} else {
			event.reply("Unknown Ticker or Market ID.").setEphemeral(true).queue();
		}
	}
	/**
	 * Renders and sends the inspection panel for a traditional stock.
	 *
	 * @param event The interaction event.
	 * @param symbol The stock ticker symbol.
	 */
	private void handleStockInspect(SlashCommandInteractionEvent event, String symbol) {
		double currentPrice = marketManager.getPrice(symbol);
		String companyName = marketManager.getCompanyName(symbol);
		Color stockColor = marketManager.getStockColor(symbol);
		List<PricePoint> history = marketManager.getHistory(symbol);

		// Calculate session high and low safely
		double high = history.stream().mapToDouble(PricePoint::high).max().orElse(currentPrice);
		double low = history.stream().mapToDouble(PricePoint::low).min().orElse(currentPrice);

		// Fetch recent events specific to this stock for the news feed
		List<MarketEvent> stockEvents = marketManager.getStockEvents(symbol, java.time.Instant.now());
		stockEvents.sort(java.util.Collections.reverseOrder());

		StringBuilder newsFeed = new StringBuilder();
		if (stockEvents.isEmpty()) {
			newsFeed.append("*No recent news for this symbol.*");
		} else {
			java.text.SimpleDateFormat timeFormat = new java.text.SimpleDateFormat("HH:mm");

			for (int i = 0; i < Math.min(3, stockEvents.size()); i++) {
				MarketEvent me = stockEvents.get(i);
				String timeStr = timeFormat.format(new java.util.Date(me.timestamp().toEpochMilli()));
				newsFeed.append(String.format("`[%s]` %s\n", timeStr, me.description().replace("[" + symbol + "]", "")));
			}
		}

		byte[] chartBytes = generateStockChart(history, stockEvents, stockColor);

		EmbedBuilder embed = new EmbedBuilder();
		embed.setTitle("Inspecting: " + companyName + " (" + symbol + ")");
		embed.setColor(stockColor);

		embed.addField("Current Price", String.format("$%.2f", currentPrice), true);
		embed.addField("Session High", String.format("$%.2f", high), true);
		embed.addField("24h Volume", String.format("%,d", marketManager.get24HourVolume(symbol)), true);
		embed.addField("Recent Headlines", newsFeed.toString(), false);

		embed.setFooter("Market prices are live • Data updates every minute");

		if (chartBytes != null) {
			embed.setImage("attachment://stock_chart.png");
			event.replyEmbeds(embed.build())
					.addFiles(FileUpload.fromData(chartBytes, "stock_chart.png"))
					.queue();
		} else {
			event.replyEmbeds(embed.build()).queue();
		}
	}

	/**
	 * Renders and sends the inspection panel for a Manifold prediction market.
	 *
	 * @param event The interaction event.
	 * @param marketData The raw database map for the prediction market.
	 */
	private void handlePredictionInspect(SlashCommandInteractionEvent event, Map<String, Object> marketData) {
		String manifoldId = (String) marketData.get("manifold_id");
		String shortId = (String) marketData.get("short_id");
		String question = (String) marketData.get("question");

		double currentYes = ((Number) marketData.get("yes_price")).doubleValue() * 100.0;

		List<PricePoint> history = new ArrayList<>();
		boolean isCustom = (manifoldId == null || manifoldId.trim().isEmpty() || manifoldId.equalsIgnoreCase("CUSTOM"));

		if (!isCustom) {
			history = predictionManager.getMarketHistory(manifoldId);
		} else {
			// TODO: add a SQLite table to track custom market history
			// history = db.getCustomMarketHistory(shortId);
		}

		EmbedBuilder embed = new EmbedBuilder()
				.setTitle("[" + shortId + "] " + question)
				.setColor(new Color(5, 173, 184));

		if (history == null || history.isEmpty()) {
			embed.setDescription("*No historical chart data available for this market.*");
			embed.addField("Current Probability", String.format("%.1f%% ($%.2f)", currentYes, currentYes / 100.0), true);

			String source = isCustom ? "Custom Server Market" : "Manifold Markets API (Data Unavailable)";
			embed.setFooter(source + " • Real-time resolution tracking");

			event.replyEmbeds(embed.build()).queue();
			return;
		}

		double current = history.getLast().close();
		double high = history.stream().mapToDouble(PricePoint::close).max().orElse(current);
		double low = history.stream().mapToDouble(PricePoint::close).min().orElse(current);

		byte[] chart = drawManifoldChart(history, new Color(5, 173, 184));

		embed.addField("Current Probability", String.format("%.1f%% ($%.2f)", current, current / 100.0), true)
				.addField("All-Time High", String.format("%.1f%%", high), true)
				.addField("All-Time Low", String.format("%.1f%%", low), true)
				.setImage("attachment://graph.png")
				.setFooter("Source: Manifold Markets • Real-time resolution tracking");

		if (chart != null) {
			event.replyEmbeds(embed.build())
					.addFiles(FileUpload.fromData(chart, "graph.png"))
					.queue();
		} else {
			event.replyEmbeds(embed.build()).queue();
		}
	}

	/**
	 * Draws a smooth line graph for continuous stock prices, differing from the Manifold step-graph.
	 *
	 * @param history The list of historical price points.
	 * @param color The theme color for the stock.
	 * @return Byte array of the PNG image.
	 */
	private byte[] generateStockChart(List<PricePoint> history, List<MarketEvent> events, Color color) {
		if (history.size() < 2) return null;

		int width = 850, height = 320;
		int leftPad = 20, rightPad = 70, topPad = 30, botPad = 40;

		BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g2 = img.createGraphics();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

		g2.setColor(new Color(43, 45, 49));
		g2.fillRect(0, 0, width, height);

		double min = history.stream().mapToDouble(PricePoint::close).min().orElse(0);
		double max = history.stream().mapToDouble(PricePoint::close).max().orElse(1);
		double range = Math.max(0.01, max - min);

		int chartWidth = width - leftPad - rightPad;
		int chartHeight = height - topPad - botPad;

		g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
		int gridSteps = 4;

		for (int i = 0; i <= gridSteps; i++) {
			double val = max - (i * (range / gridSteps));
			int y = topPad + (i * chartHeight / gridSteps);

			// Dashed horizontal grid line
			Stroke oldStroke = g2.getStroke();
			g2.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 0, new float[]{5}, 0));
			g2.setColor(new Color(80, 80, 80));
			g2.drawLine(leftPad, y, width - rightPad, y);

			// Y-Axis Price Text
			g2.setStroke(oldStroke);
			g2.setColor(new Color(180, 180, 180));
			g2.drawString(String.format("$%.2f", val), width - rightPad + 10, y + 5);
		}

		// --- 2. DRAW EVENT MARKERS ---
		long minTime = history.getFirst().timestamp().toEpochMilli();
		long maxTime = history.getLast().timestamp().toEpochMilli();
		long timeRange = Math.max(1, maxTime - minTime);

		for (MarketEvent me : events) {
			long eTime = me.timestamp().toEpochMilli();
			if (eTime >= minTime && eTime <= maxTime) {
				int eventX = leftPad + (int) (((eTime - minTime) / (double) timeRange) * chartWidth);

				// Vertical marker line
				g2.setColor(new Color(255, 255, 255, 80)); // Semi-transparent white
				g2.drawLine(eventX, topPad, eventX, height - botPad);

				// Yellow 'Event' node at the bottom
				g2.setColor(new Color(255, 215, 0));
				g2.fillOval(eventX - 4, height - botPad - 4, 8, 8);
			}
		}

		g2.setStroke(new BasicStroke(2.5f));

		for (int i = 0; i < history.size() - 1; i++) {
			double price1 = history.get(i).close();
			double price2 = history.get(i + 1).close();

			// Dynamically color the segment based on the trend
			if (price2 >= price1) {
				g2.setColor(new Color(46, 204, 113)); // Emerald Green
			} else {
				g2.setColor(new Color(231, 76, 60));  // Alizarin Red
			}

			int x1 = leftPad + (i * chartWidth / (history.size() - 1));
			int y1 = height - botPad - (int) ((price1 - min) / range * chartHeight);
			int x2 = leftPad + ((i + 1) * chartWidth / (history.size() - 1));
			int y2 = height - botPad - (int) ((price2 - min) / range * chartHeight);

			g2.drawLine(x1, y1, x2, y2);
		}

		java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("HH:mm");
		g2.setColor(new Color(180, 180, 180));
		g2.drawString(sdf.format(new java.util.Date(minTime)), leftPad, height - botPad + 20);
		g2.drawString(sdf.format(new java.util.Date(maxTime)), width - rightPad - 35, height - botPad + 20);

		g2.dispose();
		try {
			ByteArrayOutputStream bos = new ByteArrayOutputStream();
			ImageIO.write(img, "png", bos);
			return bos.toByteArray();
		} catch (IOException e) { return null; }
	}

	/**
	 * Draws a "Step-Style" line graph to match the aesthetic of prediction market platforms.
	 *
	 * @param history The list of historical price points.
	 * @param color The theme color for the line.
	 * @return Byte array of the PNG image.
	 */
	private byte[] drawManifoldChart(List<PricePoint> history, Color color) {
		int width = 850, height = 320;
		int leftPad = 20, rightPad = 60, topPad = 30, botPad = 40;

		BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g2 = img.createGraphics();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

		g2.setColor(new Color(43, 45, 49));
		g2.fillRect(0, 0, width, height);

		double min = history.stream().mapToDouble(PricePoint::close).min().orElse(0);
		double max = history.stream().mapToDouble(PricePoint::close).max().orElse(100);
		double range = Math.max(1, max - min);

		int chartWidth = width - leftPad - rightPad;
		int chartHeight = height - topPad - botPad;

		g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
		int gridSteps = 4;

		for (int i = 0; i <= gridSteps; i++) {
			double val = max - (i * (range / gridSteps));
			int y = topPad + (i * chartHeight / gridSteps);

			Stroke oldStroke = g2.getStroke();
			g2.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 0, new float[]{5}, 0));
			g2.setColor(new Color(80, 80, 80));
			g2.drawLine(leftPad, y, width - rightPad, y);

			g2.setStroke(oldStroke);
			g2.setColor(new Color(180, 180, 180));
			g2.drawString(String.format("%.0f%%", val), width - rightPad + 10, y + 5);
		}

		g2.setColor(color);
		g2.setStroke(new BasicStroke(2.5f));

		for (int i = 0; i < history.size() - 1; i++) {
			int x1 = leftPad + (i * chartWidth / history.size());
			int y1 = height - botPad - (int)((history.get(i).close() - min) / range * chartHeight);
			int x2 = leftPad + ((i + 1) * chartWidth / history.size());
			int y2 = height - botPad - (int)((history.get(i + 1).close() - min) / range * chartHeight);

			g2.drawLine(x1, y1, x2, y1); // Horizontal "Step"
			g2.drawLine(x2, y1, x2, y2); // Vertical "Trade"
		}

		long minTime = history.getFirst().timestamp().toEpochMilli();
		long maxTime = history.getLast().timestamp().toEpochMilli();
		java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("MMM dd");

		g2.setColor(new Color(180, 180, 180));
		g2.drawString(sdf.format(new java.util.Date(minTime)), leftPad, height - botPad + 20);
		g2.drawString(sdf.format(new java.util.Date(maxTime)), width - rightPad - 45, height - botPad + 20);

		g2.dispose();
		try {
			ByteArrayOutputStream bos = new ByteArrayOutputStream();
			ImageIO.write(img, "png", bos);
			return bos.toByteArray();
		} catch (IOException e) { return null; }
	}


}
