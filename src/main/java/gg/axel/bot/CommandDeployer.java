package gg.axel.bot;

import gg.axel.util.Config;
import gg.axel.util.ConfigLoader;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import net.dv8tion.jda.api.requests.restaction.CommandListUpdateAction;

/**
 * Deploys commands to Discord.
 * Using with the "global" argument (or ommitting arguments) will deploy to all servers (can take up to one hour).
 * Using with the "dev" argument will deploy to the development server specified in config.yml.
 *
 * @author Axel Greavette
 * @version 04-10-2026
 */
public class CommandDeployer {
	public static void main(String[] args) {
		System.out.println("Loading configuration...");
		Config config = ConfigLoader.loadConfig("config.yml");

		try {
			System.out.println("Connecting to Discord for Command Deployment...");
			JDA jda = JDABuilder.createDefault(config.getToken()).build();
			jda.awaitReady();

			System.out.println("Building slash command definitions...");

			CommandListUpdateAction commands;

			if (args.length > 0) {
				if(args[0].equalsIgnoreCase("global")) {
					System.out.println("Deploying to all servers...");
					commands = jda.updateCommands();
				} else if (args[0].equalsIgnoreCase("dev")) {
					System.out.println("Deploying to development server...");
					commands = jda.getGuildById(config.getDevelopmentServer()).updateCommands();
				} else {
					commands = jda.updateCommands();
				}
			} else {
				commands = jda.updateCommands();
			}

			commands.addCommands(
					Commands.slash("market", "View the live stock market prices and news"),
					Commands.slash("predictions", "View active and past predictions")
							.addOption(OptionType.USER, "user", "The user to inspect", false),
					Commands.slash("networth", "View total wealth and portfolio")
							.addOption(OptionType.USER, "user", "The user to inspect", false),
					Commands.slash("marketconfig", "View and reload current market simulation engine variables")
							.addSubcommands(
									new SubcommandData("view", "View global simulation parameters or a specific asset's config")
											.addOption(OptionType.STRING, "symbol", "The ticker symbol to inspect (optional)", false),
									new SubcommandData("reload", "Reload all market simulation engine variables")
							),
					Commands.slash("events", "Check recent market events."),

					Commands.slash("buy", "Buy stocks or prediction market shares")
							.addSubcommands(
									new SubcommandData("stock", "Buy shares of a listed stock or crypto")
											.addOption(OptionType.STRING, "symbol", "The ticker symbol (e.g., BTC, XAU)", true)
											.addOption(OptionType.INTEGER, "quantity", "Number of shares to buy", true),
									new SubcommandData("prediction", "Wager on a prediction market")
											.addOption(OptionType.STRING, "id", "The market ID (e.g., M5)", true)
											.addOption(OptionType.STRING, "position", "YES or NO", true)
											.addOption(OptionType.NUMBER, "amount", "The total cash amount to wager", true)
							),

					Commands.slash("sell", "Sell stocks or prediction market shares")
							.addSubcommands(
									new SubcommandData("stock", "Sell your owned stock shares")
											.addOption(OptionType.STRING, "symbol", "The ticker symbol (e.g., BTC, XAU)", true)
											.addOption(OptionType.INTEGER, "quantity", "Number of shares to sell", true),
									new SubcommandData("prediction", "Sell your active prediction shares")
											.addOption(OptionType.STRING, "id", "The market ID (e.g., M5)", true)
											.addOption(OptionType.STRING, "position", "YES or NO", true)
											.addOption(OptionType.NUMBER, "shares", "The number of shares to sell", true)
							),
					Commands.slash("inspect", "View detailed statistics and a trendline for a stock")
							.addOption(OptionType.STRING, "symbol", "The stock ticker (e.g. CTEC)", true),
					Commands.slash("inject", "OWNER ONLY: Inject assets into the economy")
							.addSubcommands(
									new SubcommandData("liquid", "Inject cash into a user's balance")
											.addOption(OptionType.USER, "user", "The recipient", true)
											.addOption(OptionType.NUMBER, "amount", "Amount of cash to add", true),
									new SubcommandData("shares", "Inject stock shares into a user's portfolio")
											.addOption(OptionType.USER, "user", "The recipient", true)
											.addOption(OptionType.STRING, "symbol", "The stock ticker", true)
											.addOption(OptionType.INTEGER, "quantity", "Number of shares to add", true)
							),
					Commands.slash("leaderboard", "View the top 10 wealthiest users by total networth"),
					Commands.slash("predict", "List all active global prediction markets"),
					Commands.slash("maker", "Manage custom prediction markets")
							.addSubcommands(
									new SubcommandData("create", "Create a new local market")
											.addOption(OptionType.STRING, "question", "The event description", true)
											.addOption(OptionType.NUMBER, "probability", "Starting price (0.01 to 0.99)", true),
									new SubcommandData("resolve", "Resolve a local market and pay out winners")
											.addOption(OptionType.STRING, "id", "The market ID (e.g., C1)", true)
											.addOption(OptionType.STRING, "outcome", "YES, NO, or CANCEL", true)
							),
					Commands.slash("donate", "Donate cash or shares to another user. Good for a tax write-off.")
							.addSubcommands(
									new SubcommandData("liquidity", "Send liquid cash to a user")
											.addOption(OptionType.USER, "user", "The recipient of the funds", true)
											.addOption(OptionType.NUMBER, "amount", "The amount of cash to send", true),

									new SubcommandData("stock", "Transfer stock shares to a user")
											.addOption(OptionType.USER, "user", "The recipient of the shares", true)
											.addOption(OptionType.INTEGER, "amount", "The number of shares to send", true)
											.addOption(OptionType.STRING, "symbol", "The stock/crypto ticker symbol (e.g., BTC, XAU)", true)
							),
					Commands.slash("info", "Some cool information about the bot.")
					);

			System.out.println("Pushing commands to Discord API...");

			// Queue the action and define what happens on success or failure
			commands.queue(
					success -> {
						System.out.println("[SUCCESS] Commands successfully deployed!");
						System.exit(0); // Kill the script once finished
					},
					error -> {
						System.err.println("[ERROR] Failed to deploy commands.");
						error.printStackTrace();
						System.exit(1); // Kill the script with an error code
					}
			);

		} catch (InterruptedException e) {
			e.printStackTrace();
		}
	}
}