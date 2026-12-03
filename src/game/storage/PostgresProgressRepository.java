package storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import vk.BotConfig;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;

/**
 * PlayerProgressRepository на PostgreSQL (HikariCP + JDBC).
 */
public final class PostgresProgressRepository implements PlayerProgressRepository, AutoCloseable {

    private static final int MAX_ATTEMPTS = 10;
    private static final long RETRY_DELAY_MS = 2000L;

    private static final String CREATE_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS player_progress (
                user_id BIGINT PRIMARY KEY,
                levels_completed INT NOT NULL,
                health INT NOT NULL,
                updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
            )
            """;

    private static final String SELECT_SQL =
            "SELECT levels_completed, health FROM player_progress WHERE user_id = ?";

    private static final String UPSERT_SQL = """
            INSERT INTO player_progress (user_id, levels_completed, health, updated_at)
            VALUES (?, ?, ?, NOW())
            ON CONFLICT (user_id) DO UPDATE SET
                levels_completed = EXCLUDED.levels_completed,
                health = EXCLUDED.health,
                updated_at = NOW()
            """;

    private static final String DELETE_SQL = "DELETE FROM player_progress WHERE user_id = ?";

    private final HikariDataSource dataSource;

    private PostgresProgressRepository(HikariDataSource dataSource) {
        this.dataSource = dataSource;
    }

    public static Optional<PostgresProgressRepository> connectIfConfigured(BotConfig config) {
        JdbcSettings settings = parseSettings(config);
        if (settings == null) {
            return Optional.empty();
        }

        HikariConfig hikari = new HikariConfig();
        hikari.setJdbcUrl(settings.jdbcUrl());
        if (settings.user() != null) hikari.setUsername(settings.user());
        if (settings.password() != null) hikari.setPassword(settings.password());
        hikari.setMaximumPoolSize(5);
        hikari.setMinimumIdle(1);
        hikari.setConnectionTimeout(5000);
        hikari.setInitializationFailTimeout(-1);

        PostgresProgressRepository repo = new PostgresProgressRepository(new HikariDataSource(hikari));
        repo.initSchemaWithRetries();
        return Optional.of(repo);
    }

    @Override
    public Optional<PlayerProgress> load(long userId) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(SELECT_SQL)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new PlayerProgress(
                        rs.getInt("levels_completed"),
                        rs.getInt("health")
                ));
            }
        } catch (SQLException e) {
            System.err.println("Ошибка загрузки прогресса userId=" + userId + ": " + e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void save(long userId, PlayerProgress progress) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(UPSERT_SQL)) {
            ps.setLong(1, userId);
            ps.setInt(2, progress.levelsCompleted());
            ps.setInt(3, progress.health());
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("Ошибка сохранения прогресса userId=" + userId + ": " + e.getMessage());
        }
    }

    @Override
    public void clear(long userId) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(DELETE_SQL)) {
            ps.setLong(1, userId);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("Ошибка очистки прогресса userId=" + userId + ": " + e.getMessage());
        }
    }

    @Override
    public void close() {
        dataSource.close();
    }

    private void initSchemaWithRetries() {
        SQLException lastError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try (Connection conn = dataSource.getConnection();
                 Statement stmt = conn.createStatement()) {
                stmt.execute(CREATE_TABLE_SQL);
                return;
            } catch (SQLException e) {
                lastError = e;
                System.err.println("Ожидание PostgreSQL (" + attempt + "/" + MAX_ATTEMPTS + "): " + e.getMessage());
                if (attempt < MAX_ATTEMPTS) {
                    try {
                        Thread.sleep(RETRY_DELAY_MS);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Ожидание БД прервано", ie);
                    }
                }
            }
        }
        dataSource.close();
        throw new IllegalStateException("Не удалось подключиться к PostgreSQL", lastError);
    }

    record JdbcSettings(String jdbcUrl, String user, String password) {}

    static JdbcSettings parseSettings(BotConfig config) {
        String url = config.get("DB_URL", null, 0);
        String user = config.get("DB_USER", null, 0);
        String password = config.get("DB_PASSWORD", null, 0);
        if (url != null) {
            return new JdbcSettings(url.startsWith("jdbc:") ? url : parseUri(url).jdbcUrl(), user, password);
        }
        String databaseUrl = config.get("DATABASE_URL", null, 0);
        if (databaseUrl == null) {
            return null;
        }
        JdbcSettings parsed = parseUri(databaseUrl);
        return new JdbcSettings(
                parsed.jdbcUrl(),
                user != null ? user : parsed.user(),
                password != null ? password : parsed.password()
        );
    }

    private static JdbcSettings parseUri(String rawUrl) {
        if (rawUrl.startsWith("jdbc:")) {
            return new JdbcSettings(rawUrl, null, null);
        }
        URI uri = URI.create(rawUrl.trim());
        int port = uri.getPort() > 0 ? uri.getPort() : 5432;
        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://")
                .append(uri.getHost()).append(':').append(port)
                .append(uri.getPath() != null ? uri.getPath() : "/");
        if (uri.getRawQuery() != null && !uri.getRawQuery().isBlank()) {
            jdbc.append('?').append(uri.getRawQuery());
        }
        String user = null;
        String password = null;
        if (uri.getRawUserInfo() != null && !uri.getRawUserInfo().isEmpty()) {
            String[] parts = uri.getRawUserInfo().split(":", 2);
            user = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            if (parts.length > 1) {
                password = URLDecoder.decode(parts[1], StandardCharsets.UTF_8);
            }
        }
        return new JdbcSettings(jdbc.toString(), user, password);
    }
}
