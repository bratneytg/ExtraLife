package com.extralife.server.search;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import com.extralife.server.asset.Asset;
import com.extralife.server.asset.AssetRepository;
import com.extralife.server.asset.ThumbnailService;
import com.extralife.server.config.ExtraLifeProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Búsqueda por contenido («luna», «playa», «perro»…) hecha enteramente en este PC con CLIP:
 * <ul>
 *   <li>un modelo de visión convierte cada foto (su miniatura de 512 px) en un vector de 512 números;</li>
 *   <li>un modelo de texto multilingüe convierte la búsqueda en un vector del mismo espacio;</li>
 *   <li>las fotos más parecidas (coseno) son el resultado.</li>
 * </ul>
 * Los modelos están en {@code <datos>/models/clip}; los vectores en {@code <datos>/search}. Nada sale del PC.
 */
@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);
    private static final int DIM = 512;
    private static final int BATCH = 16;
    private static final float[] MEAN = {0.48145466f, 0.4578275f, 0.40821073f};
    private static final float[] STD = {0.26862954f, 0.26130258f, 0.27577711f};

    public record Hit(long assetId, float score) {
    }

    public record Status(boolean modelsPresent, boolean ready, long indexed, long failed, long total,
                         boolean indexing, String modelsDir, String error) {
    }

    private final AssetRepository assets;
    private final ThumbnailService thumbnails;
    private final JdbcTemplate jdbc;
    private final Path modelsDir;
    private final Path storeFile;
    private final Path failedFile;

    private final Map<Long, float[]> vectors = new ConcurrentHashMap<>();
    private final Set<Long> failed = ConcurrentHashMap.newKeySet();
    private volatile boolean indexing;
    private volatile long total;
    private volatile String error;
    private volatile boolean stop;

    private OrtEnvironment env;
    private OrtSession vision;
    private OrtSession text;
    private WordPieceTokenizer tokenizer;
    private float[][] dense; // [512][768]

    public SearchService(AssetRepository assets, ThumbnailService thumbnails, JdbcTemplate jdbc, ExtraLifeProperties props) {
        this.assets = assets;
        this.thumbnails = thumbnails;
        this.jdbc = jdbc;
        this.modelsDir = Path.of(props.dataDir(), "models", "clip");
        Path dir = Path.of(props.dataDir(), "search");
        this.storeFile = dir.resolve("clip-v1.bin");
        this.failedFile = dir.resolve("clip-v1.failed");
    }

    public boolean modelsPresent() {
        return List.of("vision.onnx", "text.onnx", "tokenizer.json", "dense.safetensors").stream()
                .allMatch(f -> Files.isRegularFile(modelsDir.resolve(f)));
    }

    public Status status() {
        return new Status(modelsPresent(), text != null, vectors.size(), failed.size(), total, indexing,
                modelsDir.toString(), error);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        Thread t = new Thread(this::run, "clip-indexer");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    @PreDestroy
    public void shutdown() {
        stop = true;
    }

    private void run() {
        try {
            loadStore();
            if (!modelsPresent()) {
                error = "Faltan los modelos en " + modelsDir;
                log.info("Búsqueda por contenido desactivada: {}", error);
                return;
            }
            loadModels();
            log.info("Búsqueda por contenido lista ({} fotos ya indexadas)", vectors.size());
            while (!stop) {
                indexPending();
                Thread.sleep(60_000);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            error = e.getMessage();
            log.warn("Búsqueda por contenido: {}", e.toString(), e);
        }
    }

    // ---------------------------------------------------------------- modelos

    private synchronized void loadModels() throws OrtException, IOException {
        env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions o = new OrtSession.SessionOptions();
        o.setIntraOpNumThreads(Math.max(1, Runtime.getRuntime().availableProcessors() - 2));
        o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        vision = env.createSession(modelsDir.resolve("vision.onnx").toString(), o);
        OrtSession.SessionOptions ot = new OrtSession.SessionOptions();
        ot.setIntraOpNumThreads(2);
        text = env.createSession(modelsDir.resolve("text.onnx").toString(), ot);
        tokenizer = new WordPieceTokenizer(modelsDir.resolve("tokenizer.json"));
        dense = readDense(modelsDir.resolve("dense.safetensors"));
        log.info("CLIP: entradas visión {} salidas {}; entradas texto {} salidas {}",
                vision.getInputNames(), vision.getOutputNames(), text.getInputNames(), text.getOutputNames());
    }

    /** Lee la capa lineal 768→512 (sin sesgo) del formato safetensors. */
    private static float[][] readDense(Path file) throws IOException {
        byte[] all = Files.readAllBytes(file);
        ByteBuffer bb = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN);
        int headerLen = (int) bb.getLong();
        JsonNode header = new ObjectMapper().readTree(new String(all, 8, headerLen, StandardCharsets.UTF_8));
        JsonNode t = null;
        for (var it = header.fields(); it.hasNext(); ) {
            var e = it.next();
            if (!e.getKey().equals("__metadata__")) {
                t = e.getValue();
            }
        }
        if (t == null || !"F32".equals(t.get("dtype").asText())) {
            throw new IOException("Capa densa no reconocida");
        }
        int rows = t.get("shape").get(0).asInt();
        int cols = t.get("shape").get(1).asInt();
        int off = 8 + headerLen + t.get("data_offsets").get(0).asInt();
        FloatBuffer fb = ByteBuffer.wrap(all, off, rows * cols * 4).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
        float[][] w = new float[rows][cols];
        for (int r = 0; r < rows; r++) {
            fb.get(w[r]);
        }
        return w;
    }

    // ---------------------------------------------------------------- texto

    /** Vector normalizado de una búsqueda en cualquier idioma. */
    public float[] embedText(String query) throws OrtException {
        long[] ids = tokenizer.encode(query, 64);
        long[] mask = new long[ids.length];
        java.util.Arrays.fill(mask, 1);
        Map<String, OnnxTensor> in = new java.util.HashMap<>();
        try {
            for (String name : text.getInputNames()) {
                long[] data = switch (name) {
                    case "input_ids" -> ids;
                    case "attention_mask" -> mask;
                    default -> new long[ids.length]; // token_type_ids
                };
                in.put(name, OnnxTensor.createTensor(env, LongBuffer.wrap(data), new long[]{1, ids.length}));
            }
            try (OrtSession.Result r = text.run(in)) {
                float[][][] hidden = (float[][][]) r.get(0).getValue();
                int hid = hidden[0][0].length;
                float[] mean = new float[hid];
                for (float[] tok : hidden[0]) {
                    for (int i = 0; i < hid; i++) {
                        mean[i] += tok[i];
                    }
                }
                for (int i = 0; i < hid; i++) {
                    mean[i] /= hidden[0].length;
                }
                float[] out = new float[dense.length];
                for (int r2 = 0; r2 < dense.length; r2++) {
                    float s = 0;
                    for (int i = 0; i < hid; i++) {
                        s += dense[r2][i] * mean[i];
                    }
                    out[r2] = s;
                }
                return normalize(out);
            }
        } finally {
            in.values().forEach(OnnxTensor::close);
        }
    }

    // ---------------------------------------------------------------- imágenes

    private void indexPending() {
        List<Asset> pending = new ArrayList<>();
        long[] count = {0};
        assets.forEach(a -> {
            count[0]++;
            if (!vectors.containsKey(a.id()) && !failed.contains(a.id()) && canIndex(a)) {
                pending.add(a);
            }
        });
        total = count[0];
        if (pending.isEmpty()) {
            return;
        }
        // Las más recientes primero: son las que más se buscan
        pending.sort(Comparator.comparing((Asset a) -> a.dateTaken() == null ? 0L : a.dateTaken()).reversed());
        indexing = true;
        long t0 = System.currentTimeMillis();
        int done = 0;
        try {
            for (int i = 0; i < pending.size() && !stop; i += BATCH) {
                List<Asset> batch = pending.subList(i, Math.min(pending.size(), i + BATCH));
                indexBatch(batch);
                done += batch.size();
                if (done % 1000 < BATCH) {
                    log.info("Búsqueda: {} de {} pendientes indexadas ({} fotos/s)", done, pending.size(),
                            String.format("%.1f", done * 1000.0 / Math.max(1, System.currentTimeMillis() - t0)));
                }
            }
        } finally {
            indexing = false;
        }
    }

    private static boolean canIndex(Asset a) {
        return "image".equals(a.mediaType()) || "video".equals(a.mediaType());
    }

    private void indexBatch(List<Asset> batch) {
        List<Asset> ok = new ArrayList<>();
        List<float[]> pixels = new ArrayList<>();
        for (Asset a : batch) {
            try {
                Optional<Path> thumb = thumbnails.thumbnail(a);
                BufferedImage img = thumb.isPresent() ? ImageIO.read(thumb.get().toFile()) : null;
                if (img == null) {
                    // Vídeo sin fotograma todavía: se reintenta en la siguiente vuelta; foto ilegible: se descarta
                    if (!"video".equals(a.mediaType())) {
                        markFailed(a.id());
                    }
                    continue;
                }
                pixels.add(preprocess(img));
                ok.add(a);
            } catch (Exception e) {
                markFailed(a.id());
            }
        }
        if (ok.isEmpty()) {
            return;
        }
        float[] flat = new float[ok.size() * 3 * 224 * 224];
        for (int i = 0; i < ok.size(); i++) {
            System.arraycopy(pixels.get(i), 0, flat, i * 3 * 224 * 224, 3 * 224 * 224);
        }
        try (OnnxTensor in = OnnxTensor.createTensor(env, FloatBuffer.wrap(flat), new long[]{ok.size(), 3, 224, 224});
             OrtSession.Result r = runVision(in)) {
            float[][] emb = (float[][]) r.get("image_embeds").orElse(r.get(0)).getValue();
            for (int i = 0; i < ok.size(); i++) {
                float[] v = normalize(emb[i]);
                vectors.put(ok.get(i).id(), v);
                append(ok.get(i).id(), v);
            }
        } catch (Exception e) {
            log.warn("Búsqueda: fallo al analizar un lote: {}", e.toString());
            ok.forEach(a -> markFailed(a.id()));
        }
    }

    private OrtSession.Result runVision(OnnxTensor in) throws OrtException {
        return vision.run(Map.of(vision.getInputNames().iterator().next(), in));
    }

    /** Redimensiona el lado corto a 224 (bicúbico), recorta el centro y normaliza como CLIP. */
    static float[] preprocess(BufferedImage src) {
        double s = 224.0 / Math.min(src.getWidth(), src.getHeight());
        int w = Math.max(224, (int) Math.round(src.getWidth() * s));
        int h = Math.max(224, (int) Math.round(src.getHeight() * s));
        BufferedImage canvas = new BufferedImage(224, 224, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, -(w - 224) / 2, -(h - 224) / 2, w, h, null);
        g.dispose();
        float[] out = new float[3 * 224 * 224];
        int plane = 224 * 224;
        for (int y = 0; y < 224; y++) {
            for (int x = 0; x < 224; x++) {
                int rgb = canvas.getRGB(x, y);
                int p = y * 224 + x;
                out[p] = (((rgb >> 16) & 255) / 255f - MEAN[0]) / STD[0];
                out[plane + p] = (((rgb >> 8) & 255) / 255f - MEAN[1]) / STD[1];
                out[2 * plane + p] = ((rgb & 255) / 255f - MEAN[2]) / STD[2];
            }
        }
        return out;
    }

    private static float[] normalize(float[] v) {
        double n = 0;
        for (float f : v) {
            n += f * f;
        }
        float inv = (float) (1 / Math.max(1e-9, Math.sqrt(n)));
        float[] o = new float[v.length];
        for (int i = 0; i < v.length; i++) {
            o[i] = v[i] * inv;
        }
        return o;
    }

    /** Vector CLIP ya calculado de un archivo (null si aún no se ha analizado). */
    public float[] vector(long assetId) {
        return vectors.get(assetId);
    }

    public boolean textReady() {
        return text != null;
    }

    // ---------------------------------------------------------------- búsqueda

    /**
     * Fotos de este dispositivo que mejor encajan con la búsqueda. Se devuelven las que están cerca de la mejor
     * (CLIP da puntuaciones parecidas a todo; lo que importa es la distancia relativa).
     */
    public List<Hit> search(String deviceId, String query, int limit) throws OrtException {
        return search(deviceId, query, limit, null);
    }

    /** Igual, pero solo entre los archivos de {@code only} (null = todos). */
    public List<Hit> search(String deviceId, String query, int limit, Set<Long> only) throws OrtException {
        if (text == null) {
            throw new IllegalStateException(modelsPresent() ? "El buscador se está iniciando" : "Faltan los modelos de búsqueda en el PC");
        }
        float[] q = embedText(query);
        Set<Long> mine = deviceId == null ? null
                : new HashSet<>(jdbc.queryForList("SELECT id FROM asset WHERE device_id = ?", Long.class, deviceId));
        List<Hit> hits = new ArrayList<>();
        for (var e : vectors.entrySet()) {
            if (mine != null && !mine.contains(e.getKey()) || only != null && !only.contains(e.getKey())) {
                continue;
            }
            float[] v = e.getValue();
            float s = 0;
            for (int i = 0; i < DIM; i++) {
                s += v[i] * q[i];
            }
            hits.add(new Hit(e.getKey(), s));
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed());
        if (hits.isEmpty()) {
            return hits;
        }
        float best = hits.getFirst().score();
        float floor = Math.max(0.18f, best - 0.05f);
        return hits.stream().filter(h -> h.score() >= floor).limit(Math.max(1, Math.min(limit, 1000))).toList();
    }

    // ---------------------------------------------------------------- almacenamiento

    private void loadStore() throws IOException {
        Files.createDirectories(storeFile.getParent());
        if (Files.exists(storeFile)) {
            int rec = 8 + DIM * 4;
            long size = Files.size(storeFile);
            try (InputStream raw = Files.newInputStream(storeFile);
                 DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(raw, 1 << 20))) {
                for (long i = 0; i < size / rec; i++) {
                    long id = in.readLong();
                    float[] v = new float[DIM];
                    for (int k = 0; k < DIM; k++) {
                        v[k] = in.readFloat();
                    }
                    vectors.put(id, v);
                }
            } catch (EOFException ignored) {
                // registro final incompleto (cierre brusco): se descarta
            }
            if (size % rec != 0) {
                try (FileChannel ch = FileChannel.open(storeFile, StandardOpenOption.WRITE)) {
                    ch.truncate(size - size % rec);
                }
            }
        }
        if (Files.exists(failedFile)) {
            try (DataInputStream in = new DataInputStream(Files.newInputStream(failedFile))) {
                while (true) {
                    failed.add(in.readLong());
                }
            } catch (EOFException ignored) {
                // fin
            }
        }
    }

    private synchronized void append(long id, float[] v) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                Files.newOutputStream(storeFile, StandardOpenOption.CREATE, StandardOpenOption.APPEND), 4096))) {
            out.writeLong(id);
            for (float f : v) {
                out.writeFloat(f);
            }
        }
    }

    private synchronized void markFailed(long id) {
        if (failed.add(id)) {
            try (DataOutputStream out = new DataOutputStream(
                    Files.newOutputStream(failedFile, StandardOpenOption.CREATE, StandardOpenOption.APPEND))) {
                out.writeLong(id);
            } catch (IOException ignored) {
                // se reintentará en el próximo arranque
            }
        }
    }
}
