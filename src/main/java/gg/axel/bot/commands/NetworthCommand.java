package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketManager;
import gg.axel.market.PricePoint;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.utils.FileUpload;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class NetworthCommand extends Command {

	public NetworthCommand(MarketManager marketManager, DatabaseManager db) {
		super(marketManager, db);
	}

	@Override
	public String getName() {
		return "networth";
	}

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		OptionMapping userOption = event.getOption("user");
		User targetUser = userOption != null ? userOption.getAsUser() : event.getUser();
		String discordId = targetUser.getId();

		Map<String, Integer> portfolio = db.getPortfolio(discordId);
		double liquidBalance = db.getBalance(discordId);

		StringBuilder holdingsList = new StringBuilder();
		holdingsList.append("```diff\n");

		double totalStockValue = 0;

		for (Map.Entry<String, Integer> entry : portfolio.entrySet()) {
			String symbol = entry.getKey();
			int shares = entry.getValue();

			if (marketManager.hasStock(symbol) && shares > 0) {
				double currentPrice = marketManager.getPrice(symbol);
				double positionValue = currentPrice * shares;
				totalStockValue += positionValue;

				// Calculate 24h Percentage Change
				List<PricePoint> history = marketManager.getHistory(symbol);
				double pctChange = 0.0;
				if (history != null && !history.isEmpty()) {
					double openPrice = history.getFirst().close();
					if (openPrice > 0) {
						pctChange = ((currentPrice - openPrice) / openPrice) * 100.0;
					}
				}

				// Formatting: + ONN   (100 sh)  : $1,000.00  [+10.5%]
				String assetInfo = String.format("%s [x%d]", symbol, shares);

				String sign = pctChange >= 0 ? "+" : "-";
				holdingsList.append(String.format("%s %-18s: $%,-10.2f [%s%.1f%%]\n", sign, assetInfo, positionValue, pctChange >= 0 ? "+" : "", pctChange));
			}
		}
		holdingsList.append("```");

		String genericTotals = String.format("**Liquid Cash:** $%,.2f\n**Portfolio Value:** $%,.2f\n**Total Networth:** $%,.2f", liquidBalance, totalStockValue, liquidBalance + totalStockValue);

		EmbedBuilder embed = new EmbedBuilder();

		embed.setTitle(targetUser.getEffectiveName() + "'s Portfolio");
		embed.setColor(calculatePortfolioColor(portfolio));
		embed.setTimestamp(Instant.now());

		if (totalStockValue == 0) {
			embed.setDescription(genericTotals + "\n\n*No current stock holdings.*");
		} else {
			embed.setDescription(genericTotals + "\n\n*CURRENT HOLDINGS:*\n" + holdingsList.toString());
		}

		byte[] chartBytes = generateHoldingsChart(portfolio);

		if (chartBytes != null) {
			embed.setImage("attachment://portfolio_chart.png");
			event.replyEmbeds(embed.build())
					.addFiles(FileUpload.fromData(chartBytes, "portfolio_chart.png"))
					.queue();
		} else {
			event.replyEmbeds(embed.build()).queue();
		}
	}

	/**
	 * Calculates a weighted average color based on the shares owned in the portfolio.
	 *
	 * @param portfolio A map of stock symbols to the number of shares owned.
	 * @return A Color object representing the weighted average of the portfolio's assets.
	 */
	private Color calculatePortfolioColor(Map<String, Integer> portfolio) {
		if (portfolio.isEmpty()) return new Color(241, 196, 15);

		long totalShares = 0;
		float r = 0, g = 0, b = 0;

		for (Map.Entry<String, Integer> entry : portfolio.entrySet()) {
			String symbol = entry.getKey();
			int shares = entry.getValue();

			if (marketManager.hasStock(symbol) && shares > 0) {
				Color stockColor = marketManager.getStockColor(symbol);
				r += stockColor.getRed() * shares;
				g += stockColor.getGreen() * shares;
				b += stockColor.getBlue() * shares;
				totalShares += shares;
			}
		}

		if (totalShares == 0) return new Color(241, 196, 15);

		return new Color(
				Math.round(r / totalShares),
				Math.round(g / totalShares),
				Math.round(b / totalShares)
		);
	}

	/**
	 * Generates a multi-line graph overlaying the holding value (Price x Shares)
	 * of all stocks in a user's portfolio over time, with end-of-line ticker labels.
	 *
	 * @param portfolio A map of stock symbols to the number of shares owned.
	 * @return A byte array containing the PNG image data of the generated chart, or null if generation fails.
	 */
	private byte[] generateHoldingsChart(Map<String, Integer> portfolio) {
		List<String> drawableSymbols = new ArrayList<>();
		int minHistoryLength = Integer.MAX_VALUE;

		// 1. Safely filter for symbols that actually have enough history to be graphed
		for (Map.Entry<String, Integer> entry : portfolio.entrySet()) {
			String symbol = entry.getKey();
			if (entry.getValue() > 0 && marketManager.hasStock(symbol)) {
				List<PricePoint> history = marketManager.getHistory(symbol);
				if (history != null && history.size() >= 2) {
					drawableSymbols.add(symbol);
					minHistoryLength = Math.min(minHistoryLength, history.size());
				}
			}
		}

		// 2. Strict abort if no symbols are drawable or history is missing
		if (drawableSymbols.isEmpty() || minHistoryLength == Integer.MAX_VALUE) {
			return null;
		}

		int width = 850;
		int height = 320;
		int marginLeft = 60;
		int marginRight = 55; // WIDENED to fit the ticker symbols at the end of the lines
		int marginBottom = 40;
		int marginTop = 30;
		int chartWidth = width - marginLeft - marginRight;
		int chartHeight = height - marginTop - marginBottom;

		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g2 = image.createGraphics();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

		g2.setColor(new Color(43, 45, 49));
		g2.fillRect(0, 0, width, height);

		double globalMin = Double.MAX_VALUE;
		double globalMax = 0.01;

		// 3. Determine bounds based on Holdings Value (Price * Shares)
		for (String symbol : drawableSymbols) {
			List<PricePoint> history = marketManager.getHistory(symbol);
			int shares = portfolio.get(symbol);

			for (int i = history.size() - minHistoryLength; i < history.size(); i++) {
				double holdingValue = history.get(i).close() * shares;
				globalMin = Math.min(globalMin, holdingValue);
				globalMax = Math.max(globalMax, holdingValue);
			}
		}

		double margin = (globalMax - globalMin) * 0.05;
		globalMax += margin;
		globalMin = Math.max(0, globalMin - margin);
		double range = Math.max(1, globalMax - globalMin);

		// 4. Draw Y-Axis Grid
		g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
		int gridSteps = 4;
		for (int i = 0; i <= gridSteps; i++) {
			double val = globalMax - (i * (range / gridSteps));
			int y = marginTop + (i * chartHeight / gridSteps);

			Stroke oldStroke = g2.getStroke();
			g2.setStroke(new BasicStroke(1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 0, new float[]{5}, 0));
			g2.setColor(new Color(80, 80, 80));
			g2.drawLine(marginLeft, y, width - marginRight, y);

			g2.setStroke(oldStroke);
			g2.setColor(new Color(180, 180, 180));
			String label = val >= 1000 ? String.format("$%.1fk", val / 1000.0) : String.format("$%.0f", val);
			g2.drawString(label, 10, y + 5);
		}

		// 5. Draw Holdings Lines & Ticker Labels
		long minTime = Long.MAX_VALUE;
		long maxTime = Long.MIN_VALUE;

		for (String symbol : drawableSymbols) {
			List<PricePoint> history = marketManager.getHistory(symbol);
			int shares = portfolio.get(symbol);

			g2.setColor(marketManager.getStockColor(symbol));
			g2.setStroke(new BasicStroke(2.0f));

			int startIndex = history.size() - minHistoryLength;

			minTime = Math.min(minTime, history.get(startIndex).timestamp().toEpochMilli());
			maxTime = Math.max(maxTime, history.get(history.size() - 1).timestamp().toEpochMilli());

			for (int i = 0; i < minHistoryLength - 1; i++) {
				double val1 = history.get(startIndex + i).close() * shares;
				double val2 = history.get(startIndex + i + 1).close() * shares;

				int x1 = marginLeft + (i * chartWidth / (minHistoryLength - 1));
				int y1 = marginTop + chartHeight - (int) ((val1 - globalMin) / range * chartHeight);
				int x2 = marginLeft + ((i + 1) * chartWidth / (minHistoryLength - 1));
				int y2 = marginTop + chartHeight - (int) ((val2 - globalMin) / range * chartHeight);

				g2.drawLine(x1, y1, x2, y2);

				// If we are on the very last segment, draw the ticker label
				if (i == minHistoryLength - 2) {
					g2.setFont(new Font("SansSerif", Font.BOLD, 12));
					// Offset by +6 on X to give it breathing room from the line, +4 on Y to vertically center
					g2.drawString(symbol, x2 + 6, y2 + 4);
				}
			}
		}

		// 6. Draw X-Axis Time Labels
		if (minTime != Long.MAX_VALUE && maxTime != Long.MIN_VALUE) {
			java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("HH:mm");
			g2.setFont(new Font("SansSerif", Font.PLAIN, 12));
			g2.setColor(new Color(180, 180, 180));
			g2.drawString(sdf.format(new java.util.Date(minTime)), marginLeft, height - marginBottom + 20);
			g2.drawString(sdf.format(new java.util.Date(maxTime)), width - marginRight - 35, height - marginBottom + 20);
		}

		g2.dispose();
		try {
			ByteArrayOutputStream baos = new ByteArrayOutputStream();
			ImageIO.write(image, "png", baos);
			return baos.toByteArray();
		} catch (IOException e) {
			return null;
		}
	}
}