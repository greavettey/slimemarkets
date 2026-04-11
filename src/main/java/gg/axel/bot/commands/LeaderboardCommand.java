package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketManager;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import java.awt.Color;
import java.util.*;

public class LeaderboardCommand extends Command {
	public LeaderboardCommand(MarketManager marketManager, DatabaseManager db) {
		super(marketManager, db);
	}

	@Override
	public String getName() { return "leaderboard"; }

	private record Entry(String id, double netWorth, int shares) implements Comparable<Entry> {
		@Override
		public int compareTo(Entry o) { return Double.compare(o.netWorth, this.netWorth); }
	}

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		// Fetch top 10 richest users directly from the database
		List<Map<String, Object>> leaders = db.getNetworthLeaderboard(10);

		EmbedBuilder embed = new EmbedBuilder();
		embed.setTitle("Top Slimers");
		embed.setColor(new Color(255, 215, 0)); // Gold

		StringBuilder sb = new StringBuilder();
		int rank = 1;

		for (Map<String, Object> leader : leaders) {
			String name = (String) leader.get("username");
			if (name == null || name.isEmpty()) {
				// Fallback for old database entries that haven't been cached yet
				String id = (String) leader.get("discord_id");
				name = "User " + id.substring(id.length() - 4);
			}

			double balance = (Double) leader.get("balance");

			String medal = rank == 1 ? "🥇" : rank == 2 ? "🥈" : rank == 3 ? "🥉" : rank + ".";
			sb.append(String.format("%s **%s**: $%,.2f\n", medal, name, balance));
			rank++;
		}

		embed.setDescription(sb.toString());
		event.replyEmbeds(embed.build()).queue();
	}
}