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

    /** Mismo dibujo que TrayService.drawIcon. */
    static BufferedImage draw(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        int s = size;
        // Icono plano: fondo blanco y baúl de cuatro bloques de color con el cierre redondo (lienzo de 108)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(s / 108.0, s / 108.0);
        g.setColor(Color.WHITE);
        g.fill(new java.awt.geom.RoundRectangle2D.Double(0, 0, 108, 108, 48, 48));
        java.awt.geom.Area body = new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(32, 34, 44, 40, 16, 16));
        int[][] q = {{32, 34, 0x3B82F6}, {55, 34, 0xF2665A}, {32, 55, 0xF7B731}, {55, 55, 0x1AA37A}};
        for (int[] b : q) {
            java.awt.geom.Area a = new java.awt.geom.Area(new java.awt.geom.Rectangle2D.Double(b[0], b[1], b[0] == 32 ? 21 : 21, 19 + (b[1] == 34 ? 0 : 0)));
            a.intersect(body);
            g.setColor(new Color(b[2]));
            g.fill(a);
        }
        g.setColor(Color.WHITE);
        g.fill(new java.awt.geom.Ellipse2D.Double(47, 47, 14, 14));
        g.setColor(new Color(0x263238));
        g.fill(new java.awt.geom.Ellipse2D.Double(51.5, 51.5, 5, 5));
        g.dispose();
        return img;
    }
}
