package com.extralife.server.reel;

import com.extralife.server.asset.Asset;
import com.extralife.server.asset.ThumbnailService;
import com.extralife.server.reel.ReelPlanner.Kind;
import com.extralife.server.reel.ReelPlanner.Segment;
import com.extralife.server.storage.ArchiveStorage;
import org.bytedeco.javacpp.Loader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.DoubleConsumer;

/**
 * Monta el reel en 1080×1920 (9:16, 30 fps, H.264 + AAC) con el ffmpeg empaquetado. Todo en el PC:
 * cada fragmento se codifica aparte (fotos con zoom suave, vídeos recortados con su sonido, tarjetas
 * generadas) con un fundido corto, y al final se unen sin recodificar. Opcionalmente se añade música.
 */
@Component
public class ReelRenderer {

    private static final Logger log = LoggerFactory.getLogger(ReelRenderer.class);
    static final int W = 1080;
    static final int H = 1920;
    private static final int FPS = 30;

    private final ArchiveStorage storage;
    private final ThumbnailService thumbnails;
    private volatile String ffmpeg;
    private volatile String ffprobe;

    public ReelRenderer(ArchiveStorage storage, ThumbnailService thumbnails) {
        this.storage = storage;
        this.thumbnails = thumbnails;
    }

    private synchronized void tools() throws IOException {
        if (ffmpeg == null) {
            try {
                ffmpeg = Loader.load(org.bytedeco.ffmpeg.ffmpeg.class);
                ffprobe = Loader.load(org.bytedeco.ffmpeg.ffprobe.class);
            } catch (Throwable t) {
                throw new IOException("No se pudo preparar ffmpeg: " + t.getMessage(), t);
            }
        }
    }

