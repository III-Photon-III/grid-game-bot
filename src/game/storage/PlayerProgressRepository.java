package storage;

import java.util.Optional;

/**
 * Интерфейс хранилища прогресса игрока (прослойка между игрой и БД).
 */
public interface PlayerProgressRepository {

    Optional<PlayerProgress> load(long userId);

    void save(long userId, PlayerProgress progress);

    void clear(long userId);
}
