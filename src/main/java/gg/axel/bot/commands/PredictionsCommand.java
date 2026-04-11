package gg.axel.bot.commands;
import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketManager;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;

import java.awt.Color;
import java.util.List;
import java.util.Map;

/**
 * Command to display a user's active prediction bets and recent global resolutions.
 */
public class PredictionsCommand extends Command {

	public PredictionsCommand(MarketManager marketManager, DatabaseManager db) {
		super(marketManager, db);
	}

	@Override
	public String getName() { return "predictions"; }

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		OptionMapping userOption = event.getOption("user");
		User targetUser = userOption != null ? userOption.getAsUser() : event.getUser();
		String discordId = targetUser.getId();

		// Fetch all three datasets from the database
		List<Map<String, Object>> activeBets = db.getUserPredictions(discordId);
		List<Map<String, Object>> pastBets = db.getUserResolvedBets(discordId, 3);
		List<Map<String, String>> recentResolutions = db.getRecentResolutions(5); // Brought this back!

		EmbedBuilder embed = new EmbedBuilder();
		embed.setTitle(event.getUser().getEffectiveName() + "'s Predictions");
		embed.setColor(new Color(114, 137, 218));

		// ==========================================
		// 1. ACTIVE PORTFOLIO LIABILITIES
		// ==========================================
		if (activeBets.isEmpty()) {
			embed.setDescription("*You have no active wagers. Use `/predict list` to find markets.*");
		} else {
			StringBuilder betsList = new StringBuilder();

			for (Map<String, Object> bet : activeBets) {
				String shortId = (String) bet.get("short_id");
				String question = (String) bet.get("question");
				String position = (String) bet.get("position");
				double wager = (Double) bet.get("wager");
				double shares = (Double) bet.get("shares");
				double yesPrice = (Double) bet.get("yes_price");

				double currentProbPrice = position.equals("YES") ? yesPrice : (1.0 - yesPrice);
				double currentValue = shares * currentProbPrice;

				if (question.length() > 50) question = question.substring(0, 47) + "...";

				betsList.append(String.format("`%s` **%s**\n", shortId, question));
				betsList.append(String.format("↳ Position: **%s** | Wager: $%,.2f | Est. Value: **$%,.2f**\n\n",
						position, wager, currentValue));
			}
			embed.setDescription(betsList.toString());
		}

		// ==========================================
		// 2. PERSONAL PAST PERFORMANCE
		// ==========================================
		StringBuilder historyList = new StringBuilder();
		if (pastBets.isEmpty()) {
			historyList.append("*No past wagers found.*");
		} else {
			for (Map<String, Object> past : pastBets) {
				String question = (String) past.get("question");
				String position = (String) past.get("position");
				String resolution = (String) past.get("resolution");
				double wager = (Double) past.get("wager");
				double payout = (Double) past.get("payout");

				double net = payout - wager;
				String netString = net >= 0 ? String.format("+$%.2f", net) : String.format("-$%.2f", Math.abs(net));

				String emoji = "➖";
				if (resolution.equals(position)) emoji = "✅";
				else if (resolution.equals("YES") || resolution.equals("NO")) emoji = "❌";

				if (question.length() > 40) question = question.substring(0, 37) + "...";

				historyList.append(String.format("%s `%s` %s (Resolved: **%s**)\n",
						emoji, past.get("short_id"), question, resolution));
				historyList.append(String.format("↳ Predicted: %s | Payout: $%.2f | Net: **%s**\n\n",
						position, payout, netString));
			}
		}
		embed.addField("Your Past Performance (Last 3)", historyList.toString(), false);

		// ==========================================
		// 3. GLOBAL RECENT RESOLUTIONS
		// ==========================================
		StringBuilder resList = new StringBuilder();
		if (recentResolutions.isEmpty()) {
			resList.append("*No markets have resolved recently.*");
		} else {
			for (Map<String, String> res : recentResolutions) {
				String resVal = res.get("resolution");
				String emoji = resVal.equals("YES") ? "🟢" : (resVal.equals("NO") ? "🔴" : "⚪");

				String question = res.get("question");
				if (question.length() > 45) question = question.substring(0, 42) + "...";

				resList.append(String.format("%s `%s` %s (Result: **%s**)\n",
						emoji, res.get("short_id"), question, resVal));
			}
		}
		embed.addField("Global Market News (Last 5)", resList.toString(), false);

		embed.setTimestamp(java.time.Instant.now());

		event.replyEmbeds(embed.build()).queue();
	}
}