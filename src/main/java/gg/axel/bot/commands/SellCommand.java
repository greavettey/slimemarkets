package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketManager;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;

import java.util.Map;

public class SellCommand extends Command {

	public SellCommand(MarketManager marketManager, DatabaseManager db) {
		super(marketManager, db);
	}

	@Override
	public String getName() {
		return "sell";
	}

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		String sub = event.getSubcommandName();

		if ("stock".equals(sub)) {
			handleStockSell(event);
		} else if ("prediction".equals(sub)) {
			handlePredictionSell(event);
		} else {
			event.reply("Unknown subcommand.").setEphemeral(true).queue();
		}
	}

	private void handleStockSell(SlashCommandInteractionEvent event) {
		String discordId = event.getUser().getId();
		String symbol = event.getOption("symbol").getAsString().toUpperCase();
		long quantityToSell = event.getOption("quantity").getAsLong();

		if (quantityToSell <= 0) {
			event.reply("You must sell at least 1 share.").setEphemeral(true).queue();
			return;
		}

		long sharesOwned = db.getShares(discordId, symbol);

		if (sharesOwned >= quantityToSell) {
			double price = marketManager.getPrice(symbol);
			double totalRevenue = price * quantityToSell;
			double balance = db.getBalance(discordId);

			// Transaction success! Update SQLite.
			db.updateBalance(discordId, balance + totalRevenue);
			db.removeShares(discordId, symbol, quantityToSell);

			event.reply(String.format("**Sale Complete.**\nYou sold %d shares of %s for $%,.2f.\nNew Balance: **$%,.2f**", quantityToSell, symbol, totalRevenue, (balance + totalRevenue))).queue();
		} else {
			event.reply(String.format("**Not Enough Shares.** You are trying to sell %d shares, but you only own %d.", quantityToSell, sharesOwned)).setEphemeral(true).queue();
		}
	}

	private void handlePredictionSell(SlashCommandInteractionEvent event) {
		String discordId = event.getUser().getId();
		String shortId = event.getOption("id").getAsString().toUpperCase();
		String position = event.getOption("position").getAsString().toUpperCase();
		double sharesToSell = event.getOption("shares").getAsDouble();

		if (sharesToSell <= 0) {
			event.reply("You must sell a positive amount of shares.").setEphemeral(true).queue();
			return;
		}

		if (!position.equals("YES") && !position.equals("NO")) {
			event.reply("Position must be YES or NO.").setEphemeral(true).queue();
			return;
		}

		// 2. Gatekeeper Checks
		Double yesPrice = db.getActiveMarketYesPrice(shortId);
		if (yesPrice == null) {
			event.reply("Market `" + shortId + "` does not exist or has already resolved.").setEphemeral(true).queue();
			return;
		}

		Map<String, Object> bet = db.getSpecificBet(discordId, shortId, position);
		if (bet == null) {
			event.reply("You do not own any " + position + " shares in market `" + shortId + "`.").setEphemeral(true).queue();
			return;
		}

		double ownedShares = (Double) bet.get("shares");
		double originalWager = (Double) bet.get("wager");

		if (sharesToSell > ownedShares) {
			event.reply(String.format("You only own **%,.2f** shares of %s.", ownedShares, position)).setEphemeral(true).queue();
			return;
		}

		// 3. The Math
		double currentShareValue = position.equals("YES") ? yesPrice : (1.0 - yesPrice);
		double payout = sharesToSell * currentShareValue;

		// Proportionally reduce original wager
		double percentageSold = sharesToSell / ownedShares;
		double wagerToRemove = originalWager * percentageSold;

		// Realized profit/loss
		double netProfit = payout - wagerToRemove;
		String profitStr = netProfit >= 0 ? String.format("+$%,.2f", netProfit) : String.format("-$%,.2f", Math.abs(netProfit));

		// 4. Execution
		db.reduceBet(discordId, shortId, position, sharesToSell, wagerToRemove);
		db.injectLiquidity(discordId, payout);

		// 5. Success Message
		String message = String.format(
				"**Sale Executed.**\nYou sold **%,.2f** `%s` shares for **$%,.2f**.\nRealized P/L: **%s**",
				sharesToSell, position, payout, profitStr
		);
		event.reply(message).queue();
	}
}