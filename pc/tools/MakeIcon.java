import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Genera el icono de Windows (ExtraLife.ico) con el baúl artístico, en varios tamaños con PNG embebido.
 * Uso: java tools/MakeIcon.java src/main/packaging/ExtraLife.ico
 */
public class MakeIcon {

    public static void main(String[] args) throws Exception {
        int[] sizes = {16, 24, 32, 48, 64, 128, 256};
        List<byte[]> pngs = new ArrayList<>();
        for (int s : sizes) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(draw(s), "png", bos);
            pngs.add(bos.toByteArray());
        }
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(args[0]))) {
            ByteBuffer h = ByteBuffer.allocate(6 + 16 * sizes.length).order(ByteOrder.LITTLE_ENDIAN);
            h.putShort((short) 0).putShort((short) 1).putShort((short) sizes.length);
            int offset = 6 + 16 * sizes.length;
            for (int i = 0; i < sizes.length; i++) {
                int s = sizes[i];
                h.put((byte) (s >= 256 ? 0 : s)).put((byte) (s >= 256 ? 0 : s)).put((byte) 0).put((byte) 0);
                h.putShort((short) 1).putShort((short) 32).putInt(pngs.get(i).length).putInt(offset);
                offset += pngs.get(i).length;
            }
            out.write(h.array());
            for (byte[] p : pngs) {
                out.write(p);
            }
        }
    }

    /** Mismo dibujo que TrayService.drawIcon (lienzo de 64), escalado. */
    static BufferedImage draw(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.scale(size / 64.0, size / 64.0);
        int s = 64;
        g.setPaint(new GradientPaint(0, 0, new Color(0x1A1048), s, s, new Color(0xE0337E)));
        g.fillRoundRect(0, 0, s, s, 18, 18);
        g.setPaint(new GradientPaint(0, 10, new Color(0xFFA552), 0, 26, new Color(0xD45A26)));
        g.fillRoundRect(11, 12, 42, 16, 14, 14);
        g.setColor(Color.WHITE);
        g.fillRoundRect(22, 16, 18, 18, 3, 3);
        g.setColor(new Color(0x3B7BFF));
        g.fillRect(24, 18, 14, 10);
        g.setPaint(new GradientPaint(0, 30, new Color(0xFF8A3D), 0, 56, new Color(0xB8441F)));
        g.fillRoundRect(10, 30, 44, 26, 10, 10);
        g.setColor(new Color(0xFFC940));
        g.fillRect(10, 30, 44, 4);
        g.fillRect(17, 30, 4, 26);
        g.fillRect(43, 30, 4, 26);
        g.fillOval(26, 37, 12, 12);
        g.setColor(new Color(0x5A1E0C));
        g.fillOval(30, 40, 4, 4);
        g.setStroke(new BasicStroke(2f));
        g.drawLine(32, 43, 32, 46);
        g.dispose();
        return img;
    }
}
