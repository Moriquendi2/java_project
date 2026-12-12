/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.infrastructure.persistence;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import mia.parking.infrastructure.config.ApplicationPaths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Properties;

/** Opens MySQL connections using the local config/database.properties settings.
 * 中文：读取本地数据库配置并建立 JDBC 连接。
 */
public final class DatabaseConnection {

    /**
     * 中文：阻止创建数据库连接工具类的实例。
     */
    private DatabaseConnection() {
    }

    /**
     * 中文：读取本地数据库配置并创建 JDBC 连接。
     */
    public static Connection open() throws IOException, SQLException {
        return open(ApplicationPaths.resource("database.properties"));
    }

    public static Connection open(Path config) throws IOException, SQLException {
        config = config.toAbsolutePath().normalize();
        if (!Files.isRegularFile(config)) {
            throw new IOException("Missing " + config
                    + ". Create config/database.properties or pass --mysql-config=PATH and set your local MySQL credentials.");
        }

        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(config)) {
            properties.load(input);
        }

        String url = required(properties, "jdbc.url", config);
        String username = required(properties, "jdbc.username", config);
        String password = properties.getProperty("jdbc.password", "");
        return DriverManager.getConnection(url, username, password);
    }

    /**
     * 中文：读取必填配置；缺失时报告对应配置键名。
     */
    private static String required(Properties properties, String key, Path config) throws IOException {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IOException("Missing " + key + " in " + config + ".");
        }
        return value.trim();
    }
}
