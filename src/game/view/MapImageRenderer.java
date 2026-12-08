package view;

import model.Item;
import model.Level;
import model.Monster;
import model.Player;
import model.Position;
import model.Potion;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

import javax.imageio.IIOImage;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

public final class MapImageRenderer {

    /** Размер одного блока карты в пикселях. */
    private static final int TILE = 64;
    private static final int PADDING = 8;

    /** Рисовать ли тонкую сетку (1 px) между блоками. Поставьте false, если не нужна. */
    private static final boolean DRAW_GRID = true;
    private static final Color GRID_COLOR = new Color(20, 22, 28, 160);

    private static final Color BG_COLOR = new Color(22, 24, 30);
    private static final Color FLOOR_COLOR = new Color(40, 44, 54);
    private static final Color WALL_COLOR = new Color(82, 89, 107);
    private static final Color EXIT_COLOR = new Color(46, 204, 113);
    private static final Color MONSTER_COLOR = new Color(214, 69, 65);
    private static final Color POTION_COLOR = new Color(241, 196, 15);
    private static final Color PLAYER_COLOR = new Color(52, 152, 219);

    // Если папку tiles оставили внутри vk/keyboards, поменяйте "/tiles/..." на "/vk/keyboards/tiles/..."
    private static final BufferedImage FLOOR_SPRITE = loadBlock("/tiles/floor.png");
    private static final BufferedImage WALL_SPRITE = loadBlock("/tiles/wall.png");
    private static final BufferedImage EXIT_SPRITE = loadBlock("/tiles/exit.png");
    private static final BufferedImage MONSTER_SPRITE = loadBlock("/tiles/monster.png");
    private static final BufferedImage POTION_SPRITE = loadBlock("/tiles/potion.png");
    private static final BufferedImage PLAYER_SPRITE = loadBlock("/tiles/player.png");

    private MapImageRenderer() {
    }

    public static byte[] renderPng(Level level, Player player) {
        int width = level.getWidth() * TILE + PADDING * 2;
        int height = level.getHeight() * TILE + PADDING * 2;

        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        g.setColor(BG_COLOR);
        g.fillRect(0, 0, width, height);

        Position playerPos = player.getPosition();

        for (int row = 0; row < level.getHeight(); row++) {
            for (int col = 0; col < level.getWidth(); col++) {
                int x = PADDING + col * TILE;
                int y = PADDING + row * TILE;
                Position pos = new Position(row, col);

                drawCellBlock(g, level, playerPos, pos, x, y);

                if (DRAW_GRID) {
                    g.setColor(GRID_COLOR);
                    g.drawRect(x, y, TILE, TILE);
                }
            }
        }

        g.dispose();

        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(0.88f);
            }
            writer.setOutput(ios);
            writer.write(null, new IIOImage(image, null, null), param);
            writer.dispose();
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to render map image", e);
        }
    }

    private static void drawCellBlock(Graphics2D g, Level level, Position playerPos, Position pos, int x, int y) {
        // Базовый фон пола (на случай, если в верхнем блоке есть прозрачные участки)
        drawFloor(g, x, y);

        if (pos.equals(playerPos)) {
            drawOrFallback(g, PLAYER_SPRITE, x, y, () -> drawFallbackPlayer(g, x, y));
        } else if (level.isExit(pos)) {
            drawOrFallback(g, EXIT_SPRITE, x, y, () -> drawFallbackExit(g, x, y));
        } else if (level.isItem(pos)) {
            Item item = level.itemAt(pos);
            if (item instanceof Monster) {
                drawOrFallback(g, MONSTER_SPRITE, x, y, () -> drawFallbackMonster(g, x, y));
            } else if (item instanceof Potion) {
                drawOrFallback(g, POTION_SPRITE, x, y, () -> drawFallbackPotion(g, x, y));
            }
        } else if (level.cellAt(pos) == Level.Cell.WALL) {
            drawOrFallback(g, WALL_SPRITE, x, y, () -> drawFallbackWall(g, x, y));
        }
    }

    private static void drawOrFallback(Graphics2D g, BufferedImage sprite, int x, int y, Runnable fallback) {
        if (sprite != null) {
            g.drawImage(sprite, x, y, null);
        } else {
            fallback.run();
        }
    }

    private static void drawFloor(Graphics2D g, int x, int y) {
        if (FLOOR_SPRITE != null) {
            g.drawImage(FLOOR_SPRITE, x, y, null);
        } else {
            g.setColor(FLOOR_COLOR);
            g.fillRect(x, y, TILE, TILE);
        }
    }

    private static void drawFallbackWall(Graphics2D g, int x, int y) {
        g.setColor(WALL_COLOR);
        g.fillRect(x, y, TILE, TILE);
    }

    private static void drawFallbackExit(Graphics2D g, int x, int y) {
        g.setColor(EXIT_COLOR);
        g.fillRoundRect(x + 6, y + 6, TILE - 12, TILE - 12, 10, 10);
    }

    private static void drawFallbackMonster(Graphics2D g, int x, int y) {
        g.setColor(MONSTER_COLOR);
        g.fillOval(x + 8, y + 8, TILE - 16, TILE - 16);
    }

    private static void drawFallbackPotion(Graphics2D g, int x, int y) {
        g.setColor(POTION_COLOR);
        g.fillOval(x + 14, y + 14, TILE - 28, TILE - 28);
    }

    private static void drawFallbackPlayer(Graphics2D g, int x, int y) {
        g.setColor(PLAYER_COLOR);
        g.fillOval(x + 8, y + 8, TILE - 16, TILE - 16);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2f));
        g.drawOval(x + 8, y + 8, TILE - 16, TILE - 16);
    }

    private static BufferedImage loadBlock(String resourcePath) {
        try (InputStream in = MapImageRenderer.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                System.err.println("[MapImageRenderer] Не найден спрайт: " + resourcePath);
                return null;
            }
            BufferedImage raw = ImageIO.read(in);
            if (raw == null) {
                System.err.println("[MapImageRenderer] Не удалось прочитать изображение: " + resourcePath);
                return null;
            }
            return scaleToExactTile(raw);
        } catch (IOException e) {
            System.err.println("[MapImageRenderer] Ошибка чтения спрайта " + resourcePath + ": " + e.getMessage());
            return null;
        }
    }

    private static BufferedImage scaleToExactTile(BufferedImage raw) {
        boolean isSmallPixelArt = raw.getWidth() <= TILE && raw.getHeight() <= TILE;
        BufferedImage prepared = raw;

        if (!isSmallPixelArt) {
            while (prepared.getWidth() / 2 >= TILE && prepared.getHeight() / 2 >= TILE) {
                int stepW = Math.max(TILE, prepared.getWidth() / 2);
                int stepH = Math.max(TILE, prepared.getHeight() / 2);
                BufferedImage step = new BufferedImage(stepW, stepH, BufferedImage.TYPE_INT_ARGB);
                Graphics2D sg = step.createGraphics();
                sg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                sg.drawImage(prepared, 0, 0, stepW, stepH, null);
                sg.dispose();
                prepared = step;
                if (stepW == TILE && stepH == TILE) {
                    break;
                }
            }
        }

        BufferedImage result = new BufferedImage(TILE, TILE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = result.createGraphics();
        g.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                isSmallPixelArt
                        ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
                        : RenderingHints.VALUE_INTERPOLATION_BICUBIC
        );
        g.drawImage(prepared, 0, 0, TILE, TILE, null);
        g.dispose();
        return result;
    }
}