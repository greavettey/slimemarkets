package gg.axel.bot;

import gg.axel.prediction.PredictionManager;
import gg.axel.util.Config;
import gg.axel.database.DatabaseManager;
import gg.axel.bot.commands.*;

import gg.axel.market.MarketManager;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import java.util.HashMap;
import java.util.Map;

public class CommandManager extends ListenerAdapter {
	private final Map<String, Command> commandRegistry = new HashMap<>();

	private final DatabaseManager db;

	public CommandManager(MarketManager marketManager, DatabaseManager db, PredictionManager predictionManager, Config config) {
		this.db = db;

		registerCommand(new BuyCommand(marketManager, db));
		registerCommand(new SellCommand(marketManager, db));
		registerCommand(new MarketConfigCommand(marketManager, db, config.getMarketSettings(), config.getOwner()));
		registerCommand(new InspectCommand(marketManager, db, predictionManager));
		registerCommand(new EventsCommand(marketManager, db));
		registerCommand(new NetworthCommand(marketManager, db));
		registerCommand(new MarketCommand(marketManager, db));
		registerCommand(new InjectCommand(marketManager, db, config.getOwner()));
		registerCommand(new LeaderboardCommand(marketManager, db));
		registerCommand(new PredictCommand(marketManager, db));
		registerCommand(new PredictionsCommand(marketManager, db));
		registerCommand(new MakerCommand(marketManager, db, predictionManager, config.getNewsChannel(), config.getMakerRole()));
		registerCommand(new DonateCommand(marketManager, db));
		registerCommand(new InfoCommand(marketManager, db));
	}

	private void registerCommand(Command command) {
		commandRegistry.put(command.getName(), command);
	}

	@Override
	public void onSlashCommandInteraction(SlashCommandInteractionEvent event) {
		Command command = commandRegistry.get(event.getName());

		if (command != null) {
			db.cacheUsername(event.getUser().getId(), event.getUser().getEffectiveName());
			command.execute(event);
		} else {
			event.reply("Unknown command.").setEphemeral(true).queue();
		}
	}
}