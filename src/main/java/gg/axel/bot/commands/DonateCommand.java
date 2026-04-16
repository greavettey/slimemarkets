package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;


import gg.axel.market.MarketManager;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;

/**
 * Command allowing users to transfer liquid cash or stock shares to other users.
 */
public class DonateCommand extends Command {

	public DonateCommand(MarketManager marketManager, DatabaseManager db) {
		super(marketManager, db);
	}

	@Override
	public String getName() { return "donate"; }

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		String sub = event.getSubcommandName();
		User target = event.getOption("user").getAsUser();
		String donorId = event.getUser().getId();
		String targetId = target.getId();

		// 1. Safety Check: No self-donations
		if (donorId.equals(targetId)) {
			event.reply("You cannot donate to yourself.").setEphemeral(true).queue();
			return;
		}

		// 2. Handle Cash Donations
		if ("liquidity".equals(sub)) {
			double amount = event.getOption("amount").getAsDouble();

			if (amount <= 0) {
				event.reply("Amount must be greater than zero.").setEphemeral(true).queue();
				return;
			}

			double currentBalance = db.getBalance(donorId);
			if (currentBalance < amount) {
				event.reply(String.format("Insufficient funds. You only have **$%.2f**.", currentBalance)).setEphemeral(true).queue();
				return;
			}

			// Execute Transaction
			db.updateBalance(donorId, currentBalance - amount);
			db.updateBalance(targetId, db.getBalance(targetId) + amount);

			event.reply(String.format("**Donation Successful!**\nYou transferred **$%,.2f** to %s.", amount, target.getAsMention())).queue();

		}
		// 3. Handle Share Donations
		else if ("stock".equals(sub)) {
			long amount = event.getOption("amount").getAsLong();
			String symbol = event.getOption("symbol").getAsString().toUpperCase();

			if (amount <= 0) {
				event.reply("Amount must be greater than zero.").setEphemeral(true).queue();
				return;
			}

			long currentShares = db.getShares(donorId, symbol);
			if (currentShares < amount) {
				event.reply(String.format("Insufficient shares. You only have **%d** shares of `%s`.", currentShares, symbol)).setEphemeral(true).queue();
				return;
			}

			// Execute Transaction
			db.removeShares(donorId, symbol, amount);
			db.buyShares(targetId, symbol, amount);

			event.reply(String.format("**Share Transfer Successful!**\nYou transferred **%d** shares of `%s` to %s.", amount, symbol, target.getAsMention())).queue();
		}
	}
}