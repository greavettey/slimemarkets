package gg.axel.util;

import org.yaml.snakeyaml.Yaml;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Simple and easy wrapper class to load and handle YAML configs inside the bot.
 *
 * @author Axel Greavette
 * @version 03-29-2026
 */
public class ConfigLoader {

	public static Config loadConfig(String filePath) {
		Yaml yaml = new Yaml();

		try (InputStream in = Files.newInputStream(Path.of(filePath))) {
			return yaml.loadAs(in, Config.class);
		} catch (Exception e) {
			System.err.println("CRITICAL ERROR: Failed to load " + filePath);
			System.err.println("Make sure the file exists and is formatted correctly.");
			e.printStackTrace();
			System.exit(1); // Kill the bot if secrets can't be loaded
			return null;
		}
	}
}