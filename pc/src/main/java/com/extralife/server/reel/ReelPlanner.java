package com.extralife.server.reel;

import com.extralife.server.asset.Asset;
import com.extralife.server.asset.AssetRepository;
import com.extralife.server.search.SearchService;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Elige los mejores momentos de un año sin salir del PC. Puntúa cada foto y vídeo con:
 * favorito, si es vídeo (se priorizan), «parece un buen momento» según CLIP (y no una captura o un documento),
 * presencia de personas y, si hay indicación del usuario, su parecido con ella. Luego reparte la selección
 * por meses, días y escenas distintas, y la ordena cronológicamente con tarjetas de enlace generadas.
 */
@Component
public class ReelPlanner {

    static final double PHOTO_SECONDS = 1.6;
    static final double VIDEO_SECONDS = 2.6;
    static final double CARD_SECONDS = 1.4;
    static final double TITLE_SECONDS = 2.0;

    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final Locale ES = Locale.forLanguageTag("es-ES");

    /** Escenas para etiquetar cada momento (el guion con IA solo recibe estas palabras, nunca imágenes). */
    static final List<String> TAGS = List.of("playa", "montaña", "ciudad", "comida", "fiesta", "concierto", "perro", "gato",
            "atardecer", "nieve", "coche", "amigos", "familia", "bebé", "deporte", "naturaleza", "noche", "viaje", "boda",
            "cumpleaños", "museo", "piscina", "bosque", "río", "mar", "selfie", "grupo de personas");

    private static final List<String> GOOD = List.of("un momento especial y feliz", "un paisaje espectacular",
            "amigos riendo juntos", "una celebración", "un viaje inolvidable", "una foto preciosa");
    private static final List<String> BAD = List.of("una captura de pantalla", "un documento o un recibo", "texto en una pantalla",
            "una foto borrosa", "un meme", "un código QR");
    private static final String PEOPLE = "personas sonriendo";

    public enum Kind { TITLE, CARD, PHOTO, VIDEO }

    /** Un fragmento del reel. Para TITLE/CARD, {@code asset} es la foto de fondo (puede ser null). */
    public record Segment(Kind kind, Asset asset, double seconds, String text, String subtitle) {
    }

    public record Candidate(Asset asset, double score, LocalDate day, List<String> tags, boolean people) {
    }

    public record Plan(int year, String title, List<Segment> segments, List<Candidate> chosen, List<Candidate> alternates) {
        public double seconds() {
            return segments.stream().mapToDouble(Segment::seconds).sum();
        }
    }

    private final AssetRepository assets;
    private final SearchService search;
    private final Map<String, float[]> textCache = new HashMap<>();

    public ReelPlanner(AssetRepository assets, SearchService search) {
        this.assets = assets;
        this.search = search;
    }

