package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketManager;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.entities.User;

public class InjectCommand extends Command {

	String owner;

	public InjectCommand(MarketManager mm, DatabaseManager db, String owner) {
		this.owner = owner;
		super(mm, db); }

	@Override
	public String getName() { return "inject"; }

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		if (!event.getUser().getId().equals(owner)) {
			event.reply("Unauthorized.").setEphemeral(true).queue();
			return;
		}

		String sub = event.getSubcommandName();
		User target = event.getOption("user").getAsUser();

		if ("liquid".equals(sub)) {
			double amount = event.getOption("amount").getAsDouble();
			db.injectLiquidity(target.getId(), amount);
			event.reply(String.format("Injected **$%,.2f** into %s's account.", amount, target.getAsMention())).queue();
		} else if ("shares".equals(sub)) {
			String symbol = event.getOption("symbol").getAsString().toUpperCase();
			long qty = event.getOption("quantity").getAsLong();

			if (!marketManager.hasStock(symbol)) {
				event.reply("Invalid ticker symbol.").setEphemeral(true).queue();
				return;
			}

			db.injectShares(target.getId(), symbol, qty);
			event.reply(String.format("Injected **%d shares** of **%s** into %s's portfolio.", qty, symbol, target.getAsMention())).queue();
		}
	}
}