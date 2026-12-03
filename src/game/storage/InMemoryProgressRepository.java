package storage;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Хранение прогресса в памяти процесса (тесты + без бд)
 */
public final class InMemoryProgressRepository implements PlayerProgressRepository {

    private final Map<Long, PlayerProgress> storage = new ConcurrentHashMap<>();

    @Override
    public Optional<PlayerProgress> load(long userId) {
        return Optional.ofNullable(storage.get(userId));
    }

    @Override
    public void save(long userId, PlayerProgress progress) {
        storage.put(userId, progress);
    }

    @Override
    public void clear(long userId) {
        storage.remove(userId);
    }
}