    public Plan plan(int year, int seconds, String prompt) throws Exception {
        long from = LocalDate.of(year, 1, 1).atStartOfDay(ZONE).toInstant().toEpochMilli();
        long to = LocalDate.of(year + 1, 1, 1).atStartOfDay(ZONE).toInstant().toEpochMilli();
        List<Asset> all = new ArrayList<>();
        assets.forEach(a -> {
            Long t = a.dateTaken();
            if (t != null && t >= from && t < to && ("image".equals(a.mediaType()) || "video".equals(a.mediaType()))
                    && !isJunkPath(a)) {
                all.add(a);
            }
        });
        if (all.isEmpty()) {
            throw new IllegalStateException("No hay fotos ni vídeos de " + year + " en el archivo");
        }

        boolean clip = search.textReady();
        List<float[]> good = clip ? GOOD.stream().map(this::text).toList() : List.of();
        List<float[]> bad = clip ? BAD.stream().map(this::text).toList() : List.of();
        float[] people = clip ? text(PEOPLE) : null;
        float[] wish = clip && prompt != null && !prompt.isBlank() ? text(prompt.strip()) : null;
        List<float[]> tagVecs = clip ? TAGS.stream().map(this::text).toList() : List.of();

        List<Candidate> cands = new ArrayList<>();
        for (Asset a : all) {
            float[] v = search.vector(a.id());
            double score = 0;
            if (a.favorite()) {
                score += 3.0;
            }
            if ("video".equals(a.mediaType())) {
                score += 2.0;
            }
            boolean hasPeople = false;
            List<String> tags = List.of();
            if (v != null) {
                double g = max(v, good);
                double b = max(v, bad);
                if (b > g + 0.02) {
                    continue; // captura, documento, meme…
                }
                score += (g - b) * 25;
                hasPeople = dot(v, people) > 0.24;
                if (wish != null) {
                    score += (dot(v, wish) - 0.2) * 40;
                }
                tags = topTags(v, tagVecs);
            }
            LocalDate day = Instant.ofEpochMilli(a.dateTaken()).atZone(ZONE).toLocalDate();
            cands.add(new Candidate(a, score, day, tags, hasPeople));
        }
        cands.sort(Comparator.comparingDouble(Candidate::score).reversed());

        // Cuántos fragmentos caben: ~55 % vídeo si los hay
        double budget = seconds - TITLE_SECONDS - CARD_SECONDS; // título + cierre
        int cards = cardsFor(seconds);   // tarjetas de enlace por estación
        budget -= cards * CARD_SECONDS;
        long videos = cands.stream().filter(c -> "video".equals(c.asset().mediaType())).count();
        double vShare = videos == 0 ? 0 : Math.min(0.55, videos / (double) cands.size() + 0.35);
        double avg = vShare * VIDEO_SECONDS + (1 - vShare) * PHOTO_SECONDS;
        int slots = Math.max(3, (int) Math.floor(budget / avg));
        int wantVideos = (int) Math.round(slots * vShare);

        List<Candidate> chosen = pick(cands, slots, wantVideos);
        List<Candidate> alternates = cands.stream().filter(c -> !chosen.contains(c)).limit(20).toList();
        chosen.sort(Comparator.comparing((Candidate c) -> c.asset().dateTaken()));
        return new Plan(year, defaultTitle(year), build(year, chosen, cards, defaultTitle(year), Map.of()), chosen, alternates);
    }

    /** Selección variada: máx. 2 por día, sin casi-duplicados, repartida por meses. */
    private List<Candidate> pick(List<Candidate> cands, int slots, int wantVideos) {
        List<Candidate> out = new ArrayList<>();
        Map<LocalDate, Integer> perDay = new HashMap<>();
        Map<Integer, Integer> perMonth = new HashMap<>();
        long months = cands.stream().map(c -> c.day().getMonthValue()).distinct().count();
        int monthCap = (int) Math.ceil(slots / (double) Math.max(1, months) * 1.8);
        int[] videos = {0};
        for (int pass = 0; pass < 2 && out.size() < slots; pass++) {
            for (Candidate c : cands) {
                if (out.size() >= slots) {
                    break;
                }
                if (out.contains(c)) {
                    continue;
                }
                boolean video = "video".equals(c.asset().mediaType());
                int photosLeft = slots - wantVideos;
                if (pass == 0 && !video && out.size() - videos[0] >= photosLeft) {
                    continue; // deja sitio a los vídeos
                }
                if (perDay.getOrDefault(c.day(), 0) >= (pass == 0 ? 2 : 3)) {
                    continue;
                }
                if (pass == 0 && perMonth.getOrDefault(c.day().getMonthValue(), 0) >= monthCap) {
                    continue;
                }
                if (nearDuplicate(c, out)) {
                    continue;
                }
                out.add(c);
                perDay.merge(c.day(), 1, Integer::sum);
                perMonth.merge(c.day().getMonthValue(), 1, Integer::sum);
                if (video) {
                    videos[0]++;
                }
            }
        }
        return out;
    }

    private boolean nearDuplicate(Candidate c, List<Candidate> chosen) {
        float[] v = search.vector(c.asset().id());
        if (v == null) {
            return false;
        }
        for (Candidate o : chosen) {
            float[] w = search.vector(o.asset().id());
            if (w != null && dot(v, w) > 0.92) {
                return true;
            }
        }
        return false;
    }

