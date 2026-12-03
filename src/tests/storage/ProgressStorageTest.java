package storage;

import model.Levels;
import model.Player;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import service.Game;
import vk.BotConfig;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ProgressStorageTest {

    @Test
    @DisplayName("parseSettings читает DB_URL и конвертирует DATABASE_URL")
    void parsesDbConfig(@TempDir Path tempDir) throws Exception {
        Path explicit = tempDir.resolve("explicit.env");
        Files.writeString(explicit, "DB_URL=jdbc:postgresql://localhost:5432/grid_game\nDB_USER=u\nDB_PASSWORD=p\n");
        var s1 = PostgresProgressRepository.parseSettings(BotConfig.load(explicit));
        assertEquals("jdbc:postgresql://localhost:5432/grid_game", s1.jdbcUrl());
        assertEquals("u", s1.user());
        assertEquals("p", s1.password());

        Path uri = tempDir.resolve("uri.env");
        Files.writeString(uri, "DATABASE_URL=postgres://amvera:sec%21@pg:5432/db?sslmode=disable\n");
        var s2 = PostgresProgressRepository.parseSettings(BotConfig.load(uri));
        assertEquals("jdbc:postgresql://pg:5432/db?sslmode=disable", s2.jdbcUrl());
        assertEquals("amvera", s2.user());
        assertEquals("sec!", s2.password());

        assertNull(PostgresProgressRepository.parseSettings(BotConfig.load(tempDir.resolve("missing.env"))));
    }

    @Test
    @DisplayName("Game.restore восстанавливает уровень и здоровье по (levelsCompleted, health)")
    void restoresGameFromProgress() {
        Game restored = Game.restore(1, 3, Player.DEFAULT_MAX_HEALTH);
        assertEquals(1, restored.getPlayer().getLevelsCompleted());
        assertEquals(3, restored.getPlayer().getHealth());
        assertEquals(Levels.parse(Levels.trainingTemplates().get(1)).getExit(),
                restored.getLevel().getExit());

        Game generated = Game.restore(3, 4, Player.DEFAULT_MAX_HEALTH);
        assertEquals(3, generated.getPlayer().getLevelsCompleted());
        assertEquals(4, generated.getPlayer().getHealth());
    }

    @Test
    @DisplayName("InMemoryProgressRepository сохраняет, загружает и очищает прогресс")
    void inMemoryRepositoryCrud() {
        InMemoryProgressRepository repo = new InMemoryProgressRepository();
        assertTrue(repo.load(1L).isEmpty());

        repo.save(1L, new PlayerProgress(2, 4));
        assertEquals(new PlayerProgress(2, 4), repo.load(1L).orElseThrow());

        repo.clear(1L);
        assertTrue(repo.load(1L).isEmpty());
    }
}
