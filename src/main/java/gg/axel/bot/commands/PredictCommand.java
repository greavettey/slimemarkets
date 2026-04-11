package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketManager;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;

import java.awt.Color;
import java.util.List;
import java.util.Map;

public class PredictCommand extends Command {

	public PredictCommand(MarketManager marketManager, DatabaseManager db) {
		super(marketManager, db);
	}

	@Override
	public String getName() { return "predict"; }

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		// Depending on your CommandDeployer, you can either keep checking for the 'list' subcommand
		// or just execute the list generation immediately when someone types /predict

		List<Map<String, Object>> markets = db.getActiveMarkets();

		EmbedBuilder embed = new EmbedBuilder();
		embed.setTitle("Slime Prediction Markets");
		embed.setColor(new Color(114, 137, 218));

		StringBuilder table = new StringBuilder();
		table.append("```\n");
		table.append(String.format("%-4s | %-5s | %-5s | %s\n", "ID", "YES", "NO", "MARKET"));
		table.append("--------------------------------------------------\n");

		for (Map<String, Object> m : markets) {
			String shortId = (String) m.get("short_id");
			double yesPrice = (Double) m.get("yes_price");
			double noPrice = 1.0 - yesPrice;
			String question = (String) m.get("question");

			if (question.length() > 30) question = question.substring(0, 27) + "...";

			table.append(String.format("%-4s | $%.2f | $%.2f | %s\n",
					shortId, yesPrice, noPrice, question));
		}
		table.append("```");

		// Updated instructional text to point to the new /buy command
		embed.setDescription("Use `/buy prediction <id>` to place a wager on real-world events.\n" + table.toString());
		event.replyEmbeds(embed.build()).queue();
	}
}