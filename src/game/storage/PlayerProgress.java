package storage;

/**
 * Сохранённый прогресс игрока: сколько уровней пройдено и текущее здоровье.
 */
public record PlayerProgress(int levelsCompleted, int health) {}
