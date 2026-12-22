import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import javax.imageio.ImageIO;

/** Render synthetic single lines for the offline experiment. No image files are needed in CI. */
class RenderLines {
    public static void main(String[] args) throws Exception {
        var font = Font.createFont(Font.TRUETYPE_FONT, Path.of(args[0]).toFile());
        var output = Path.of(args[1]);
        var lines = Files.readAllLines(Path.of(args[2]));
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank() || font.canDisplayUpTo(line) >= 0) {
                throw new IllegalArgumentException("Unrenderable line " + (i + 1));
            }
            render(font.deriveFont(22f), line, output.resolve("clear-" + i + ".png"), i, false);
            render(font.deriveFont(13f), line, output.resolve("reduced-" + i + ".png"), i, true);
        }
    }

    private static void render(Font font, String line, Path output, int index, boolean reduced) throws Exception {
        var metrics = new BufferedImage(1, 1, BufferedImage.TYPE_BYTE_GRAY).createGraphics();
        int width = metrics.getFontMetrics(font).stringWidth(line) + 40;
        metrics.dispose();
        int height = font.getSize() + 48;
        var image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        var g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(reduced ? new Color(232, 232, 232) : Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.setColor(reduced ? new Color(58, 58, 58) : Color.BLACK);
        g.setFont(font);
        if (reduced) {
            g.rotate(Math.toRadians(0.4), width / 2.0, height / 2.0);
        }
        g.drawString(line, 20, height / 2 + font.getSize() / 3);
        g.dispose();
        if (reduced) {
            var random = new Random(5241L + index);
            var pixels = image.getRaster();
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int value = pixels.getSample(x, y, 0) + random.nextInt(49) - 24;
                    pixels.setSample(x, y, 0, Math.clamp(value, 0, 255));
                }
            }
        }
        ImageIO.write(image, "png", output.toFile());
    }
}
