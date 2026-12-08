package vk;

import model.Levels;
import model.Player;
import service.Game;
import service.GameController;
import storage.InMemoryProgressRepository;
import storage.PlayerProgress;
import storage.PlayerProgressRepository;
import view.VkView;

import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

/**
 * Игровая сессия одного пользователя в отдельном фоновом потоке.
 */
public final class VkSession {

    private final BlockingQueue<String> input = new LinkedBlockingQueue<>();
    private final Thread thread;
    private final boolean waitingStartBanner;

    public VkSession(long peerId, VkApi api, Consumer<VkSession> onFinished) {
        this(peerId, api, new InMemoryProgressRepository(), onFinished);
    }

    public VkSession(long peerId, VkApi api, PlayerProgressRepository repository, Consumer<VkSession> onFinished) {
        Optional<PlayerProgress> saved = repository.load(peerId);
        this.waitingStartBanner = saved.isEmpty();

        this.thread = new Thread(() -> {
            try {
                VkView view = new VkView(peerId, api, input);
                GameController.ProgressListener listener = new GameController.ProgressListener() {
                    @Override
                    public void onProgressChanged(int levelsCompleted, int health) {
                        repository.save(peerId, new PlayerProgress(levelsCompleted, health));
                    }

                    @Override
                    public void onRunEnded() {
                        repository.clear(peerId);
                    }
                };

                if (saved.isPresent()) {
                    PlayerProgress p = saved.get();
                    Game game = Game.restore(p.levelsCompleted(), p.health(), Player.DEFAULT_MAX_HEALTH);
                    new GameController(game, view, listener).runWithoutBanner();
                } else {
                    Game game = new Game(new Levels(), Player.DEFAULT_MAX_HEALTH);
                    new GameController(game, view, listener).run();
                }
            } finally {
                if (onFinished != null) {
                    onFinished.accept(this);
                }
            }
        }, "game-peer-" + peerId);
        this.thread.setDaemon(true);
        this.thread.start();
    }

    public boolean isWaitingStartBanner() {
        return waitingStartBanner;
    }

    public void offer(String text) {
        input.offer(text);
    }
}