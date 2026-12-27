package com.extralife.server.people;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.asset.Asset;
import com.extralife.server.asset.AssetRepository;
import com.extralife.server.asset.ThumbnailService;
import com.extralife.server.common.ApiException;
import com.extralife.server.config.ExtraLifeProperties;
import com.extralife.server.settings.SettingsService;
import com.extralife.server.storage.ArchiveStorage;
import com.extralife.server.storage.Manifest;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Personas: detecta los rostros de las fotos archivadas, los agrupa por parecido y deja que el usuario ponga nombre a
 * cada grupo. Todo se hace en este PC y solo si el usuario activa la sección (los rostros son datos biométricos).
 * <ul>
 *   <li>Cada grupo (tabla person) tiene un centro: la media de los vectores de sus rostros. Un rostro nuevo entra en el
 *       grupo más parecido o crea uno; después se unen los grupos sin nombre que resultan ser la misma persona.</li>
 *   <li>Los nombres se copian al manifiesto de cada foto: si se pierde la base de datos, se recuperan de ahí.</li>
 * </ul>
 */
@Service
public class PeopleService {

    private static final Logger log = LoggerFactory.getLogger(PeopleService.class);
    public static final String ENABLED = "people.enabled";

    // Umbrales de coseno medidos con LFW (9164 fotos, 1680 personas): pureza ≥ 0,99 y un solo grupo por persona.
    private static final float ASSIGN = 0.48f;
    private static final float MERGE = 0.58f;
    private static final float SUGGEST = 0.36f;
    private static final int CONSOLIDATE_EVERY = 400;
    private static final int CROP = 160;

    public record Status(boolean enabled, boolean modelsPresent, boolean downloading, int downloadPercent,
                         boolean indexing, long scanned, long total, long faces, long unreadable, String error) {
    }

    /** {@code name} es null en los grupos a los que aún no se ha puesto nombre. */
    public record Person(long id, String name, boolean hidden, long photos) {
    }

    public record Suggestion(long id, long photos, float score) {
    }

    public record Together(long id, String name, long photos) {
    }

    public record Details(Person person, List<Suggestion> suggestions, List<Together> together) {
    }

    public record FaceInPhoto(long id, double x, double y, double w, double h, Long personId, String name, boolean confirmed) {
    }

    /** Personas nombradas en una búsqueda y el resto del texto («Bratney en la playa» → Bratney + «en la playa»). */
    public record ParsedQuery(List<Person> people, String rest) {
    }

    private static final class Group {
        final float[] sum = new float[128];
        float[] center = new float[128];
        int count;

        void add(float[] v) {
            for (int i = 0; i < sum.length; i++) {
                sum[i] += v[i];
            }
            count++;
            center = FaceEngine.normalize(sum);
        }
    }

    private final JdbcTemplate jdbc;
    private final AssetRepository assets;
    private final ArchiveStorage storage;
    private final ThumbnailService thumbnails;
    private final SettingsService settings;
    private final ActivityService activity;
    private final FaceModels models;
    private final Path cropsDir;
    private final TransactionTemplate tx;

    /** Protege los grupos en memoria y las escrituras que los cambian. */
    private final ReentrantLock lock = new ReentrantLock();
    private final Map<Long, Group> groups = new HashMap<>();
    private final Set<Long> changed = new LinkedHashSet<>();
    private final Semaphore wake = new Semaphore(0);

    private FaceEngine engine;
    private volatile boolean stop;
    private volatile boolean indexing;
    private volatile boolean downloading;
    private volatile int downloadPercent;
    private volatile String error;

    public PeopleService(JdbcTemplate jdbc, AssetRepository assets, ArchiveStorage storage, ThumbnailService thumbnails,
                         SettingsService settings, ActivityService activity, FaceModels models,
                         ExtraLifeProperties props, PlatformTransactionManager txm) {
        this.jdbc = jdbc;
        this.assets = assets;
        this.storage = storage;
        this.thumbnails = thumbnails;
        this.settings = settings;
        this.activity = activity;
        this.models = models;
        this.cropsDir = Path.of(props.dataDir(), "faces");
        this.tx = new TransactionTemplate(txm);
    }

    // ---------------------------------------------------------------- ciclo de trabajo

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        Thread t = new Thread(this::run, "people-indexer");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    @PreDestroy
    public void shutdown() {
        stop = true;
        wake.release();
    }

