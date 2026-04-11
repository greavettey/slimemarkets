package gg.axel.bot.commands;

import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketManager;

import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;

public abstract class Command {
	// Protected fields so all child classes can access them directly
	protected final MarketManager marketManager;
	protected final DatabaseManager db;

	public Command(MarketManager marketManager, DatabaseManager db) {
		this.marketManager = marketManager;
		this.db = db;
	}

	/**
	 * The exact string name of the slash command (e.g., "buy", "sell")
	 */
	public abstract String getName();

	/**
	 * The logic to execute when a player uses the command
	 */
	public abstract void execute(SlashCommandInteractionEvent event);
}