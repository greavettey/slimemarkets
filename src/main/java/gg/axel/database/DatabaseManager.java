package gg.axel.database;

import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Helper class to manage any and all database interactions. It probably needs to be redone at some point.
 */
public class DatabaseManager {
	private static String URL;
	private static final long MAX_PORTFOLIO_SHARES = Long.MAX_VALUE;

	/**
	 * Initializes the DatabaseManager with the specified database file path.
	 * Sets up the JDBC URL and ensures all necessary economy and prediction tables are created.
	 *
	 * @param dbPath The file path to the SQLite database (e.g., "economy.db").
	 */
	public DatabaseManager(String dbPath) {
		URL = dbPath;
		initializeDatabase();
	}

	/**
	 * Creates all required tables for the bot if they do not already exist.
	 * Groups the execution into a single transaction to ensure schema integrity.
	 */
	private void initializeDatabase() {
		String usersTable = "CREATE TABLE IF NOT EXISTS users (" +
				"discord_id VARCHAR(50) PRIMARY KEY, " +
				"balance REAL DEFAULT 0.0, username TEXT NOT NULL)";

		String portfoliosTable = "CREATE TABLE IF NOT EXISTS portfolios (" +
				"discord_id VARCHAR(50), " +
				"symbol VARCHAR(10), " +
				"quantity INTEGER, " +
				"PRIMARY KEY (discord_id, symbol))";

		String activeMarketsTable = "CREATE TABLE IF NOT EXISTS active_markets (" +
				"short_id VARCHAR(10) PRIMARY KEY, " +
				"manifold_id VARCHAR(50) UNIQUE, " +
				"question TEXT, " +
				"yes_price REAL)";

		String predictionsTable = "CREATE TABLE IF NOT EXISTS predictions (" +
				"id INTEGER PRIMARY KEY AUTOINCREMENT, " +
				"discord_id VARCHAR(50), " +
				"short_id VARCHAR(10), " +
				"manifold_id VARCHAR(50), " +
				"position VARCHAR(10), " +
				"wager REAL, " +
				"shares REAL)";

		// UPGRADED: Now includes manifold_id
		String resolvedMarketsTable = "CREATE TABLE IF NOT EXISTS resolved_markets (" +
				"short_id VARCHAR(10), " +
				"manifold_id VARCHAR(50), " +
				"question TEXT, " +
				"resolution VARCHAR(10), " +
				"resolved_at DATETIME DEFAULT CURRENT_TIMESTAMP)";

		String userResolvedBetsTable = "CREATE TABLE IF NOT EXISTS user_resolved_bets (" +
				"discord_id VARCHAR(50), " +
				"short_id VARCHAR(10), " +
				"question TEXT, " +
				"position VARCHAR(10), " +
				"wager REAL, " +
				"payout REAL, " +
				"resolution VARCHAR(10), " +
				"resolved_at DATETIME DEFAULT CURRENT_TIMESTAMP)";

		String marketsTable = "CREATE TABLE IF NOT EXISTS markets (" +
				"symbol VARCHAR(10) PRIMARY KEY, " +
				"current_price REAL)";

		try (Connection conn = this.connect();
			 Statement stmt = conn.createStatement()) {

			conn.setAutoCommit(false);

			stmt.execute(usersTable);
			stmt.execute(portfoliosTable);
			stmt.execute(activeMarketsTable);
			stmt.execute(predictionsTable);
			stmt.execute(resolvedMarketsTable);
			stmt.execute(userResolvedBetsTable);
			stmt.execute(marketsTable);

			// BACKWARDS COMPATIBILITY PATCH: Safely add the column to existing databases
			try (Statement alterStmt = conn.createStatement()) {
				alterStmt.execute("ALTER TABLE resolved_markets ADD COLUMN manifold_id VARCHAR(50)");
			} catch (SQLException ignored) {
				// Throws if the column already exists, which is perfectly fine
			}

			// BACKWARDS COMPATIBILITY PATCH: migrate legacy portfolios.shares -> portfolios.quantity
			try (Statement alterStmt = conn.createStatement()) {
				alterStmt.execute("ALTER TABLE portfolios ADD COLUMN quantity INTEGER");
			} catch (SQLException ignored) {
				// Throws if the column already exists, which is perfectly fine
			}
			try (Statement migrateStmt = conn.createStatement()) {
				migrateStmt.execute("UPDATE portfolios SET quantity = shares WHERE quantity IS NULL");
			} catch (SQLException ignored) {
				// Throws if the legacy 'shares' column never existed
			}

			conn.commit();
		} catch (SQLException e) {
			e.printStackTrace();
		}
	}

