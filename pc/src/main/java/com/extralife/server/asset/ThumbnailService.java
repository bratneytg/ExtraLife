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

    public Optional<Path> thumbnail(Asset a) throws IOException {
        if (a.mimeType() == null || !a.mimeType().startsWith("image/")) {
            return Optional.empty();
        }
        Path cached = cacheDir.resolve(a.sha256() + ".jpg");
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
        Files.createDirectories(cacheDir);
        Path tmp = cacheDir.resolve(a.sha256() + ".tmp");
        ImageIO.write(out, "jpg", tmp.toFile());
        Files.move(tmp, cached, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return Optional.of(cached);
    }
}
