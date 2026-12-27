package com.extralife.server.people;

import com.extralife.server.common.Hashing;
import com.extralife.server.config.ExtraLifeProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Modelos de rostros (~39 MB). Se descargan una sola vez, cuando el usuario activa la sección, de la cuenta oficial
 * de OpenCV en Hugging Face, y solo se aceptan si su SHA-256 es el esperado. YuNet: MIT. SFace: Apache 2.0.
 */
@Component
public class FaceModels {

    private record Model(String file, String url, long size, String sha256) {
    }

    private static final Model DETECTOR = new Model("yunet-2023mar.onnx",
            "https://huggingface.co/opencv/face_detection_yunet/resolve/3cc26e7f1014a5ee5d74a42acee58bafc9d0a310/face_detection_yunet_2023mar.onnx",
            232_589, "8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4");
    private static final Model RECOGNIZER = new Model("sface-2021dec.onnx",
            "https://huggingface.co/opencv/face_recognition_sface/resolve/3d7082438a6e4551e840c9b2bb60b71e8da4b524/face_recognition_sface_2021dec.onnx",
            38_696_353, "0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79");

    private final Path dir;

    public FaceModels(ExtraLifeProperties props) {
        this.dir = Path.of(props.dataDir(), "models", "faces");
    }

    public Path detector() {
        return dir.resolve(DETECTOR.file());
    }

    public Path recognizer() {
        return dir.resolve(RECOGNIZER.file());
    }

    public Path dir() {
        return dir;
    }

    public boolean present() {
        for (Model m : List.of(DETECTOR, RECOGNIZER)) {
            try {
                if (Files.size(dir.resolve(m.file())) != m.size()) {
                    return false;
                }
            } catch (IOException e) {
                return false;
            }
        }
        return true;
    }

    /** Descarga lo que falte. {@code progress} recibe el porcentaje total. */
    public void download(IntConsumer progress) throws IOException, InterruptedException {
        Files.createDirectories(dir);
        long total = DETECTOR.size() + RECOGNIZER.size();
        long done = 0;
        try (HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20)).build()) {
            for (Model m : List.of(DETECTOR, RECOGNIZER)) {
                Path target = dir.resolve(m.file());
                if (!Files.exists(target) || Files.size(target) != m.size()) {
                    fetch(http, m, target, done, total, progress);
                }
                done += m.size();
                progress.accept((int) (done * 100 / total));
            }
        }
    }

    private static void fetch(HttpClient http, Model m, Path target, long before, long total, IntConsumer progress)
            throws IOException, InterruptedException {
        Path tmp = target.resolveSibling(m.file() + ".tmp");
        HttpResponse<InputStream> res = http.send(HttpRequest.newBuilder(URI.create(m.url()))
                .timeout(Duration.ofMinutes(2)).build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = res.body(); OutputStream out = Files.newOutputStream(tmp)) {
            if (res.statusCode() != 200) {
                throw new IOException("huggingface.co respondió " + res.statusCode());
            }
            byte[] buf = new byte[1 << 16];
            long n = 0;
            for (int r; (r = in.read(buf)) > 0; ) {
                out.write(buf, 0, r);
                n += r;
                if (n > m.size()) {
                    throw new IOException("El modelo descargado no tiene el tamaño esperado");
                }
                progress.accept((int) ((before + n) * 100 / total));
            }
        }
        if (!m.sha256().equals(Hashing.sha256Hex(tmp))) {
            Files.deleteIfExists(tmp);
            throw new IOException("El modelo descargado no coincide con su SHA-256: no se usa");
        }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }
}
