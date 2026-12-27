package com.extralife.server.asset;

import com.extralife.server.config.ExtraLifeProperties;
import com.extralife.server.storage.ArchiveStorage;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Miniaturas JPEG generadas en el PC (para que un móvil recién recuperado vea su archivo sin descargar los originales).
 * Se guardan en la caché del directorio de datos, nunca junto a las fotos. Formatos: los que lee ImageIO (JPEG, PNG, GIF, BMP);
 * HEIC y vídeos no tienen miniatura en el PC.
 */
@Service
public class ThumbnailService {

    private static final int SIZE = 512;

    private final ArchiveStorage storage;
    private final Path cacheDir;

    public ThumbnailService(ArchiveStorage storage, ExtraLifeProperties props) {
        this.storage = storage;
        this.cacheDir = Path.of(props.dataDir(), "thumbs");
    }

    /** Vídeos: Java no decodifica vídeo; el fotograma lo captura el panel (navegador) y se guarda aquí. */
    private Path videoFrame(Asset a) {
        return cacheDir.resolve(a.sha256() + "_v.jpg");
    }

    /** Guarda el fotograma de un vídeo que ha capturado el panel (JPEG validado y reducido a {@code SIZE}). */
    public void storeVideoFrame(Asset a, byte[] jpeg) throws IOException {
        if (!"video".equals(a.mediaType())) {
            throw new IllegalArgumentException("Solo para vídeos");
        }
        BufferedImage src = ImageIO.read(new java.io.ByteArrayInputStream(jpeg));
        if (src == null) {
            throw new IOException("La imagen recibida no es válida");
        }
        double scale = Math.min(1.0, (double) SIZE / Math.max(src.getWidth(), src.getHeight()));
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        Files.createDirectories(cacheDir);
        Path tmp = cacheDir.resolve(a.sha256() + "_v.tmp");
        ImageIO.write(out, "jpg", tmp.toFile());
        Files.move(tmp, videoFrame(a), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    public Optional<Path> thumbnail(Asset a) throws IOException {
        if ("video".equals(a.mediaType())) {
            Path f = videoFrame(a);
            return Files.exists(f) ? Optional.of(f) : Optional.empty();
        }
        if (a.mimeType() == null || !a.mimeType().startsWith("image/")) {
            return Optional.empty();
        }
        int rot = a.orientation() == null ? 0 : ((a.orientation() % 360) + 360) % 360;
        // El nombre incluye el giro: las miniaturas antiguas (sin girar) se regeneran solas.
        Path cached = cacheDir.resolve(a.sha256() + "_o" + rot + ".jpg");
        if (Files.exists(cached)) {
            return Optional.of(cached);
        }
        BufferedImage src = ImageIO.read(storage.resolveStored(a.storedRelPath()).toFile());
        if (src == null) {
            return Optional.empty();
        }
        double scale = Math.min(1.0, (double) SIZE / Math.max(src.getWidth(), src.getHeight()));
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        out = rotate(out, rot);
        Files.createDirectories(cacheDir);
        Path tmp = cacheDir.resolve(a.sha256() + "_o" + rot + ".tmp");
        ImageIO.write(out, "jpg", tmp.toFile());
        Files.move(tmp, cached, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return Optional.of(cached);
    }

    /** Aplica la orientación EXIF (0, 90, 180 o 270 grados en sentido horario), que ImageIO ignora. */
    public static BufferedImage rotate(BufferedImage img, int degrees) {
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

    /** Borra las miniaturas en caché de un archivo (al eliminarlo del archivo). */
    public void evict(String sha256) {
        try (var stream = Files.newDirectoryStream(cacheDir, sha256 + "*")) {
            for (Path p : stream) {
                Files.deleteIfExists(p);
            }
        } catch (IOException ignored) {
            // la caché puede no existir
        }
    }
}
