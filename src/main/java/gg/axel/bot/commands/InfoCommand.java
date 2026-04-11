package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketManager;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;

public class InfoCommand extends Command {
	public InfoCommand(MarketManager marketManager, DatabaseManager db) {
		super(marketManager, db);
	}

	@Override
	public String getName() {
		return "info";
	}

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		event.reply("Slime Markets is a simple and decently comprehensive live stock market simulation living in Discord.\n\n[Check out the GitHub](https://github.com/greavettey/slimemarkets)").queue();
	}
}
