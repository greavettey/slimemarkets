package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketEvent;
import gg.axel.market.MarketManager;
import gg.axel.market.PricePoint;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.utils.FileUpload;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.List;

public class MarketCommand extends Command {

	public MarketCommand(MarketManager marketManager, DatabaseManager db) {
		super(marketManager, db);
	}

	@Override
	public String getName() {
		return "market";
	}

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		List<PricePoint> history = marketManager.getIndexHistory();

		if (history.size() < 2) {
			event.reply("Market Index is warming up... try again in a few moments.").setEphemeral(true).queue();
			return;
		}

		List<Double> indexPrices = history.stream().map(PricePoint::close).toList();

		Instant start = history.getFirst().timestamp();
		Instant end = history.getLast().timestamp();

		List<MarketEvent> globalEvents = marketManager.getGlobalEvents(start);

		byte[] chartBytes = generateMarketIndexChart(indexPrices, globalEvents, start, end);

		double current = indexPrices.getLast();
		double previous = indexPrices.getFirst();

		EmbedBuilder embed = new EmbedBuilder();
		embed.setTitle("Slime Market Report");
		embed.setDescription("Market State: **" + (current >= previous ? "↑ BULLISH" : " ↓BEARISH") + String.format("**\nIndex Value: **$%.2f**", current));
		embed.setColor((current >= previous ? Color.GREEN : Color.RED));
		embed.setTimestamp(Instant.now());

		embed.setImage("attachment://market_index.png");

		Map<String, List<String>> sectorGroups = new TreeMap<>();
		for (String symbol : marketManager.getMarketsAsIterable()) {
			if (symbol.startsWith("_")) continue;
			sectorGroups.computeIfAbsent(marketManager.getSectorName(symbol), k -> new ArrayList<>()).add(symbol);
		}

		for (Map.Entry<String, List<String>> entry : sectorGroups.entrySet()) {
			StringBuilder sb = new StringBuilder();
			for (String symbol : entry.getValue()) {
				double ncurrent = marketManager.getPrice(symbol);
				double past = marketManager.getPriceTicksAgo(symbol, 10);

				// Select Emoji
				String trendEmoji = "↔";
				if (ncurrent > past) trendEmoji = "↑";
				else if (ncurrent < past) trendEmoji = "↓";

				long volume = marketManager.get24HourVolume(symbol);
				sb.append(String.format("%s `%s` **$%.2f** | %s\n", trendEmoji, symbol, ncurrent, formatVolume(volume)));
			}
			embed.addField(entry.getKey(), sb.toString(), true);
		}

		if(embed.getFields().size() % 2 != 0) embed.addBlankField(true);

		event.replyEmbeds(embed.build())
				.addFiles(FileUpload.fromData(chartBytes, "market_index.png"))
				.queue();
	}

	/**
	 * Formats large numbers into readable strings like 1.2M or 500K.
	 */
	private String formatVolume(long volume) {
		if (volume < 1000) return String.valueOf(volume);
		if (volume < 1000000) return String.format("%.1fK", volume / 1000.0);
		return String.format("%.1fM", volume / 1000000.0);
	}

	private byte[] generateMarketIndexChart(List<Double> indexHistory, List<MarketEvent> events, Instant start, Instant end) {
		int width = 800;
		int height = 250; // Taller than before to fit text
		int marginLeft = 20;
		int marginRight = 20;
		int marginBottom = 40;
		int marginTop = 10;

		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g2 = image.createGraphics();
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

		// Background
		g2.setColor(new Color(43, 45, 49));
		g2.fillRect(0, 0, width, height);

		int chartWidth = width - marginLeft - marginRight;
		int chartHeight = height - marginTop - marginBottom;

		double min = Collections.min(indexHistory);
		double max = Collections.max(indexHistory);
		double range = Math.max(1, max - min);

		// --- 1. DRAW TIME LABELS (X-AXIS) ---
		g2.setFont(new Font("SansSerif", Font.PLAIN, 11));
		g2.setColor(new Color(150, 150, 150));
		java.time.format.DateTimeFormatter formatter = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd | h:mm a");

		String startStr = start.atZone(java.time.ZoneId.systemDefault()).format(formatter);
		g2.drawString(startStr, marginLeft, height - 15);

		String endStr = end.atZone(java.time.ZoneId.systemDefault()).format(formatter);
		int endWidth = g2.getFontMetrics().stringWidth(endStr);
		g2.drawString(endStr, width - marginRight - endWidth, height - 15);

		// --- 2. DRAW INDEX TRENDLINE ---
		for (int i = 0; i < indexHistory.size() - 1; i++) {
			int x1 = marginLeft + (i * chartWidth / (indexHistory.size() - 1));
			int y1 = marginTop + chartHeight - (int) ((indexHistory.get(i) - min) / range * chartHeight);
			int x2 = marginLeft + ((i + 1) * chartWidth / (indexHistory.size() - 1));
			int y2 = marginTop + chartHeight - (int) ((indexHistory.get(i + 1) - min) / range * chartHeight);

			g2.setColor(indexHistory.get(i+1) >= indexHistory.get(i) ? new Color(87, 242, 135) : new Color(255, 0, 51));
			g2.setStroke(new BasicStroke(2.5f));
			g2.drawLine(x1, y1, x2, y2);
		}

		// --- 3. DRAW GLOBAL EVENT MARKERS ---
		long startMs = start.toEpochMilli();
		long windowMs = Math.max(1, end.toEpochMilli() - startMs);

		for (MarketEvent event : events) {
			long eventMs = event.timestamp().toEpochMilli();
			int eventX = marginLeft + (int) (((double)(eventMs - startMs) / windowMs) * chartWidth);

			// Gold dashed line for the event
			g2.setColor(new Color(254, 231, 92, 80));
			g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{4f}, 0f));
			g2.drawLine(eventX, marginTop, eventX, marginTop + chartHeight);

			// Triangle marker
			g2.setColor(new Color(254, 231, 92));
			g2.fillPolygon(new int[]{eventX, eventX - 4, eventX + 4}, new int[]{marginTop + chartHeight, marginTop + chartHeight + 6, marginTop + chartHeight + 6}, 3);
		}

		g2.dispose();
		try {
			ByteArrayOutputStream baos = new ByteArrayOutputStream();
			ImageIO.write(image, "png", baos);
			return baos.toByteArray();
		} catch (IOException e) { return null; }
	}
}