    public void render(List<Segment> segments, Path out, Path music, DoubleConsumer progress) throws Exception {
        tools();
        Path work = Files.createTempDirectory("extralife-reel");
        try {
            List<Path> parts = new ArrayList<>();
            int i = 0;
            for (Segment s : segments) {
                Path part = work.resolve(String.format("p%03d.mp4", i++));
                try {
                    switch (s.kind()) {
                        case TITLE, CARD -> still(card(s), s.seconds(), part, work, s.kind() == Kind.TITLE);
                        case PHOTO -> {
                            BufferedImage img = photo(s);
                            if (img == null) {
                                continue;
                            }
                            still(img, s.seconds(), part, work, true);
                        }
                        case VIDEO -> video(s, part, work);
                    }
                    parts.add(part);
                } catch (Exception e) {
                    log.warn("Reel: se omite un fragmento ({}): {}", s.asset() == null ? s.text() : s.asset().originalName(), e.getMessage());
                }
                progress.accept(0.9 * i / segments.size());
            }
            if (parts.size() < 2) {
                throw new IllegalStateException("No se pudo preparar ningún fragmento");
            }
            Path list = work.resolve("list.txt");
            StringBuilder sb = new StringBuilder();
            parts.forEach(p -> sb.append("file '").append(p.toString().replace('\\', '/')).append("'\n"));
            Files.writeString(list, sb, StandardCharsets.UTF_8);
            Files.createDirectories(out.getParent());
            Path joined = music == null ? out : work.resolve("joined.mp4");
            run(List.of(ffmpeg, "-y", "-f", "concat", "-safe", "0", "-i", list.toString(), "-c", "copy",
                    "-movflags", "+faststart", joined.toString()));
            if (music != null) {
                double total = segments.stream().mapToDouble(Segment::seconds).sum();
                run(List.of(ffmpeg, "-y", "-i", joined.toString(), "-stream_loop", "-1", "-i", music.toString(),
                        "-filter_complex", String.format(Locale.ROOT,
                                "[0:a]volume=0.45[a0];[1:a]volume=0.9,afade=t=in:d=0.6,afade=t=out:st=%.2f:d=1.5[a1];"
                                        + "[a0][a1]amix=inputs=2:duration=first:normalize=0[a]", Math.max(0, total - 1.5)),
                        "-map", "0:v", "-map", "[a]", "-c:v", "copy", "-c:a", "aac", "-b:a", "160k",
                        "-movflags", "+faststart", out.toString()));
            }
            progress.accept(1.0);
        } finally {
            try (var walk = Files.walk(work)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    // ---------------------------------------------------------------- fragmentos

    /** Imagen fija con zoom lento (efecto Ken Burns) y fundidos. */
    private void still(BufferedImage frame, double seconds, Path out, Path work, boolean zoom) throws Exception {
        Path png = work.resolve(out.getFileName() + ".png");
        ImageIO.write(frame, "png", png.toFile());
        int frames = (int) Math.round(seconds * FPS);
        String z = zoom ? String.format(Locale.ROOT, "1+0.07*on/%d", frames) : "1";
        String vf = String.format(Locale.ROOT,
                "scale=%d:%d,zoompan=z='%s':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=%d:s=%dx%d:fps=%d,"
                        + "scale=out_range=tv:out_color_matrix=bt709,format=yuv420p,%s",
                W * 2, H * 2, z, frames, W, H, FPS, fades(seconds));
        run(List.of(ffmpeg, "-y", "-i", png.toString(),
                "-f", "lavfi", "-t", fmt(seconds), "-i", "anullsrc=channel_layout=stereo:sample_rate=48000",
                "-vf", vf, "-t", fmt(seconds), "-map", "0:v", "-map", "1:a",
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p", "-r", String.valueOf(FPS),
                "-color_range", "tv", "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709",
                "-c:a", "aac", "-b:a", "128k", "-ar", "48000", "-ac", "2", out.toString()));
    }

    /** Fragmento de vídeo: el trozo central-temprano (evita el arranque movido), fondo desenfocado y su sonido. */
    private void video(Segment s, Path out, Path work) throws Exception {
        Path src = storage.resolveStored(s.asset().storedRelPath());
        double dur = probeDuration(src);
        boolean audio = probeHasAudio(src);
        double len = Math.min(s.seconds(), Math.max(0.8, dur - 0.1));
        double start = Math.max(0, Math.min(dur - len - 0.05, dur * 0.35 - len / 2));
        List<String> cmd = new ArrayList<>(List.of(ffmpeg, "-y", "-ss", fmt(start), "-t", fmt(len), "-i", src.toString()));
        Path caption = null;
        if (s.text() != null && !s.text().isBlank()) {
            caption = work.resolve(out.getFileName() + "_cap.png");
            ImageIO.write(captionLayer(s.text()), "png", caption.toFile());
            cmd.addAll(List.of("-i", caption.toString()));
        }
        if (!audio) {
            cmd.addAll(List.of("-f", "lavfi", "-t", fmt(len), "-i", "anullsrc=channel_layout=stereo:sample_rate=48000"));
        }
        String base = String.format(Locale.ROOT,
                "[0:v]split[a][b];[a]scale=%d:%d:force_original_aspect_ratio=increase,crop=%d:%d,boxblur=25:3,eq=brightness=-0.08[bg];"
                        + "[b]scale=%d:%d:force_original_aspect_ratio=decrease[fg];[bg][fg]overlay=(W-w)/2:(H-h)/2",
                W / 4, H / 4, W / 4, H / 4, W, H);
        // el fondo se desenfoca a ¼ de tamaño (más rápido) y se vuelve a ampliar
        base = base.replace("boxblur=25:3,eq=brightness=-0.08[bg]",
                String.format(Locale.ROOT, "boxblur=6:2,eq=brightness=-0.08,scale=%d:%d[bg]", W, H));
        String v = base + (caption != null ? "[m];[m][1:v]overlay=0:0" : "")
                + String.format(Locale.ROOT, ",fps=%d,scale=out_range=tv:out_color_matrix=bt709,format=yuv420p,%s[v]", FPS, fades(len));
        int audioIn = caption != null ? 2 : 1;
        String a = audio
                ? String.format(Locale.ROOT, "[0:a]aresample=48000,aformat=channel_layouts=stereo,afade=t=in:d=0.15,afade=t=out:st=%s:d=0.2[a]",
                fmt(Math.max(0, len - 0.2)))
                : "[" + audioIn + ":a]anull[a]";
        cmd.addAll(List.of("-filter_complex", v + ";" + a, "-map", "[v]", "-map", "[a]", "-t", fmt(len),
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-r", String.valueOf(FPS),
                "-color_range", "tv", "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709",
                "-c:a", "aac", "-b:a", "128k", "-ar", "48000", "-ac", "2", out.toString()));
        run(cmd);
    }

    private static String fades(double seconds) {
        return String.format(Locale.ROOT, "fade=t=in:st=0:d=0.18,fade=t=out:st=%.2f:d=0.18", Math.max(0, seconds - 0.18));
    }

    // ---------------------------------------------------------------- imágenes generadas

    /** Foto: original girado según EXIF, encajada sobre una versión desenfocada de sí misma. */
    private BufferedImage photo(Segment s) throws IOException {
        BufferedImage src = loadOriented(s.asset(), true);
        if (src == null) {
            return null;
        }
        BufferedImage canvas = blurredBackground(src);
        Graphics2D g = canvas.createGraphics();
        quality(g);
        double k = Math.min((double) W / src.getWidth(), (double) H / src.getHeight());
        int w = (int) Math.round(src.getWidth() * k);
        int h = (int) Math.round(src.getHeight() * k);
        g.drawImage(src, (W - w) / 2, (H - h) / 2, w, h, null);
        if (s.text() != null && !s.text().isBlank()) {
            g.drawImage(captionLayer(s.text()), 0, 0, null);
        }
        g.dispose();
        return canvas;
    }

    /** Tarjeta de título o de enlace: fondo desenfocado de una foto del momento, degradado y texto grande. */
    private BufferedImage card(Segment s) throws IOException {
        BufferedImage bg = s.asset() == null ? null : loadOriented(s.asset(), false);
        BufferedImage canvas = bg != null ? blurredBackground(bg) : new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        quality(g);
        if (bg == null) {
            g.setPaint(new GradientPaint(0, 0, new Color(0x3B82F6), W, H, new Color(0xF2665A)));
            g.fillRect(0, 0, W, H);
        }
        g.setPaint(new GradientPaint(0, H * 0.3f, new Color(0, 0, 0, 40), 0, H, new Color(0, 0, 0, 170)));
        g.fillRect(0, 0, W, H);
        boolean title = s.kind() == Kind.TITLE;
        int y = title ? H / 2 - 40 : H / 2;
        if (s.subtitle() != null) {
            g.setFont(new Font("Segoe UI", Font.PLAIN, title ? 64 : 54));
            centered(g, s.subtitle().toUpperCase(Locale.ROOT), title ? y + 150 : y - 110, new Color(255, 255, 255, 220));
        }
        g.setFont(fit(g, s.text(), new Font("Segoe UI", Font.BOLD, title ? 150 : 120), W - 140));
        centered(g, s.text(), y, Color.WHITE);
        g.setColor(new Color(255, 255, 255, 200));
        g.setStroke(new BasicStroke(6, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawLine(W / 2 - 70, y + 45, W / 2 + 70, y + 45);
        g.dispose();
        return canvas;
    }

    /** Rótulo inferior transparente (para fotos y vídeos). */
    private static BufferedImage captionLayer(String text) {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        quality(g);
        g.setPaint(new GradientPaint(0, H - 520, new Color(0, 0, 0, 0), 0, H, new Color(0, 0, 0, 150)));
        g.fillRect(0, H - 520, W, 520);
        g.setFont(fit(g, text, new Font("Segoe UI", Font.BOLD, 84), W - 140));
        centered(g, text, H - 300, Color.WHITE);
        g.dispose();
        return img;
    }

    private BufferedImage loadOriented(Asset a, boolean preferOriginal) throws IOException {
        BufferedImage img = null;
        if (preferOriginal && "image".equals(a.mediaType())) {
            try {
                img = ImageIO.read(storage.resolveStored(a.storedRelPath()).toFile());
                if (img != null) {
                    int rot = a.orientation() == null ? 0 : ((a.orientation() % 360) + 360) % 360;
                    img = rotate(downscale(img, 2400), rot);
                }
            } catch (Exception ignored) {
                img = null;
            }
        }
        if (img == null) {
            Optional<Path> t = thumbnails.thumbnail(a); // ya girada
            img = t.isPresent() ? ImageIO.read(t.get().toFile()) : null;
        }
        return img;
    }

    private static BufferedImage blurredBackground(BufferedImage src) {
        // Reducir mucho y volver a ampliar = desenfoque barato y suave
        double k = Math.max((double) W / src.getWidth(), (double) H / src.getHeight());
        BufferedImage tiny = new BufferedImage(27, 48, BufferedImage.TYPE_INT_RGB);
        Graphics2D t = tiny.createGraphics();
        quality(t);
        int cw = (int) Math.round(W / k);
        int ch = (int) Math.round(H / k);
        int cx = (src.getWidth() - cw) / 2;
        int cy = (src.getHeight() - ch) / 2;
        t.drawImage(src, 0, 0, 27, 48, cx, cy, cx + cw, cy + ch, null);
        t.dispose();
        // Ampliación en varios pasos bicúbicos: desenfoque suave, sin cuadros
        BufferedImage cur = tiny;
        for (int f : new int[]{4, 4}) {
            BufferedImage up = new BufferedImage(cur.getWidth() * f, cur.getHeight() * f, BufferedImage.TYPE_INT_RGB);
            Graphics2D u = up.createGraphics();
            u.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            u.drawImage(cur, 0, 0, up.getWidth(), up.getHeight(), null);
            u.dispose();
            cur = up;
        }
        BufferedImage out = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(cur, 0, 0, W, H, null);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.35f));
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, W, H);
        g.dispose();
        return out;
    }

    private static BufferedImage downscale(BufferedImage img, int maxSide) {
        int side = Math.max(img.getWidth(), img.getHeight());
        if (side <= maxSide) {
            return img;
        }
        double k = (double) maxSide / side;
        int w = (int) Math.round(img.getWidth() * k);
        int h = (int) Math.round(img.getHeight() * k);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        quality(g);
        g.drawImage(img, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    private static BufferedImage rotate(BufferedImage img, int degrees) {
        if (degrees != 90 && degrees != 180 && degrees != 270) {
            return img;
        }
        int w = img.getWidth();
        int h = img.getHeight();
        boolean swap = degrees != 180;
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        java.awt.geom.AffineTransform t = new java.awt.geom.AffineTransform();
        switch (degrees) {
            case 90 -> { t.translate(h, 0); t.rotate(Math.PI / 2); }
            case 180 -> { t.translate(w, h); t.rotate(Math.PI); }
            default -> { t.translate(0, w); t.rotate(-Math.PI / 2); }
        }
        g.drawImage(img, t, null);
        g.dispose();
        return out;
    }

    private static void quality(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    private static Font fit(Graphics2D g, String text, Font f, int maxW) {
        Font cur = f;
        while (cur.getSize() > 40 && g.getFontMetrics(cur).stringWidth(text) > maxW) {
            cur = cur.deriveFont(cur.getSize2D() - 6);
        }
        return cur;
    }

    private static void centered(Graphics2D g, String text, int baseline, Color color) {
        FontMetrics fm = g.getFontMetrics();
        int x = (W - fm.stringWidth(text)) / 2;
        g.setColor(new Color(0, 0, 0, 120));
        g.drawString(text, x + 3, baseline + 4);
        g.setColor(color);
        g.drawString(text, x, baseline);
    }

    // ---------------------------------------------------------------- ffmpeg

    private double probeDuration(Path f) throws Exception {
        String s = capture(List.of(ffprobe, "-v", "error", "-show_entries", "format=duration", "-of", "default=nw=1:nk=1", f.toString()));
        try {
            return Double.parseDouble(s.strip());
        } catch (NumberFormatException e) {
            throw new IOException("Duración desconocida");
        }
    }

    private boolean probeHasAudio(Path f) throws Exception {
        return !capture(List.of(ffprobe, "-v", "error", "-select_streams", "a", "-show_entries", "stream=index",
                "-of", "csv=p=0", f.toString())).isBlank();
    }

    private static String capture(List<String> cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        return out;
    }

    private static void run(List<String> cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            String tail = out.length() > 600 ? out.substring(out.length() - 600) : out;
            throw new IOException("ffmpeg falló: " + tail.strip());
        }
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }
}
