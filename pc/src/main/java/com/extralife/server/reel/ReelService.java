package com.extralife.server.reel;

import com.extralife.server.reel.ReelPlanner.Candidate;
import com.extralife.server.reel.ReelPlanner.Plan;
import com.extralife.server.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** Genera reels del año en segundo plano (uno a la vez) y los guarda en {@code <raíz del archivo>/../Reels}. */
@Service
public class ReelService {

    private static final Logger log = LoggerFactory.getLogger(ReelService.class);
    public static final String AI_KEY = "reel.aiKey";
    public static final String AI_MODEL = "reel.aiModel";
    public static final String MUSIC = "reel.music";
    public static final String DEFAULT_MODEL = "claude-opus-5-5";
    public static final Set<Integer> DURATIONS = Set.of(15, 30, 60, 90);

    public record Request(int year, int seconds, String prompt, boolean useAi, boolean music) {
    }

    public record Status(boolean running, String step, double progress, String error, String output, String aiNote) {
    }

    public record ReelFile(String name, long size, long modified) {
    }

    private final ReelPlanner planner;
    private final ReelRenderer renderer;
    private final SettingsService settings;
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile Status status = new Status(false, null, 0, null, null, null);

    public ReelService(ReelPlanner planner, ReelRenderer renderer, SettingsService settings) {
        this.planner = planner;
        this.renderer = renderer;
        this.settings = settings;
    }

    public Status status() {
        return status;
    }

    public Path folder() {
        Path root = settings.archiveRoot();
        return (root.getParent() != null ? root.getParent() : root).resolve("Reels");
    }

    public List<ReelFile> list() throws Exception {
        Path dir = folder();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<ReelFile> out = new ArrayList<>();
        try (var s = Files.list(dir)) {
            for (Path p : s.filter(f -> f.getFileName().toString().endsWith(".mp4")).toList()) {
                out.add(new ReelFile(p.getFileName().toString(), Files.size(p), Files.getLastModifiedTime(p).toMillis()));
            }
        }
        out.sort(Comparator.comparingLong(ReelFile::modified).reversed());
        return out;
    }

    public Path file(String name) {
        if (name == null || !name.matches("[\\w\\-. ]+\\.mp4")) {
            throw new IllegalArgumentException("Nombre no válido");
        }
        return folder().resolve(name);
    }

    public boolean hasAiKey() {
        String k = settings.get(AI_KEY);
        return k != null && !k.isBlank();
    }

    public void start(Request r) {
        if (!DURATIONS.contains(r.seconds())) {
            throw new IllegalArgumentException("Duración no válida");
        }
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("Ya se está creando un reel");
        }
        status = new Status(true, "Eligiendo los mejores momentos…", 0.02, null, null, null);
        Thread t = new Thread(() -> run(r), "reel");
        t.setDaemon(true);
        t.start();
    }

    private void run(Request r) {
        String aiNote = null;
        try {
            Plan plan = planner.plan(r.year(), r.seconds(), r.prompt());
            var segments = plan.segments();
            if (r.useAi() && hasAiKey()) {
                status = new Status(true, "Escribiendo el guion con IA…", 0.06, null, null, null);
                int slots = plan.chosen().size();
                try {
                    String model = settings.get(AI_MODEL);
                    var script = ReelAi.write(settings.get(AI_KEY).strip(),
                            model == null || model.isBlank() ? DEFAULT_MODEL : model.strip(),
                            r.year(), slots, r.prompt(), plan.chosen(), plan.alternates());
                    Map<Long, Candidate> byId = new HashMap<>();
                    plan.chosen().forEach(c -> byId.put(c.asset().id(), c));
                    plan.alternates().forEach(c -> byId.put(c.asset().id(), c));
                    List<Candidate> picked = new ArrayList<>(script.order().stream().map(byId::get).toList());
                    // Si la IA devolvió menos, se completa con la selección local
                    for (Candidate c : plan.chosen()) {
                        if (picked.size() >= slots) {
                            break;
                        }
                        if (!picked.contains(c)) {
                            picked.add(c);
                        }
                    }
                    if (picked.size() > slots) {
                        picked = new ArrayList<>(picked.subList(0, slots));
                    }
                    picked.sort(Comparator.comparing((Candidate c) -> c.asset().dateTaken()));
                    String title = script.title() != null ? script.title() : plan.title();
                    segments = planner.build(r.year(), picked, ReelPlanner.cardsFor(r.seconds()), title, script.captions());
                    aiNote = "Guion con IA: " + script.inputTokens() + " tokens de entrada y " + script.outputTokens() + " de salida";
                } catch (Exception e) {
                    log.warn("Reel: el guion con IA falló, se usa el local: {}", e.toString());
                    aiNote = "La IA no respondió (" + e.getMessage() + "); se usó la selección local";
                }
            }
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            Path out = folder().resolve("Reel " + r.year() + " " + r.seconds() + "s " + stamp + ".mp4");
            Path music = null;
            if (r.music()) {
                String m = settings.get(MUSIC);
                if (m != null && !m.isBlank() && Files.isRegularFile(Path.of(m.strip()))) {
                    music = Path.of(m.strip());
                }
            }
            final String note = aiNote;
            status = new Status(true, "Montando el vídeo…", 0.1, null, null, note);
            renderer.render(segments, out, music, p -> status = new Status(true, "Montando el vídeo…", 0.1 + p * 0.9, null, null, note));
            log.info("Reel creado: {} ({} fragmentos)", out, segments.size());
            status = new Status(false, "Listo", 1, null, out.getFileName().toString(), note);
        } catch (Exception e) {
            log.warn("Reel: {}", e.toString(), e);
            status = new Status(false, null, 0, e.getMessage(), null, aiNote);
        } finally {
            running.set(false);
        }
    }
}