    private void run() {
        boolean loaded = false;
        while (!stop) {
            try {
                if (!loaded) {
                    locked(() -> {
                        loadGroups();
                        return null;
                    });
                    loaded = true;
                }
                writeManifests();
                if (enabled()) {
                    prepareEngine();
                    scanPending();
                    writeManifests();
                }
                error = null;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Throwable e) {
                indexing = false;
                downloading = false;
                error = e.getMessage() == null ? e.toString() : e.getMessage();
                log.warn("Personas: {}", e.toString(), e);
            }
            try {
                if (wake.tryAcquire(60, TimeUnit.SECONDS)) {
                    wake.drainPermits();
                }
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    public boolean enabled() {
        return Boolean.parseBoolean(settings.get(ENABLED));
    }

    public void setEnabled(boolean value) {
        settings.put(ENABLED, String.valueOf(value));
        activity.info(null, "PEOPLE", value ? "Reconocimiento de personas activado" : "Reconocimiento de personas en pausa");
        wake.release();
    }

    private void prepareEngine() throws Exception {
        if (engine != null) {
            return;
        }
        if (!models.present()) {
            downloading = true;
            downloadPercent = 0;
            try {
                models.download(p -> downloadPercent = p);
            } catch (IOException e) {
                throw new IOException("No se pudieron descargar los modelos de rostros (se reintentará): " + e.getMessage(), e);
            } finally {
                downloading = false;
            }
        }
        engine = new FaceEngine(models.detector(), models.recognizer());
    }

    public Status status() {
        Map<String, Object> c = jdbc.queryForMap("""
                SELECT COUNT(*) total, COUNT(s.sha256) scanned,
                  COALESCE(SUM(s.status IN ('FAILED','UNSUPPORTED')), 0) unreadable
                FROM asset a LEFT JOIN face_scan s ON s.sha256 = a.sha256 AND s.status <> 'WIPE'""");
        Long faces = jdbc.queryForObject("SELECT COUNT(*) FROM face", Long.class);
        return new Status(enabled(), models.present(), downloading, downloadPercent, indexing, num(c.get("scanned")),
                num(c.get("total")), faces == null ? 0 : faces, num(c.get("unreadable")), error);
    }

    private static long num(Object o) {
        return ((Number) o).longValue();
    }

    // ---------------------------------------------------------------- análisis

    private void scanPending() throws IOException {
        Set<String> scanned = new HashSet<>(jdbc.queryForList("SELECT sha256 FROM face_scan", String.class));
        List<Asset> pending = new ArrayList<>();
        assets.forEach(a -> {
            if (("image".equals(a.mediaType()) || "video".equals(a.mediaType())) && scanned.add(a.sha256())) {
                pending.add(a);
            }
        });
        if (!pending.isEmpty()) {
            pending.sort(Comparator.comparing((Asset a) -> a.dateTaken() == null ? 0L : a.dateTaken()).reversed());
            indexing = true;
            long t0 = System.currentTimeMillis();
            int done = 0;
            try {
                for (Asset a : pending) {
                    if (stop || !enabled()) {
                        break;
                    }
                    scan(a);
                    if (++done % CONSOLIDATE_EVERY == 0) {
                        consolidate();
                        writeManifests();
                        log.info("Personas: {} de {} fotos analizadas ({} fotos/s)", done, pending.size(),
                                String.format("%.1f", done * 1000.0 / Math.max(1, System.currentTimeMillis() - t0)));
                    }
                }
            } finally {
                indexing = false;
            }
        }
        consolidate();
    }

    /** Analiza un archivo. Si el disco no está disponible no se marca nada y se reintenta en la siguiente vuelta. */
    void scan(Asset a) {
        Path file = storage.resolveStored(a.storedRelPath());
        if (!Files.isRegularFile(file)) {
            return;
        }
        BufferedImage img;
        List<FaceEngine.Face> faces;
        try {
            Optional<BufferedImage> read = image(a);
            if (read.isEmpty()) {
                // Vídeo sin fotograma todavía: se reintenta cuando lo tenga; formato que Java no lee (HEIC…): se anota
                if (!"video".equals(a.mediaType())) {
                    markScanned(a.sha256(), "UNSUPPORTED");
                }
                return;
            }
            img = read.get();
            faces = engine.analyze(img);
        } catch (Exception e) {
            log.debug("Personas: no se pudo analizar {}: {}", a.originalName(), e.toString());
            if (Files.isRegularFile(file)) {
                markScanned(a.sha256(), "FAILED");
            }
            return;
        }
        List<Manifest.PersonTag> tags = faces.isEmpty() ? List.of()
                : storage.readManifest(file).map(Manifest::people).orElse(List.of());
        // Si mientras tanto se ha pausado o se han borrado los datos, no se guarda nada
        Map<Long, FaceEngine.Face> ids = locked(() -> enabled() ? store(a.sha256(), faces, tags) : Map.of());
        ids.forEach((id, f) -> {
            try {
                saveCrop(id, FaceEngine.crop(img, f.x(), f.y(), f.w(), f.h(), CROP));
            } catch (IOException e) {
                log.debug("Personas: no se guardó el recorte {}: {}", id, e.toString());
            }
        });
    }

    private Optional<BufferedImage> image(Asset a) throws IOException {
        if ("video".equals(a.mediaType())) {
            Optional<Path> frame = thumbnails.thumbnail(a);
            return frame.isEmpty() ? Optional.empty() : FaceEngine.read(frame.get(), 0);
        }
        return FaceEngine.read(storage.resolveStored(a.storedRelPath()), a.orientation() == null ? 0 : a.orientation());
    }

    private void markScanned(String sha, String status) {
        jdbc.update("INSERT OR REPLACE INTO face_scan(sha256, status, faces, scanned_at) VALUES(?,?,0,?)",
                sha, status, Instant.now().toString());
    }

    /** Guarda los rostros de una foto y asigna cada uno a su persona. Las etiquetas del manifiesto mandan. */
    Map<Long, FaceEngine.Face> store(String sha, List<FaceEngine.Face> faces, List<Manifest.PersonTag> tags) {
        return change(() -> {
            Map<Long, FaceEngine.Face> ids = new LinkedHashMap<>();
            Map<FaceEngine.Face, Long> pending = new LinkedHashMap<>();
            Set<Long> used = new HashSet<>();
            boolean named = false;
            for (FaceEngine.Face f : faces) {
                jdbc.update("INSERT INTO face(sha256, x, y, w, h, quality, embedding) VALUES(?,?,?,?,?,?,?)",
                        sha, f.x(), f.y(), f.w(), f.h(), f.quality(), toBytes(f.embedding()));
                long id = lastId();
                ids.put(id, f);
                Manifest.PersonTag tag = tags == null ? null : tags.stream().filter(t -> t.name() != null && !t.name().isBlank()
                        && FaceEngine.iou(t.x(), t.y(), t.w(), t.h(), f.x(), f.y(), f.w(), f.h()) > 0.4).findFirst().orElse(null);
                Long person = tag == null ? null : findOrCreate(tag.name());
                if (person != null && used.add(person)) {
                    assign(id, f.embedding(), person, tag.confirmed());
                    named = true;
                } else {
                    pending.put(f, id);
                }
            }
            // En una foto cada persona sale una vez: se reparten primero las parejas rostro-persona más claras
            while (!pending.isEmpty()) {
                FaceEngine.Face bestFace = null;
                long bestPerson = -1;
                float best = ASSIGN;
                for (FaceEngine.Face f : pending.keySet()) {
                    for (var e : groups.entrySet()) {
                        float s = dot(f.embedding(), e.getValue().center);
                        if (s >= best && !used.contains(e.getKey())) {
                            best = s;
                            bestFace = f;
                            bestPerson = e.getKey();
                        }
                    }
                }
                if (bestFace == null) {
                    break;
                }
                used.add(bestPerson);
                assign(pending.remove(bestFace), bestFace.embedding(), bestPerson, false);
                named |= nameOf(bestPerson) != null;
            }
            pending.forEach((f, id) -> assign(id, f.embedding(), create(null), false));
            jdbc.update("INSERT OR REPLACE INTO face_scan(sha256, status, faces, manifest_dirty, scanned_at) VALUES(?,'OK',?,?,?)",
                    sha, faces.size(), named ? 1 : 0, Instant.now().toString());
            return ids;
        });
    }

    private void assign(long faceId, float[] v, long person, boolean confirmed) {
        jdbc.update("UPDATE face SET person_id = ?, confirmed = ? WHERE id = ?", person, confirmed ? 1 : 0, faceId);
        groups.computeIfAbsent(person, k -> new Group()).add(v);
        changed.add(person);
    }

    private long create(String name) {
        jdbc.update("INSERT INTO person(name, created_at) VALUES(?,?)", name, Instant.now().toString());
        return lastId();
    }

    private long lastId() {
        return Objects.requireNonNull(jdbc.queryForObject("SELECT last_insert_rowid()", Long.class));
    }

    private long findOrCreate(String name) {
        String clean = cleanName(name);
        Long id = findByName(clean);
        return id != null ? id : create(clean);
    }

    private Long findByName(String name) {
        String key = fold(name);
        return jdbc.query("SELECT id, name FROM person WHERE name IS NOT NULL", (rs, i) -> Map.entry(rs.getLong(1), rs.getString(2)))
                .stream().filter(e -> fold(e.getValue()).equals(key)).map(Map.Entry::getKey).findFirst().orElse(null);
    }

    private String nameOf(long person) {
        return jdbc.queryForList("SELECT name FROM person WHERE id = ?", String.class, person).stream()
                .filter(Objects::nonNull).findFirst().orElse(null);
    }

    // ---------------------------------------------------------------- unión de grupos

    /** Une los grupos sin nombre que, con más fotos, han resultado ser la misma persona. Nunca une dos con nombre. */
    void consolidate() {
        change(() -> {
            ArrayDeque<Long> queue = new ArrayDeque<>(changed);
            changed.clear();
            if (queue.isEmpty()) {
                return null;
            }
            Map<Long, Boolean> named = new HashMap<>(); // con nombre u ocultos: conservan su identidad
            jdbc.query("SELECT id, name IS NOT NULL OR hidden = 1 FROM person", rs -> {
                named.put(rs.getLong(1), rs.getBoolean(2));
            });
            while (!queue.isEmpty()) {
                long x = queue.poll();
                Group gx = groups.get(x);
                if (gx == null) {
                    continue;
                }
                List<Map.Entry<Long, Float>> near = new ArrayList<>();
                for (var e : groups.entrySet()) {
                    if (e.getKey() != x && !(named.getOrDefault(x, false) && named.getOrDefault(e.getKey(), false))) {
                        float s = dot(gx.center, e.getValue().center);
                        if (s >= MERGE) {
                            near.add(Map.entry(e.getKey(), s));
                        }
                    }
                }
                near.sort(Map.Entry.<Long, Float>comparingByValue().reversed());
                for (var e : near) {
                    long y = e.getKey();
                    if (!canBeSame(x, y)) {
                        continue;
                    }
                    boolean keepX = named.getOrDefault(x, false)
                            || !named.getOrDefault(y, false) && gx.count >= groups.get(y).count;
                    long into = keepX ? x : y;
                    mergeInto(keepX ? y : x, into);
                    queue.add(into);
                    break;
                }
            }
            changed.clear();
            return null;
        });
    }

    /** Falso si salen juntos en alguna foto o el usuario ya dijo que no son la misma persona. */
    private boolean canBeSame(long a, long b) {
        Integer no = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM person_distinct WHERE a = ? AND b = ?)
                    OR EXISTS(SELECT 1 FROM face f JOIN face g ON g.sha256 = f.sha256 WHERE f.person_id = ? AND g.person_id = ?)
                    OR EXISTS(SELECT 1 FROM face_reject r JOIN face f ON f.id = r.face_id
                              WHERE (f.person_id = ? AND r.person_id = ?) OR (f.person_id = ? AND r.person_id = ?))""",
                Integer.class, Math.min(a, b), Math.max(a, b), a, b, a, b, b, a);
        return no != null && no == 0;
    }

    private void mergeInto(long from, long into) {
        jdbc.update("UPDATE face SET person_id = ? WHERE person_id = ?", into, from);
        jdbc.update("UPDATE OR IGNORE face_reject SET person_id = ? WHERE person_id = ?", into, from);
        // Lo que se dijo de «from» (distinto de otro) vale ahora para «into»
        for (Long other : jdbc.queryForList("SELECT CASE WHEN a = ? THEN b ELSE a END FROM person_distinct WHERE a = ? OR b = ?",
                Long.class, from, from, from)) {
            if (other != into) {
                jdbc.update("INSERT OR IGNORE INTO person_distinct(a, b) VALUES(?,?)", Math.min(other, into), Math.max(other, into));
            }
        }
        // El usuario puede unir a mano pese a un rechazo anterior: manda lo último
        jdbc.update("DELETE FROM face_reject WHERE person_id = ? AND face_id IN (SELECT id FROM face WHERE person_id = ?)", into, into);
        jdbc.update("DELETE FROM person WHERE id = ?", from);
        Group g = groups.remove(from);
        if (g != null) {
            Group t = groups.computeIfAbsent(into, k -> new Group());
            for (int i = 0; i < g.sum.length; i++) {
                t.sum[i] += g.sum[i];
            }
            t.count += g.count;
            t.center = FaceEngine.normalize(t.sum);
        }
        markDirty(into);
    }

    // ---------------------------------------------------------------- consultas

    /** Personas con al menos una foto; las que tienen nombre primero. {@code deviceId} null = todo el archivo. */
    public List<Person> list(String deviceId, boolean hidden) {
        String sql = """
                SELECT p.id, p.name, p.hidden, COUNT(DISTINCT a.id) n
                FROM person p JOIN face f ON f.person_id = p.id JOIN asset a ON a.sha256 = f.sha256
                WHERE p.hidden = ?""" + (deviceId == null ? "" : " AND a.device_id = ?") + """
                 GROUP BY p.id ORDER BY p.name IS NULL, n DESC, p.id""";
        Object[] args = deviceId == null ? new Object[]{hidden ? 1 : 0} : new Object[]{hidden ? 1 : 0, deviceId};
        return jdbc.query(sql, (rs, i) -> new Person(rs.getLong(1), rs.getString(2), rs.getBoolean(3), rs.getLong(4)), args);
    }

    public Person person(long id, String deviceId) {
        return jdbc.query("""
                        SELECT p.id, p.name, p.hidden, COUNT(DISTINCT a.id)
                        FROM person p LEFT JOIN face f ON f.person_id = p.id
                        LEFT JOIN asset a ON a.sha256 = f.sha256 AND (? IS NULL OR a.device_id = ?)
                        WHERE p.id = ? GROUP BY p.id""",
                (rs, i) -> new Person(rs.getLong(1), rs.getString(2), rs.getBoolean(3), rs.getLong(4)), deviceId, deviceId, id)
                .stream().filter(p -> deviceId == null || p.photos() > 0)
                .findFirst().orElseThrow(() -> ApiException.notFound("Persona"));
    }

    public Details details(long id) {
        Person p = person(id, null);
        List<Together> together = jdbc.query("""
                SELECT q.id, q.name, COUNT(DISTINCT a.id) n
                FROM face f JOIN face g ON g.sha256 = f.sha256 AND g.person_id <> f.person_id
                JOIN person q ON q.id = g.person_id JOIN asset a ON a.sha256 = f.sha256
                WHERE f.person_id = ? AND q.name IS NOT NULL AND q.hidden = 0
                GROUP BY q.id ORDER BY n DESC LIMIT 12""",
                (rs, i) -> new Together(rs.getLong(1), rs.getString(2), rs.getLong(3)), id);
        return new Details(p, suggestions(id), together);
    }

    /** Grupos sin nombre que podrían ser la misma persona, para que el usuario lo confirme. */
    private List<Suggestion> suggestions(long id) {
        return locked(() -> {
            Group g = groups.get(id);
            if (g == null) {
                return List.of();
            }
            List<Suggestion> out = new ArrayList<>();
            List<Person> unnamed = list(null, false).stream().filter(p -> p.name() == null && p.id() != id).toList();
            for (Person p : unnamed) {
                Group o = groups.get(p.id());
                float s = o == null ? 0 : dot(g.center, o.center);
                if (s >= SUGGEST) {
                    out.add(new Suggestion(p.id(), p.photos(), s));
                }
            }
            out.sort(Comparator.comparingDouble(Suggestion::score).reversed());
            return out.stream().limit(60).filter(s -> canBeSame(id, s.id())).limit(12).toList();
        });
    }

    /** Ids de las fotos donde salen TODAS las personas indicadas, de la más reciente a la más antigua. */
    public List<Long> photosWith(List<Long> people, String deviceId) {
        StringBuilder sql = new StringBuilder("SELECT a.id FROM asset a WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (deviceId != null) {
            sql.append(" AND a.device_id = ?");
            args.add(deviceId);
        }
        for (long p : people) {
            sql.append(" AND a.sha256 IN (SELECT sha256 FROM face WHERE person_id = ?)");
            args.add(p);
        }
        return jdbc.queryForList(sql + " ORDER BY COALESCE(a.date_taken, 0) DESC, a.id DESC", Long.class, args.toArray());
    }

    public List<FaceInPhoto> facesIn(long assetId) {
        Asset a = assets.findById(assetId).orElseThrow(() -> ApiException.notFound("Archivo"));
        return jdbc.query("""
                        SELECT f.id, f.x, f.y, f.w, f.h, f.person_id, p.name, f.confirmed
                        FROM face f LEFT JOIN person p ON p.id = f.person_id WHERE f.sha256 = ? ORDER BY f.x""",
                (rs, i) -> new FaceInPhoto(rs.getLong(1), rs.getDouble(2), rs.getDouble(3), rs.getDouble(4), rs.getDouble(5),
                        (Long) (rs.getObject(6) == null ? null : rs.getLong(6)), rs.getString(7), rs.getBoolean(8)), a.sha256());
    }

    /** Separa los nombres de personas del resto de una búsqueda. Sin distinguir mayúsculas ni tildes. */
    public ParsedQuery parse(String query, String deviceId) {
        List<Person> named = list(deviceId, false).stream().filter(p -> p.name() != null).toList();
        List<String> words = new ArrayList<>(Arrays.asList(query.trim().split("[\\s,]+")));
        List<Person> found = new ArrayList<>();
        // Primero los nombres completos más largos; después el nombre de pila si solo lo tiene una persona
        List<Map.Entry<List<String>, Person>> keys = new ArrayList<>();
        for (Person p : named) {
            keys.add(Map.entry(List.of(fold(p.name()).split("\\s+")), p));
        }
        Map<String, List<Person>> first = new HashMap<>();
        keys.forEach(k -> first.computeIfAbsent(k.getKey().getFirst(), x -> new ArrayList<>()).add(k.getValue()));
        keys.sort(Comparator.comparingInt((Map.Entry<List<String>, Person> k) -> k.getKey().size()).reversed());
        first.forEach((w, ps) -> {
            if (ps.size() == 1 && w.length() >= 3) {
                keys.add(Map.entry(List.of(w), ps.getFirst()));
            }
        });
        for (var k : keys) {
            List<String> name = k.getKey();
            for (int i = 0; i + name.size() <= words.size(); i++) {
                List<String> part = words.subList(i, i + name.size());
                if (part.stream().map(PeopleService::fold).toList().equals(name)) {
                    part.clear();
                    if (!found.contains(k.getValue())) {
                        found.add(k.getValue());
                    }
                    break;
                }
            }
        }
        boolean onlyLinks = words.stream().allMatch(w -> LINK_WORDS.contains(fold(w)));
        return new ParsedQuery(found, onlyLinks && !found.isEmpty() ? "" : String.join(" ", words));
    }

    private static final Set<String> LINK_WORDS = Set.of("", "y", "e", "con", "de", "del", "a", "en", "la", "el", "las", "los",
            "junto", "juntos", "juntas", "foto", "fotos", "donde", "sale", "salen", "and", "with", "of", "the", "photos", "photo");

    // ---------------------------------------------------------------- recortes

    /** Recorte de la cara que representa a la persona (solo de fotos de ese dispositivo si se indica). */
    public Path cover(long person, String deviceId) throws IOException {
        List<Long> id = jdbc.queryForList("""
                        SELECT f.id FROM face f JOIN person p ON p.id = f.person_id JOIN asset a ON a.sha256 = f.sha256
                        WHERE f.person_id = ? AND (? IS NULL OR a.device_id = ?)
                        ORDER BY f.id = COALESCE(p.cover_face_id, -1) DESC, f.quality DESC LIMIT 1""",
                Long.class, person, deviceId, deviceId);
        if (id.isEmpty()) {
            throw ApiException.notFound("Rostro");
        }
        return crop(id.getFirst());
    }

    public Path crop(long faceId) throws IOException {
        Path file = cropsDir.resolve(faceId + ".jpg");
        if (Files.exists(file)) {
            return file;
        }
        Map<String, Object> f = jdbc.queryForList("SELECT * FROM face WHERE id = ?", faceId).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Rostro"));
        List<Long> asset = jdbc.queryForList("SELECT id FROM asset WHERE sha256 = ? LIMIT 1", Long.class, f.get("sha256"));
        BufferedImage img = asset.isEmpty() ? null : image(assets.findById(asset.getFirst()).orElseThrow()).orElse(null);
        if (img == null) {
            throw ApiException.notFound("Rostro");
        }
        saveCrop(faceId, FaceEngine.crop(img, real(f, "x"), real(f, "y"), real(f, "w"), real(f, "h"), CROP));
        return file;
    }

    private static double real(Map<String, Object> row, String key) {
        return ((Number) row.get(key)).doubleValue();
    }

    private void saveCrop(long faceId, BufferedImage img) throws IOException {
        Files.createDirectories(cropsDir);
        Path tmp = Files.createTempFile(cropsDir, faceId + "-", ".tmp");
        ImageIO.write(img, "jpg", tmp.toFile());
        Files.move(tmp, cropsDir.resolve(faceId + ".jpg"), StandardCopyOption.REPLACE_EXISTING);
    }

    // ---------------------------------------------------------------- cambios del usuario

    /**
     * Pone nombre a un grupo. Si ya hay otra persona con ese nombre, se unen (es como se juntan dos grupos de la misma).
     * Devuelve la persona resultante.
     */
    public Person rename(long id, String name) {
        long result = change(() -> {
            person(id, null);
            if (name == null || name.isBlank()) {
                markDirty(id);
                jdbc.update("UPDATE person SET name = NULL WHERE id = ?", id);
                return id;
            }
            String clean = cleanName(name);
            Long other = findByName(clean);
            if (other != null && other != id) {
                jdbc.update("UPDATE person SET hidden = 0 WHERE id = ?", other);
                mergeInto(id, other);
                changed.add(other);
                return other;
            }
            jdbc.update("UPDATE person SET name = ?, hidden = 0 WHERE id = ?", clean, id);
            markDirty(id);
            changed.add(id);
            return id;
        });
        consolidate();
        wake.release();
        return person(result, null);
    }

    public Person setHidden(long id, boolean hidden) {
        change(() -> {
            person(id, null);
            jdbc.update("UPDATE person SET hidden = ? WHERE id = ?", hidden ? 1 : 0, id);
            markDirty(id);
            return null;
        });
        wake.release();
        return person(id, null);
    }

    public Person merge(List<Long> ids, long into) {
        change(() -> {
            person(into, null);
            for (long id : new LinkedHashSet<>(ids)) {
                if (id != into) {
                    person(id, null);
                    mergeInto(id, into);
                }
            }
            changed.add(into);
            return null;
        });
        consolidate();
        wake.release();
        return person(into, null);
    }

    public void distinct(long a, long b) {
        if (a == b) {
            throw ApiException.badRequest("Son la misma persona");
        }
        change(() -> {
            person(a, null);
            person(b, null);
            return jdbc.update("INSERT OR IGNORE INTO person_distinct(a, b) VALUES(?,?)", Math.min(a, b), Math.max(a, b));
        });
    }

    public void setCover(long person, long faceId) {
        if (jdbc.update("UPDATE person SET cover_face_id = ? WHERE id = ? AND EXISTS(SELECT 1 FROM face WHERE id = ? AND person_id = ?)",
                faceId, person, faceId, person) == 0) {
            throw ApiException.badRequest("Ese rostro no es de esta persona");
        }
    }

    /** «No es esta persona» en las fotos indicadas. */
    public int removeFrom(long person, List<Long> assetIds) {
        int n = change(() -> {
            person(person, null);
            int count = 0;
            for (long assetId : assetIds) {
                for (Long face : jdbc.queryForList("SELECT f.id FROM face f JOIN asset a ON a.sha256 = f.sha256 WHERE a.id = ? AND f.person_id = ?",
                        Long.class, assetId, person)) {
                    detach(face, person);
                    count++;
                }
            }
            reload(person);
            return count;
        });
        wake.release();
        return n;
    }

    /** Dice quién es un rostro concreto; sin nombre, quita el que tenía. */
    public void setFace(long faceId, String name) {
        change(() -> {
            Map<String, Object> f = jdbc.queryForList("SELECT person_id, embedding FROM face WHERE id = ?", faceId).stream()
                    .findFirst().orElseThrow(() -> ApiException.notFound("Rostro"));
            Long old = f.get("person_id") == null ? null : num(f.get("person_id"));
            if (name == null || name.isBlank()) {
                if (old != null) {
                    detach(faceId, old);
                    reload(old);
                }
                return null;
            }
            long target = findOrCreate(name);
            jdbc.update("UPDATE person SET hidden = 0 WHERE id = ?", target);
            jdbc.update("DELETE FROM face_reject WHERE face_id = ? AND person_id = ?", faceId, target);
            if (old != null && old != target) {
                markDirtyFace(faceId);
                if (nameOf(old) != null) {
                    jdbc.update("INSERT OR IGNORE INTO face_reject(face_id, person_id) VALUES(?,?)", faceId, old);
                }
            }
            assign(faceId, fromBytes((byte[]) f.get("embedding")), target, true);
            reload(target);
            if (old != null && old != target) {
                reload(old);
            }
            markDirtyFace(faceId);
            return null;
        });
        consolidate();
        wake.release();
    }

    /** Saca un rostro de una persona y lo deja en otro grupo parecido o en uno nuevo. */
    private void detach(long faceId, long person) {
        markDirtyFace(faceId);
        jdbc.update("INSERT OR IGNORE INTO face_reject(face_id, person_id) VALUES(?,?)", faceId, person);
        float[] v = fromBytes(jdbc.queryForObject("SELECT embedding FROM face WHERE id = ?", byte[].class, faceId));
        Set<Long> no = new HashSet<>(jdbc.queryForList("SELECT person_id FROM face_reject WHERE face_id = ?", Long.class, faceId));
        no.addAll(jdbc.queryForList("SELECT person_id FROM face WHERE person_id IS NOT NULL AND sha256 = (SELECT sha256 FROM face WHERE id = ?)",
                Long.class, faceId));
        long target = -1;
        float best = ASSIGN;
        for (var e : groups.entrySet()) {
            float s = dot(v, e.getValue().center);
            if (s >= best && !no.contains(e.getKey())) {
                best = s;
                target = e.getKey();
            }
        }
        assign(faceId, v, target >= 0 ? target : create(null), false);
    }

    /** Borra todos los datos de rostros (también los nombres de los manifiestos) y desactiva la función. */
    public void wipe() {
        settings.put(ENABLED, "false");
        change(() -> {
            jdbc.update("UPDATE face_scan SET status = 'WIPE', faces = 0, manifest_dirty = 1");
            jdbc.update("DELETE FROM face");
            jdbc.update("DELETE FROM person");
            groups.clear();
            changed.clear();
            return null;
        });
        try (var files = Files.newDirectoryStream(cropsDir)) {
            for (Path p : files) {
                Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            log.debug("Personas: sin recortes que borrar: {}", e.toString());
        }
        activity.warn(null, "PEOPLE", "Datos de rostros y nombres de personas borrados");
        wake.release();
    }

    /** Al eliminar una foto del archivo se olvidan sus rostros, salvo que otro dispositivo tenga la misma. */
    public void forget(String sha) {
        change(() -> {
            Integer left = jdbc.queryForObject("SELECT COUNT(*) FROM asset WHERE sha256 = ?", Integer.class, sha);
            if (left != null && left > 0) {
                return null;
            }
            List<Map<String, Object>> faces = jdbc.queryForList("SELECT id, person_id FROM face WHERE sha256 = ?", sha);
            jdbc.update("DELETE FROM face WHERE sha256 = ?", sha);
            jdbc.update("DELETE FROM face_scan WHERE sha256 = ?", sha);
            for (Map<String, Object> f : faces) {
                if (f.get("person_id") != null) {
                    reload(num(f.get("person_id")));
                }
                try {
                    Files.deleteIfExists(cropsDir.resolve(f.get("id") + ".jpg"));
                } catch (IOException ignored) {
                    // es solo una caché
                }
            }
            return null;
        });
    }

    // ---------------------------------------------------------------- manifiestos

    private void markDirty(long person) {
        jdbc.update("UPDATE face_scan SET manifest_dirty = 1 WHERE sha256 IN (SELECT sha256 FROM face WHERE person_id = ?)", person);
    }

    private void markDirtyFace(long face) {
        jdbc.update("UPDATE face_scan SET manifest_dirty = 1 WHERE sha256 = (SELECT sha256 FROM face WHERE id = ?)", face);
    }

    /** Copia los nombres al manifiesto de cada foto con cambios (en segundo plano: pueden ser miles). */
    void writeManifests() throws IOException {
        if (!Files.isDirectory(storage.root())) {
            return; // disco desconectado: se reintentará
        }
        List<String> dirty = jdbc.queryForList("SELECT sha256 FROM face_scan WHERE manifest_dirty = 1", String.class);
        for (String sha : dirty) {
            if (stop) {
                return;
            }
            // Se quita la marca antes de leer: si cambia mientras tanto, se vuelve a escribir en la siguiente vuelta
            jdbc.update("UPDATE face_scan SET manifest_dirty = 0 WHERE sha256 = ?", sha);
            try {
                List<Manifest.PersonTag> tags = jdbc.query("""
                                SELECT p.name, f.x, f.y, f.w, f.h, f.confirmed FROM face f JOIN person p ON p.id = f.person_id
                                WHERE f.sha256 = ? AND p.name IS NOT NULL AND p.hidden = 0 ORDER BY f.id""",
                        (rs, i) -> new Manifest.PersonTag(rs.getString(1), round(rs.getDouble(2)), round(rs.getDouble(3)),
                                round(rs.getDouble(4)), round(rs.getDouble(5)), rs.getBoolean(6)), sha);
                for (String rel : jdbc.queryForList("SELECT stored_rel_path FROM asset WHERE sha256 = ?", String.class, sha)) {
                    storage.updateManifest(storage.resolveStored(rel), m -> m.withPeople(tags));
                }
                jdbc.update("DELETE FROM face_scan WHERE sha256 = ? AND status = 'WIPE'", sha);
            } catch (IOException | RuntimeException e) {
                jdbc.update("UPDATE face_scan SET manifest_dirty = 1 WHERE sha256 = ?", sha);
                throw e;
            }
        }
    }

    private static double round(double v) {
        return Math.round(v * 10_000) / 10_000.0;
    }

    // ---------------------------------------------------------------- utilidades

    private <T> T locked(Supplier<T> body) {
        lock.lock();
        try {
            return body.get();
        } finally {
            lock.unlock();
        }
    }

    /** Cambio atómico: base de datos y grupos en memoria van juntos; si falla, se recargan los grupos. */
    private <T> T change(Supplier<T> body) {
        return locked(() -> {
            try {
                return tx.execute(s -> {
                    // Pide el turno de escritura al empezar: si primero leyera, SQLite rechazaría la escritura
                    // (SQLITE_BUSY, sin esperar) cuando otra parte del servidor escribe a la vez.
                    jdbc.update("UPDATE person SET hidden = hidden WHERE 0");
                    return body.get();
                });
            } catch (RuntimeException e) {
                loadGroups();
                throw e;
            }
        });
    }

    void loadGroups() {
        groups.clear();
        jdbc.query("SELECT person_id, embedding FROM face WHERE person_id IS NOT NULL", rs -> {
            groups.computeIfAbsent(rs.getLong(1), k -> new Group()).add(fromBytes(rs.getBytes(2)));
        });
    }

    /** Recalcula una persona tras quitarle rostros; si se queda sin ninguno y no tiene nombre, desaparece. */
    private void reload(long person) {
        groups.remove(person);
        jdbc.query("SELECT embedding FROM face WHERE person_id = ?", rs -> {
            groups.computeIfAbsent(person, k -> new Group()).add(fromBytes(rs.getBytes(1)));
        }, person);
        if (!groups.containsKey(person)) {
            jdbc.update("DELETE FROM person WHERE id = ? AND name IS NULL", person);
        }
    }

    private static float dot(float[] a, float[] b) {
        float s = 0;
        for (int i = 0; i < a.length; i++) {
            s += a[i] * b[i];
        }
        return s;
    }

    static byte[] toBytes(float[] v) {
        ByteBuffer b = ByteBuffer.allocate(v.length * 4);
        b.asFloatBuffer().put(v);
        return b.array();
    }

    static float[] fromBytes(byte[] b) {
        float[] v = new float[b.length / 4];
        ByteBuffer.wrap(b).asFloatBuffer().get(v);
        return v;
    }

    private static String cleanName(String name) {
        String n = name.strip().replaceAll("\\s+", " ");
        if (n.isEmpty() || n.length() > 60) {
            throw ApiException.badRequest("El nombre debe tener entre 1 y 60 caracteres");
        }
        return n;
    }

    /** Minúsculas y sin tildes, para comparar nombres. */
    static String fold(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).strip();
    }
}
