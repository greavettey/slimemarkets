package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketEvent;
import gg.axel.market.MarketManager;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;

import java.awt.*;
import java.time.Instant;
import java.util.List;

public class EventsCommand extends Command {
	public EventsCommand(MarketManager mm, DatabaseManager db) { super(mm, db); }

	@Override
	public String getName() { return "events"; }

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		List<MarketEvent> news = marketManager.getRecentGlobalNews(10);

		EmbedBuilder embed = new EmbedBuilder();
		embed.setTitle("Slime Financial News");
		embed.setColor(new Color(254, 231, 92)); // News Gold
		embed.setTimestamp(Instant.now());

		if (news.isEmpty()) {
			embed.setDescription("*The markets are currently quiet. No major news reported recently.*");
		} else {
			StringBuilder sb = new StringBuilder();
			for (MarketEvent me : news) {
				// Get the exact duration in seconds
				long secondsAgo = java.time.Duration.between(me.timestamp(), Instant.now()).getSeconds();
				String timeLabel;

				if (secondsAgo < 0) {
					// Safety catch if your simulation clock drifts slightly ahead of real-time
					timeLabel = "Just now";
				} else if (secondsAgo < 60) {
					timeLabel = secondsAgo + "s ago";
				} else if (secondsAgo < 3600) {
					timeLabel = (secondsAgo / 60) + "m ago";
				} else {
					timeLabel = (secondsAgo / 3600) + "h ago";
				}

				sb.append(String.format("**[%s]** %s\n\n", timeLabel, me.description()));
			}
			embed.setDescription(sb.toString());
		}

		event.replyEmbeds(embed.build()).queue();
	}
}