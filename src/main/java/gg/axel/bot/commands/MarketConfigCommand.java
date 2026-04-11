package gg.axel.bot.commands;

import gg.axel.market.MarketConfig;
import gg.axel.util.Config;
import gg.axel.database.DatabaseManager;
import gg.axel.market.MarketManager;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;

import java.util.List;
import java.util.Set;

public class MarketConfigCommand extends Command {
	private final Config.MarketSettings settings;
	private final String owner;

	public MarketConfigCommand(MarketManager marketManager, DatabaseManager db, Config.MarketSettings settings, String owner) {
		super(marketManager, db);
		this.settings = settings;
		this.owner = owner;
	}

	@Override
	public String getName() {
		return "marketconfig";
	}

	@Override
	public void execute(SlashCommandInteractionEvent event) {
		String sub = event.getSubcommandName();

		if ("view".equals(sub)) {
			handleView(event);
		} else if ("reload".equals(sub)) {
			if (!event.getUser().getId().equals(owner)) {
				event.reply("Unauthorized.").setEphemeral(true).queue();
				return;
			}
			handleReload(event);
		}
	}

	private void handleView(SlashCommandInteractionEvent event) {
		OptionMapping symbolOption = event.getOption("symbol");

		if (symbolOption != null) {
			// View specific symbol config
			String symbol = symbolOption.getAsString().toUpperCase();

			if (!marketManager.hasStock(symbol)) {
				event.reply("Unknown market symbol: `" + symbol + "`").setEphemeral(true).queue();
				return;
			}

			// Grab the specific config from the manager
			MarketConfig config = marketManager.getConfig(symbol);

			StringBuilder sb = new StringBuilder();
			sb.append("```yaml\n");
			sb.append(symbol).append(":\n");
			sb.append(String.format("  initialPrice: %.2f\n", config.initialPrice()));
			sb.append(String.format("  volatility: %.4f\n", config.volatility()));
			sb.append(String.format("  trend: %.4f\n", config.trend()));
			sb.append(String.format("  minPrice: %.2f\n", config.minPrice()));
			sb.append(String.format("  maxPrice: %.2f\n", config.maxPrice()));
			sb.append(String.format("  avgVolume: %d\n", config.avgVolume()));
			sb.append(String.format("  volumeVariability: %.2f\n", config.volumeVariability()));
			sb.append(String.format("  meanReversionRange: %.2f\n", config.meanReversionRange()));
			sb.append(String.format("  microNoise: %.2f\n", config.microNoise()));
			sb.append(String.format("  eventMultiplier: %.2f\n", config.eventMultiplier()));
			sb.append("```");

			event.reply(sb.toString()).queue();

		} else {
			// View global config and symbol list
			StringBuilder sb = new StringBuilder();
			sb.append("```yaml\n");
			sb.append("global_settings:\n");
			sb.append(String.format("  meanReversionStrength: %.2f\n", settings.getMeanReversionStrength()));
			sb.append(String.format("  microNoiseFactor: %.2f\n", settings.getMicroNoiseFactor()));
			sb.append(String.format("  eventDecayDivisor: %.2f\n", settings.getEventDecayDivisor()));
			sb.append(String.format("  globalEventFrequency: %d\n\n", settings.getGlobalEventFrequency()));

			// Fetch and format all available symbols as a YAML array
			Set<String> symbols = marketManager.getAllSymbols();
			sb.append("available_symbols: [");
			sb.append(String.join(", ", symbols));
			sb.append("]\n");
			sb.append("```");

			event.reply(sb.toString()).queue();
		}
	}

	private void handleReload(SlashCommandInteractionEvent event) {
		event.deferReply().setEphemeral(true).queue();
		List<String> changes = marketManager.loadMarketsFromYaml("markets.yml");

		if (changes.isEmpty()) {
			event.getHook().sendMessage("**Engine Reload Complete.**\nNo parameter changes were detected in the configuration file.").queue();
			return;
		}

		StringBuilder sb = new StringBuilder();
		sb.append("**Engine Reload Complete.**\n\nThe following parameters were hot-swapped:\n");
		sb.append("```ansi\n");

		for (String change : changes) {
			if (sb.length() + change.length() > 1900) {
				sb.append("\n\u001B[33m...and more changes. Check console for full list.\u001B[0m");
				break;
			}
			sb.append(change).append("\n");
		}
		sb.append("```");

		event.getHook().sendMessage(sb.toString()).queue();
	}
}