package gg.axel.util;

/**
 * Config class ensuring SnakeYAML behaves nicely with the configs we've created.
 *
 * @author Axel Greavette
 * @version 03-29-2026
 */
public class Config {
	private String token;
	private String owner;
	private String database;
	private MarketSettings marketSettings;
	private String developmentServer;
	private String newsChannel;
	private String makerRole;

	public Config() {}

	// --- Getters ---
	public String getToken() { return token; }
	public String getOwner() { return owner; }
	public String getDatabase() { return database; }
	public MarketSettings getMarketSettings() { return this.marketSettings; }
	public String getDevelopmentServer() { return this.developmentServer; }
	public String getNewsChannel() { return this.newsChannel; }
	public String getMakerRole() { return this.makerRole; }

	// --- Setters (SnakeYAML needs these to inject the values) ---
	public void setToken(String token) { this.token = token; }
	public void setOwner(String owner) { this.owner = owner; }
	public void setDatabase(String database) { this.database = database; }
	public void setMarketSettings(MarketSettings marketSettings) { this.marketSettings = marketSettings; }
	public void setDevelopmentServer(String developmentServer) { this.developmentServer = developmentServer; }
	public void  setNewsChannel(String newsChannel) { this.newsChannel = newsChannel; }
	public void setMakerRole(String makerRole) { this.makerRole = makerRole; }

	// --- Nested Class for Market Settings ---
	public static class MarketSettings {
		private double meanReversionStrength;
		private double microNoiseFactor;
		private double eventDecayDivisor;
		private int globalEventFrequency;

		public MarketSettings() {}

		public double getMeanReversionStrength() { return meanReversionStrength; }
		public void setMeanReversionStrength(double meanReversionStrength) { this.meanReversionStrength = meanReversionStrength; }
		public double getMicroNoiseFactor() { return microNoiseFactor; }
		public void setMicroNoiseFactor(double microNoiseFactor) { this.microNoiseFactor = microNoiseFactor; }
		public double getEventDecayDivisor() { return eventDecayDivisor; }
		public void setEventDecayDivisor(double eventDecayDivisor) { this.eventDecayDivisor = eventDecayDivisor; }
		public int getGlobalEventFrequency() { return globalEventFrequency; }
		public void setGlobalEventFrequency(int globalEventFrequency) { this.globalEventFrequency = globalEventFrequency; }
	}
}