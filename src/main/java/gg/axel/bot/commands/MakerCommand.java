package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketManager;
import gg.axel.prediction.PredictionManager;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;

/**
 * Administrative command allowing authorized users to create and resolve custom prediction markets.
 */
public class MakerCommand extends Command {

	private String makerRole;
	private String newsChannel;

	private final PredictionManager predictionManager;

	public MakerCommand(MarketManager mm, DatabaseManager db, PredictionManager pm, String newsChannel, String makerRole) {
		super(mm, db);

		this.makerRole = makerRole;
		this.newsChannel = newsChannel;

		this.predictionManager = pm;
	}

	@Override
	public String getName() { return "maker"; }

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		boolean isAuthorized = event.getMember().getRoles().stream()
				.map(Role::getId)
				.anyMatch(id -> id.equals(makerRole));

		if (!isAuthorized) {
			event.reply("You do not have the required role to manage custom markets.").setEphemeral(true).queue();
			return;
		}

		String sub = event.getSubcommandName();

		if ("create".equals(sub)) {
			String question = event.getOption("question").getAsString();
			double prob = event.getOption("probability").getAsDouble();

			if (prob <= 0.0 || prob >= 1.0) {
				event.reply("Probability must be between 0.01 and 0.99").setEphemeral(true).queue();
				return;
			}

			String id = predictionManager.createCustomMarket(question, prob);
			event.reply(String.format("**Custom Market Created!**\nID: `%s`\nEvent: %s\nInitial Price: $%.2f",
					id, question, prob)).queue();

		} else if ("resolve".equals(sub)) {
			String id = event.getOption("id").getAsString().toUpperCase();
			String outcome = event.getOption("outcome").getAsString().toUpperCase();

			if (!outcome.equals("YES") && !outcome.equals("NO") && !outcome.equals("CANCEL")) {
				event.reply("Outcome must be YES, NO, or CANCEL.").setEphemeral(true).queue();
				return;
			}

			boolean success = predictionManager.resolveCustomMarket(event.getJDA(), newsChannel, id, outcome);

			if (success) {
				event.reply("Market `" + id + "` resolved as **" + outcome + "**. Payouts are being distributed in the news channel!").queue();
			} else {
				event.reply("Failed to resolve. Ensure the ID is correct and it is a custom market (starts with C).").setEphemeral(true).queue();
			}
		}
	}
}