    /**
     * Monta los fragmentos: título, momentos en orden con una tarjeta al empezar cada estación (si caben) y cierre.
     * {@code captions}: textos opcionales por id de archivo (del guion con IA).
     */
    List<Segment> build(int year, List<Candidate> chosen, int cards, String title, Map<Long, String> captions) {
        List<Segment> segs = new ArrayList<>();
        Asset cover = chosen.stream().max(Comparator.comparingDouble(Candidate::score)).map(Candidate::asset).orElse(null);
        segs.add(new Segment(Kind.TITLE, cover, TITLE_SECONDS, title, title.contains(String.valueOf(year)) ? "Lo mejor del año" : String.valueOf(year)));
        Map<Integer, List<Candidate>> bySeason = new LinkedHashMap<>();
        for (Candidate c : chosen) {
            bySeason.computeIfAbsent(season(c.day()), k -> new ArrayList<>()).add(c);
        }
        int cardsLeft = cards;
        boolean first = true;
        for (var e : bySeason.entrySet()) {
            if (!first && cardsLeft > 0 && e.getValue().size() >= 2) {
                Candidate head = e.getValue().getFirst();
                segs.add(new Segment(Kind.CARD, head.asset(), CARD_SECONDS, seasonName(e.getKey()),
                        head.day().getMonth().getDisplayName(TextStyle.FULL, ES)));
                cardsLeft--;
            }
            first = false;
            for (Candidate c : e.getValue()) {
                boolean video = "video".equals(c.asset().mediaType());
                String cap = captions.get(c.asset().id());
                segs.add(new Segment(video ? Kind.VIDEO : Kind.PHOTO, c.asset(), video ? VIDEO_SECONDS : PHOTO_SECONDS,
                        cap, null));
            }
        }
        segs.add(new Segment(Kind.CARD, cover, CARD_SECONDS, "Hasta el próximo año", "ExtraLife · " + year));
        return segs;
    }

    static int cardsFor(int seconds) {
        return seconds >= 45 ? 3 : seconds >= 30 ? 1 : 0;
    }

    static String defaultTitle(int year) {
        return "Mi " + year;
    }

    private static int season(LocalDate d) {
        return switch (d.getMonthValue()) {
            case 3, 4, 5 -> 1;
            case 6, 7, 8 -> 2;
            case 9, 10, 11 -> 3;
            default -> d.getMonthValue() == 12 ? 4 : 0;
        };
    }

    private static String seasonName(int s) {
        return switch (s) {
            case 1 -> "Primavera";
            case 2 -> "Verano";
            case 3 -> "Otoño";
            default -> "Invierno";
        };
    }

    private static boolean isJunkPath(Asset a) {
        String p = (a.originalRelativePath() == null ? "" : a.originalRelativePath()).toLowerCase(Locale.ROOT);
        return p.contains("screenshot") || p.contains("captura") || p.contains("screen_record") || p.contains("screenrecord");
    }

    private List<String> topTags(float[] v, List<float[]> tagVecs) {
        record T(String t, double s) {
        }
        List<T> ts = new ArrayList<>();
        for (int i = 0; i < tagVecs.size(); i++) {
            ts.add(new T(TAGS.get(i), dot(v, tagVecs.get(i))));
        }
        ts.sort(Comparator.comparingDouble(T::s).reversed());
        return ts.stream().limit(2).map(T::t).toList();
    }

    private synchronized float[] text(String s) {
        return textCache.computeIfAbsent(s, k -> {
            try {
                return search.embedText(k);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static double max(float[] v, List<float[]> qs) {
        double m = -1;
        for (float[] q : qs) {
            m = Math.max(m, dot(v, q));
        }
        return m;
    }

    static double dot(float[] a, float[] b) {
        if (a == null || b == null) {
            return 0;
        }
        double s = 0;
        for (int i = 0; i < a.length; i++) {
            s += a[i] * b[i];
        }
        return s;
    }
}
