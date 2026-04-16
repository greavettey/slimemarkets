package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketManager;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;

import java.util.List;
import java.util.Map;

public class BuyCommand extends Command {

	public BuyCommand(MarketManager marketManager, DatabaseManager db) {
		super(marketManager, db);
	}

	@Override
	public String getName() {
		return "buy";
	}

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		String sub = event.getSubcommandName();

		if ("stock".equals(sub)) {
			handleStockBuy(event);
		} else if ("prediction".equals(sub)) {
			handlePredictionBuy(event);
		} else {
			event.reply("Unknown subcommand.").setEphemeral(true).queue();
		}
	}

	private void handleStockBuy(SlashCommandInteractionEvent event) {
		String discordId = event.getUser().getId();
		String symbol = event.getOption("symbol").getAsString().toUpperCase();
		long quantity = event.getOption("quantity").getAsLong();

		if (quantity <= 0) {
			event.reply("You must buy at least 1 share.").setEphemeral(true).queue();
			return;
		}

		if (symbol.startsWith("_") || !marketManager.hasStock(symbol)) {
			event.reply("There is no stock listed under the symbol '" + symbol + "'.").setEphemeral(true).queue();
			return;
		}

		double price = marketManager.getPrice(symbol);
		double totalCost = price * quantity;
		if (!Double.isFinite(totalCost)) {
			event.reply("That purchase is too large to price safely.").setEphemeral(true).queue();
			return;
		}
		double balance = db.getBalance(discordId);

		if (balance >= totalCost) {
			db.updateBalance(discordId, balance - totalCost);
			db.buyShares(discordId, symbol, quantity);

			event.reply(String.format("**Transaction Complete.** You bought %d shares of %s for $%,.2f. Remaining liquidity: $%,.2f", quantity, symbol, totalCost, balance-totalCost)).queue();
		} else {
			event.reply(String.format("**Insufficient Funds.** That costs $%,.2f, but you only have $%,.2f.", totalCost, balance)).setEphemeral(true).queue();
		}
	}

	private void handlePredictionBuy(SlashCommandInteractionEvent event) {
		String shortId = event.getOption("id").getAsString().toUpperCase();
		String position = event.getOption("position").getAsString().toUpperCase();
		double amount = event.getOption("amount").getAsDouble();
		String discordId = event.getUser().getId();

		if (!position.equals("YES") && !position.equals("NO")) {
			event.reply("Position must be exactly 'YES' or 'NO'.").setEphemeral(true).queue();
			return;
		}

		if (db.getBalance(discordId) < amount) {
			event.reply("Insufficient liquid funds.").setEphemeral(true).queue();
			return;
		}

		List<Map<String, Object>> markets = db.getActiveMarkets();
		Map<String, Object> targetMarket = markets.stream()
				.filter(m -> m.get("short_id").equals(shortId))
				.findFirst()
				.orElse(null);

		if (targetMarket == null) {
			event.reply("Market ID not found.").setEphemeral(true).queue();
			return;
		}

		double yesPrice = (Double) targetMarket.get("yes_price");
		double buyPrice = position.equals("YES") ? yesPrice : (1.0 - yesPrice);
		double shares = amount / buyPrice;

		db.injectLiquidity(discordId, -amount);
		db.placeBet(discordId, shortId, (String) targetMarket.get("manifold_id"), position, amount, shares);

		event.reply(String.format("**Wager Placed.** Bought %,.2f shares of **%s** on %s for $%,.2f.",
				amount, position, shortId, amount)).queue();
	}
}