	/**
	 * Retrieves all active predictions for a specific user.
	 * Uses a LEFT JOIN to explicitly exclude any markets that have already been marked as resolved,
	 * matching by the permanent manifold_id to prevent API cache resurrections.
	 */
	public List<Map<String, Object>> getUserPredictions(String discordId) {
		List<Map<String, Object>> bets = new ArrayList<>();
		String sql = "SELECT p.short_id, a.question, p.position, p.wager, p.shares, a.yes_price " +
				"FROM predictions p " +
				"JOIN active_markets a ON p.manifold_id = a.manifold_id " +
				"LEFT JOIN resolved_markets r ON p.manifold_id = r.manifold_id " + // FIXED: Join on UUID
				"WHERE p.discord_id = ? AND r.manifold_id IS NULL";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, discordId);
			ResultSet rs = pstmt.executeQuery();
			while (rs.next()) {
				Map<String, Object> bet = new HashMap<>();
				bet.put("short_id", rs.getString("short_id"));
				bet.put("question", rs.getString("question"));
				bet.put("position", rs.getString("position"));
				bet.put("wager", rs.getDouble("wager"));
				bet.put("shares", rs.getDouble("shares"));
				bet.put("yes_price", rs.getDouble("yes_price"));
				bets.add(bet);
			}
		} catch (SQLException e) { e.printStackTrace(); }
		return bets;
	}

	/**
	 * Logs a market into the graveyard table right before its data is purged from the active tables.
	 */
	public void logResolvedMarket(String shortId, String manifoldId, String question, String resolution) {
		String insert = "INSERT INTO resolved_markets (short_id, manifold_id, question, resolution) VALUES (?, ?, ?, ?)";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(insert)) {
			pstmt.setString(1, shortId);
			pstmt.setString(2, manifoldId);
			pstmt.setString(3, question);
			pstmt.setString(4, resolution);
			pstmt.executeUpdate();
		} catch (SQLException e) { e.printStackTrace(); }
	}

	/**
	 * Retrieves all currently tracked active markets, hiding any that exist in the graveyard.
	 */
	public List<Map<String, Object>> getActiveMarkets() {
		List<Map<String, Object>> markets = new ArrayList<>();
		// FIXED: Filter out anything present in the resolved graveyard
		String sql = "SELECT a.* FROM active_markets a " +
				"LEFT JOIN resolved_markets r ON a.manifold_id = r.manifold_id " +
				"WHERE r.manifold_id IS NULL";
		try (Connection conn = this.connect();
			 Statement stmt = conn.createStatement();
			 ResultSet rs = stmt.executeQuery(sql)) {
			while (rs.next()) {
				Map<String, Object> m = new HashMap<>();
				m.put("short_id", rs.getString("short_id"));
				m.put("manifold_id", rs.getString("manifold_id"));
				m.put("question", rs.getString("question"));
				m.put("yes_price", rs.getDouble("yes_price"));
				markets.add(m);
			}
		} catch (SQLException e) { e.printStackTrace(); }
		return markets;
	}

	/**
	 * Checks if a permanent (Manifold) UUID exists in the graveyard.
	 *
	 * @param manifoldId Manifold ID to search for.
	 */
	public boolean isMarketResolved(String manifoldId) {
		String sql = "SELECT 1 FROM resolved_markets WHERE manifold_id = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, manifoldId);
			ResultSet rs = pstmt.executeQuery();
			return rs.next();
		} catch (SQLException e) { return false; }
	}


	/**
	 * Generates a new database connection configured for multi-threaded bot environments.
	 * Applies a comprehensive suite of PRAGMA statements to optimize SQLite for
	 * high concurrency, memory efficiency, and data integrity.
	 *
	 * @return A configured SQLite Connection.
	 * @throws SQLException if the connection fails.
	 */
	public Connection connect() throws SQLException {
		Connection conn = DriverManager.getConnection(URL);

		try (Statement stmt = conn.createStatement()) {
			// Concurrency & Locking
			stmt.execute("PRAGMA journal_mode=WAL;");      // Write-Ahead Logging (allows simultaneous readers and writers)
			stmt.execute("PRAGMA busy_timeout=5000;");     // Wait up to 5000ms for a lock to clear before throwing an error

			// Reliability & Data Integrity
			stmt.execute("PRAGMA synchronous=NORMAL;");    // Safe with WAL, drastically faster disk writes than FULL
			stmt.execute("PRAGMA foreign_keys=ON;");       // Strictly enforce foreign key constraints

			// Memory & Performance Optimization
			stmt.execute("PRAGMA cache_size=-64000;");     // Allocate 64MB of RAM for the database cache (negative means KB)
			stmt.execute("PRAGMA temp_store=MEMORY;");     // Store temporary tables and indices in RAM instead of disk
			stmt.execute("PRAGMA mmap_size=2147483648;");  // Use memory-mapped I/O for faster reading (up to 2GB)
		}

		return conn;
	}

	/**
	 * Fetch the balance for the specified user.
	 * @param discordId ID of user to return balance of
	 * @return The balance of the user
	 */
	public double getBalance(String discordId) {
		String sql = "SELECT balance FROM users WHERE discord_id = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, discordId);
			ResultSet rs = pstmt.executeQuery();
			if (rs.next()) return rs.getDouble("balance");
		} catch (SQLException e) { e.printStackTrace(); }
		return 1000.00; // Default starting balance
	}

	/**
	 * Update the balance of the specified user.
	 * @param discordId ID of user to update balance of
	 * @param newBalance The new balance of the updated user
	 */
	public void updateBalance(String discordId, double newBalance) {
		String sql = "INSERT INTO users(discord_id, balance) VALUES(?, ?) ON CONFLICT(discord_id) DO UPDATE SET balance = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, discordId);
			pstmt.setDouble(2, newBalance);
			pstmt.setDouble(3, newBalance);
			pstmt.executeUpdate();
		} catch (SQLException e) { e.printStackTrace(); }
	}

	/**
	 * Adds (or removes) a specific amount of cash from a user's balance.
	 * If the user doesn't exist, it creates them with the injected amount.
	 * @param amount Amount of liquidity to inject into user's balance
	 * @param discordId ID of user to update
	 */
	public void injectLiquidity(String discordId, double amount) {
		String sql = "INSERT INTO users (discord_id, balance) VALUES (?, ?) " +
				"ON CONFLICT(discord_id) DO UPDATE SET balance = balance + ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, discordId);
			pstmt.setDouble(2, amount); // If new user, this is their starting balance
			pstmt.setDouble(3, amount); // If existing user, add this to their current balance
			pstmt.executeUpdate();
		} catch (SQLException e) {
			e.printStackTrace();
		}
	}

	/**
	 * Updates the cached display name for a user.
	 * If the user doesn't exist yet, they are created with the default balance.
	 * @param discordId ID of the user
	 * @param username Username to cache for the user
	 */
	public void cacheUsername(String discordId, String username) {
		String sql = "INSERT INTO users (discord_id, username) VALUES (?, ?) ON CONFLICT(discord_id) DO UPDATE SET username = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, discordId);
			pstmt.setString(2, username);
			pstmt.setString(3, username);
			pstmt.executeUpdate();
		} catch (SQLException e) { e.printStackTrace(); }
	}

	/**
	 * Retrieves the top users sorted by liquid balance.
	 * Sorting at the database level is vastly faster than pulling all users and sorting in Java.
	 * @param limit Upper bounds of returned leaderboard list
	 * @return List of leaderboard entries bounded by limit
	 */
	public List<Map<String, Object>> getNetworthLeaderboard(int limit) {
		List<Map<String, Object>> leaders = new ArrayList<>();

		// The ultimate Net Worth SQL aggregation
		String sql = "SELECT u.discord_id, u.username, " +
				"(u.balance + " +
				"  COALESCE((SELECT SUM(p.quantity * m.current_price) " +
				"            FROM portfolios p JOIN markets m ON p.symbol = m.symbol " +
				"            WHERE p.discord_id = u.discord_id), 0) + " +
				"  COALESCE((SELECT SUM(pr.shares * CASE WHEN pr.position = 'YES' THEN a.yes_price ELSE (1.0 - a.yes_price) END) " +
				"            FROM predictions pr JOIN active_markets a ON pr.manifold_id = a.manifold_id " +
				"            WHERE pr.discord_id = u.discord_id), 0)" +
				") AS net_worth " +
				"FROM users u " +
				"ORDER BY net_worth DESC " +
				"LIMIT ?";

		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setInt(1, limit);
			ResultSet rs = pstmt.executeQuery();
			while (rs.next()) {
				Map<String, Object> user = new HashMap<>();
				user.put("discord_id", rs.getString("discord_id"));
				user.put("username", rs.getString("username"));
				user.put("balance", rs.getDouble("net_worth"));
				leaders.add(user);
			}
		} catch (SQLException e) { e.printStackTrace(); }
		return leaders;
	}

	private long safeAddShares(long currentQuantity, long quantityToAdd) {
		if (quantityToAdd <= 0) return currentQuantity;
		if (currentQuantity >= MAX_PORTFOLIO_SHARES - quantityToAdd) {
			return MAX_PORTFOLIO_SHARES;
		}
		return currentQuantity + quantityToAdd;
	}

	/**
	 * Retrieves the specific quantity of a single stock owned by a user.
	 * @param discordId ID of user to fetch shares for
	 * @[param symbol Symbol to fetch shares of
	 * @return Number of shares of symbol user has
	 */
	public long getShares(String discordId, String symbol) {
		String sql = "SELECT quantity FROM portfolios WHERE discord_id = ? AND symbol = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, discordId);
			pstmt.setString(2, symbol);
			ResultSet rs = pstmt.executeQuery();
			if (rs.next()) {
				return rs.getLong("quantity");
			}
		} catch (SQLException e) { e.printStackTrace(); }
		return 0L; // Return 0 if they don't own any
	}

	/**
	 * Adds shares to a user's portfolio.
	 * @param discordId ID of user to add shares to
	 * @param symbol Symbol to add shares of
	 * @param quantityToAdd Number of shares to add
	 */
	public void buyShares(String discordId, String symbol, long quantityToAdd) {
		long currentQuantity = getShares(discordId, symbol);
		long newQuantity = safeAddShares(currentQuantity, quantityToAdd);

		String sql = "INSERT INTO portfolios(discord_id, symbol, quantity) VALUES(?, ?, ?) " + "ON CONFLICT(discord_id, symbol) DO UPDATE SET quantity = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, discordId);
			pstmt.setString(2, symbol);
			pstmt.setLong(3, newQuantity);
			pstmt.setLong(4, newQuantity);
			pstmt.executeUpdate();
		} catch (SQLException e) { e.printStackTrace(); }
	}

	/**
	 * Removes shares from a user's portfolio.
	 * If the quantity reaches 0, it cleans up the database by deleting the row.
	 * @param discordId ID of user to remove shares from
	 * @param symbol Symbol of shares to be removed
	 * @param quantityToRemove Quantity of shares to be removed
	 */
	public void removeShares(String discordId, String symbol, long quantityToRemove) {
		long currentQuantity = getShares(discordId, symbol);
		long newQuantity = currentQuantity - quantityToRemove;

		if (newQuantity <= 0) {
			// Delete the row entirely so their portfolio isn't cluttered with "0 shares"
			String sql = "DELETE FROM portfolios WHERE discord_id = ? AND symbol = ?";
			try (Connection conn = this.connect();
				 PreparedStatement pstmt = conn.prepareStatement(sql)) {
				pstmt.setString(1, discordId);
				pstmt.setString(2, symbol);
				pstmt.executeUpdate();
			} catch (SQLException e) { e.printStackTrace(); }
		} else {
			// Update the quantity
			String sql = "UPDATE portfolios SET quantity = ? WHERE discord_id = ? AND symbol = ?";
			try (Connection conn = this.connect();
				 PreparedStatement pstmt = conn.prepareStatement(sql)) {
				pstmt.setLong(1, newQuantity);
				pstmt.setString(2, discordId);
				pstmt.setString(3, symbol);
				pstmt.executeUpdate();
			} catch (SQLException e) { e.printStackTrace(); }
		}
	}

	/**
	 * Retrieves the user's entire portfolio map for the /networth command.
	 * @param discordId ID of user to get portfolio of
	 * @return Map of users assets
	 */
	public Map<String, Long> getPortfolio(String discordId) {
		Map<String, Long> portfolio = new HashMap<>();
		String sql = "SELECT symbol, quantity FROM portfolios WHERE discord_id = ?";

		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, discordId);
			ResultSet rs = pstmt.executeQuery();

			while (rs.next()) {
				portfolio.put(rs.getString("symbol"), rs.getLong("quantity"));
			}
		} catch (SQLException e) { e.printStackTrace(); }

		return portfolio;
	}
	/**
	 * Saves the current price of a simulated stock.
	 * @param symbol Symbol to save the price of
	 * @param currentPrice Price to save
	 */
	public void saveMarketPrice(String symbol, double currentPrice) {
		String sql = "INSERT INTO markets(symbol, current_price) VALUES(?, ?) " + "ON CONFLICT(symbol) DO UPDATE SET current_price = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, symbol);
			pstmt.setDouble(2, currentPrice);
			pstmt.setDouble(3, currentPrice);
			pstmt.executeUpdate();
		} catch (SQLException e) { e.printStackTrace(); }
	}

	/**
	 * Retrieves the saved price of a stock to resume the simulation.
	 * @param symbol Symbol to retrieve price for
	 * @return Price of symbol's shares
	 */
	public double getSavedMarketPrice(String symbol) {
		String sql = "SELECT current_price FROM markets WHERE symbol = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, symbol);
			ResultSet rs = pstmt.executeQuery();
			if (rs.next()) {
				return rs.getDouble("current_price");
			}
		} catch (SQLException e) { e.printStackTrace(); }
		return 0.0; // Return 0.0 if there is no saved state yet
	}

	/**
	 * Reduces everyone's share count for a specific stock by a certain percentage.
	 * @param symbol The bankrupt ticker.
	 * @param penalty The percentage to keep (e.g., 0.50 for a 50% loss).
	 */
	public void liquidateShares(String symbol, double penalty) {
		String sql = "UPDATE portfolios SET quantity = CAST(quantity * ? AS INTEGER) WHERE symbol = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setDouble(1, penalty);
			pstmt.setString(2, symbol);
			pstmt.executeUpdate();
		} catch (SQLException e) {
			e.printStackTrace();
		}
	}

	/**
	 * Injects shares into a user's portfolio. If they already own the stock, it adds to the total.
	 * @param discordId id of portfolio to inflate
	 * @param symbol symbol to inject
	 * @param quantity quantity of shares to inject
	 */
	public void injectShares(String discordId, String symbol, long quantity) {
		long currentQuantity = getShares(discordId, symbol);
		long newQuantity = safeAddShares(currentQuantity, quantity);

		String sql = "INSERT INTO portfolios(discord_id, symbol, quantity) VALUES(?,?,?) " + "ON CONFLICT(discord_id, symbol) DO UPDATE SET quantity = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, discordId);
			pstmt.setString(2, symbol);
			pstmt.setLong(3, newQuantity);
			pstmt.setLong(4, newQuantity);
			pstmt.executeUpdate();
		} catch (SQLException e) {
			e.printStackTrace();
		}
	}

	/**
	 * Creates a new predictions table in the database.
	 */
	public void createPredictionTables() {
		String marketsTable = "CREATE TABLE IF NOT EXISTS active_markets (" +
				"short_id VARCHAR(10) PRIMARY KEY, " +
				"manifold_id VARCHAR(50) UNIQUE, " +
				"question TEXT, " +
				"yes_price REAL)";

		String betsTable = "CREATE TABLE IF NOT EXISTS predictions (" +
				"id INTEGER PRIMARY KEY AUTOINCREMENT, " +
				"discord_id VARCHAR(50), " +
				"short_id VARCHAR(10), " +
				"manifold_id VARCHAR(50), " +
				"position VARCHAR(10), " +
				"wager REAL, " +
				"shares REAL)";
		try (Connection conn = this.connect();
			 Statement stmt = conn.createStatement()) {
			stmt.execute(marketsTable);
			stmt.execute(betsTable);
		} catch (SQLException e) { e.printStackTrace(); }
	}


	/**
	 * Logs the final payout result of a specific user's prediction into a permanent history table.
	 *
	 * @param discordId The user's Discord ID.
	 * @param shortId The internal shorthand ID of the market.
	 * @param question The market description.
	 * @param position "YES" or "NO".
	 * @param wager The original amount wagered.
	 * @param payout The final amount credited back to the user.
	 * @param resolution The final outcome of the market.
	 */
	public void logUserResolvedBet(String discordId, String shortId, String question, String position, double wager, double payout, String resolution) {
		String create = "CREATE TABLE IF NOT EXISTS user_resolved_bets (" +
				"discord_id VARCHAR(50), short_id VARCHAR(10), question TEXT, " +
				"position VARCHAR(10), wager REAL, payout REAL, resolution VARCHAR(10), " +
				"resolved_at DATETIME DEFAULT CURRENT_TIMESTAMP)";

		String insert = "INSERT INTO user_resolved_bets (discord_id, short_id, question, position, wager, payout, resolution) VALUES (?, ?, ?, ?, ?, ?, ?)";

		try (Connection conn = this.connect();
			 Statement stmt = conn.createStatement();
			 PreparedStatement pstmt = conn.prepareStatement(insert)) {
			stmt.execute(create);

			pstmt.setString(1, discordId);
			pstmt.setString(2, shortId);
			pstmt.setString(3, question);
			pstmt.setString(4, position);
			pstmt.setDouble(5, wager);
			pstmt.setDouble(6, payout);
			pstmt.setString(7, resolution);
			pstmt.executeUpdate();
		} catch (SQLException e) { e.printStackTrace(); }
	}

	/**
	 * Retrieves a user's personal resolved betting history.
	 *
	 * @param discordId The user's Discord ID.
	 * @param limit The maximum number of historical records to fetch.
	 * @return A list of maps containing the historical wager details.
	 */
	public List<Map<String, Object>> getUserResolvedBets(String discordId, int limit) {
		List<Map<String, Object>> history = new ArrayList<>();
		String sql = "SELECT short_id, question, position, wager, payout, resolution FROM user_resolved_bets WHERE discord_id = ? ORDER BY resolved_at DESC LIMIT ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, discordId);
			pstmt.setInt(2, limit);
			ResultSet rs = pstmt.executeQuery();
			while (rs.next()) {
				Map<String, Object> rec = new HashMap<>();
				rec.put("short_id", rs.getString("short_id"));
				rec.put("question", rs.getString("question"));
				rec.put("position", rs.getString("position"));
				rec.put("wager", rs.getDouble("wager"));
				rec.put("payout", rs.getDouble("payout"));
				rec.put("resolution", rs.getString("resolution"));
				history.add(rec);
			}
		} catch (SQLException e) { e.printStackTrace(); }
		return history;
	}

	/**
	 * Fetches the current YES probability of an active market.
	 * Returns null if the market doesn't exist or has resolved.
	 * @param shortId ID of prediction market to retrieve YES price for
	 * @return YES price of prediction market
	 */
	public Double getActiveMarketYesPrice(String shortId) {
		String sql = "SELECT yes_price FROM active_markets WHERE short_id = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, shortId);
			ResultSet rs = pstmt.executeQuery();
			if (rs.next()) return rs.getDouble("yes_price");
		} catch (SQLException e) { e.printStackTrace(); }
		return null;
	}

	/**
	 * Retrieves a specific wager for a user.
	 * @param discordId ID of user to retrieve wager from
	 * @param shortId Prediction market to retrieve
	 * @param position Position of prediction to retrieve
	 * @return Map of predictions fitting the specified position for the given user
	 */
	public Map<String, Object> getSpecificBet(String discordId, String shortId, String position) {
		String sql = "SELECT wager, shares FROM predictions WHERE discord_id = ? AND short_id = ? AND position = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, discordId);
			pstmt.setString(2, shortId);
			pstmt.setString(3, position);
			ResultSet rs = pstmt.executeQuery();
			if (rs.next()) {
				Map<String, Object> bet = new HashMap<>();
				bet.put("wager", rs.getDouble("wager"));
				bet.put("shares", rs.getDouble("shares"));
				return bet;
			}
		} catch (SQLException e) { e.printStackTrace(); }
		return null;
	}

	/**
	 * Reduces a user's share count and proportionally reduces their initial wager.
	 * If they sell everything, it deletes the row entirely to keep the UI clean.
	 * @param discordId ID of user to modify
	 * @param shortId ID of prediction market to modify
	 * @param position Position of prediction market to modify
	 * @param sharesToRemove Number of shares to remove from the user
	 * @param wagerToRemove Liquidity to erase from wager
	 */
	public void reduceBet(String discordId, String shortId, String position, double sharesToRemove, double wagerToRemove) {
		String checkSql = "SELECT id, shares FROM predictions WHERE discord_id = ? AND short_id = ? AND position = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(checkSql)) {
			pstmt.setString(1, discordId);
			pstmt.setString(2, shortId);
			pstmt.setString(3, position);
			ResultSet rs = pstmt.executeQuery();

			if (rs.next()) {
				int id = rs.getInt("id");
				double currentShares = rs.getDouble("shares");

				// Floating point safety margin
				if (currentShares - sharesToRemove <= 0.001) {
					String deleteSql = "DELETE FROM predictions WHERE id = ?";
					try (PreparedStatement delStmt = conn.prepareStatement(deleteSql)) {
						delStmt.setInt(1, id);
						delStmt.executeUpdate();
					}
				} else {
					String updateSql = "UPDATE predictions SET shares = shares - ?, wager = wager - ? WHERE id = ?";
					try (PreparedStatement updStmt = conn.prepareStatement(updateSql)) {
						updStmt.setDouble(1, sharesToRemove);
						updStmt.setDouble(2, wagerToRemove);
						updStmt.setInt(3, id);
						updStmt.executeUpdate();
					}
				}
			}
		} catch (SQLException e) { e.printStackTrace(); }
	}

	/**
	 * Retrieves the most recently resolved markets from the graveyard table.
	 *
	 * @param limit The maximum number of resolutions to return.
	 * @return A list of maps containing the resolution details.
	 */
	public List<Map<String, String>> getRecentResolutions(int limit) {
		List<Map<String, String>> resolutions = new ArrayList<>();
		String sql = "SELECT short_id, question, resolution FROM resolved_markets ORDER BY resolved_at DESC LIMIT ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setInt(1, limit);
			ResultSet rs = pstmt.executeQuery();
			while (rs.next()) {
				Map<String, String> res = new HashMap<>();
				res.put("short_id", rs.getString("short_id"));
				res.put("question", rs.getString("question"));
				res.put("resolution", rs.getString("resolution"));
				resolutions.add(res);
			}
		} catch (SQLException e) { e.printStackTrace(); }
		return resolutions;
	}

	/**
	 * Finds the highest custom market ID currently in the database to prevent ID collisions on restart.
	 *
	 * @return The highest integer used in a custom 'C' ID.
	 */
	public int getMaxCustomMarketId() {
		String sql = "SELECT MAX(CAST(SUBSTR(short_id, 2) AS INTEGER)) FROM active_markets WHERE short_id LIKE 'C%'";
		try (Connection conn = this.connect();
			 Statement stmt = conn.createStatement();
			 ResultSet rs = stmt.executeQuery(sql)) {
			if (rs.next()) {
				return rs.getInt(1);
			}
		} catch (SQLException e) { e.printStackTrace(); }
		return 0;
	}

	/**
	 * Saves an active market to the database for tracking.
	 *
	 * @param shortId The internal shorthand ID (e.g., M1)
	 * @param manifoldId The actual UUID from the Manifold API
	 * @param question The market description
	 * @param yesPrice The current probability of the market resolving YES
	 */
	public void saveActiveMarket(String shortId, String manifoldId, String question, double yesPrice) {
		if (isMarketResolved(manifoldId)) {
			cleanupResolvedMarket(manifoldId);
			return;
		}

		String sql = "INSERT INTO active_markets(short_id, manifold_id, question, yes_price) VALUES(?,?,?,?) " +
				"ON CONFLICT(manifold_id) DO UPDATE SET yes_price = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, shortId);
			pstmt.setString(2, manifoldId);
			pstmt.setString(3, question);
			pstmt.setDouble(4, yesPrice);
			pstmt.setDouble(5, yesPrice);
			pstmt.executeUpdate();
		} catch (SQLException e) { e.printStackTrace(); }
	}

	/**
	 * Records a user's bet on a prediction market.
	 * If the user already has a bet on this exact market and position,
	 * it adds the new wager and shares to their existing row instead of duplicating.
	 *
	 * @param discordId The user's Discord ID
	 * @param shortId The internal shorthand ID of the market
	 * @param manifoldId The remote Manifold UUID
	 * @param position "YES" or "NO"
	 * @param wager The amount of liquid balance spent
	 * @param shares The amount of payout shares acquired
	 */
	public void placeBet(String discordId, String shortId, String manifoldId, String position, double wager, double shares) {
		// 1. Check if an identical position already exists
		String checkSql = "SELECT id FROM predictions WHERE discord_id = ? AND short_id = ? AND position = ?";
		Integer existingId = null;

		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(checkSql)) {
			pstmt.setString(1, discordId);
			pstmt.setString(2, shortId);
			pstmt.setString(3, position);

			ResultSet rs = pstmt.executeQuery();
			if (rs.next()) {
				existingId = rs.getInt("id");
			}
		} catch (SQLException e) {
			e.printStackTrace();
		}

		// 2. Route to either an UPDATE or an INSERT
		if (existingId != null) {
			String updateSql = "UPDATE predictions SET wager = wager + ?, shares = shares + ?, manifold_id = manifold_id WHERE id = ? AND short_id = ?";
			try (Connection conn = this.connect();
				 PreparedStatement pstmt = conn.prepareStatement(updateSql)) {
				pstmt.setDouble(1, wager);
				pstmt.setDouble(2, shares);
				pstmt.setInt(3, existingId);
				pstmt.setString(4, shortId);
				pstmt.executeUpdate();
			} catch (SQLException e) {
				e.printStackTrace();
			}
		} else {
			String insertSql = "INSERT INTO predictions(discord_id, short_id, manifold_id, position, wager, shares) VALUES(?,?,?,?,?,?)";
			try (Connection conn = this.connect();
				 PreparedStatement pstmt = conn.prepareStatement(insertSql)) {
				pstmt.setString(1, discordId);
				pstmt.setString(2, shortId);
				pstmt.setString(3, manifoldId);
				pstmt.setString(4, position);
				pstmt.setDouble(5, wager);
				pstmt.setDouble(6, shares);
				pstmt.executeUpdate();
			} catch (SQLException e) {
				e.printStackTrace();
			}
		}
	}

	/**
	 * Retrieves all bets placed on a specific market.
	 *
	 * @param manifoldId The remote Manifold UUID
	 * @return A list of maps containing bet details
	 */
	public List<Map<String, Object>> getBetsForMarket(String manifoldId) {
		List<Map<String, Object>> bets = new ArrayList<>();
		String sql = "SELECT * FROM predictions WHERE manifold_id = ?";
		try (Connection conn = this.connect();
			 PreparedStatement pstmt = conn.prepareStatement(sql)) {
			pstmt.setString(1, manifoldId);
			ResultSet rs = pstmt.executeQuery();
			while (rs.next()) {
				Map<String, Object> bet = new HashMap<>();
				bet.put("discord_id", rs.getString("discord_id"));
				bet.put("position", rs.getString("position"));
				bet.put("wager", rs.getDouble("wager"));
				bet.put("shares", rs.getDouble("shares"));
				bets.add(bet);
			}
		} catch (SQLException e) { e.printStackTrace(); }
		return bets;
	}

	/**
	 * Safely and permanently deletes a market and all associated active bets from the database.
	 * @param manifoldId ID of market to remove
	 */
	public void cleanupResolvedMarket(String manifoldId) {
		String deleteBets = "DELETE FROM predictions WHERE manifold_id = ?";
		String deleteMarket = "DELETE FROM active_markets WHERE manifold_id = ?";

		try (Connection conn = this.connect();
			 PreparedStatement pstmt1 = conn.prepareStatement(deleteBets);
			 PreparedStatement pstmt2 = conn.prepareStatement(deleteMarket)) {

			pstmt1.setString(1, manifoldId);
			pstmt1.executeUpdate();

			pstmt2.setString(1, manifoldId);
			pstmt2.executeUpdate();

		} catch (SQLException e) {
			System.err.println("[DB ERROR] Failed to clean up resolved market: " + manifoldId);
			e.printStackTrace();
		}
	}

}