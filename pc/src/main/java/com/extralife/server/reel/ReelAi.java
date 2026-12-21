package com.extralife.server.reel;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.extralife.server.reel.ReelPlanner.Candidate;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Guion opcional con Claude. Para gastar lo mínimo, el PC ya ha elegido y descrito los momentos en local;
 * a la IA solo le llega una línea corta por momento (id, mes, foto/vídeo, favorito y dos palabras de escena)
 * y devuelve un JSON pequeño: título, qué momentos usar y hasta 4 rótulos. Nunca se envían fotos ni vídeos.
 */
final class ReelAi {

    private static final Logger log = LoggerFactory.getLogger(ReelAi.class);
    private static final Locale ES = Locale.forLanguageTag("es-ES");

    record Script(String title, List<Long> order, Map<Long, String> captions, long inputTokens, long outputTokens) {
    }

    private ReelAi() {
    }

    static Script write(String apiKey, String model, int year, int slots, String prompt,
                        List<Candidate> chosen, List<Candidate> alternates) throws Exception {
        StringBuilder list = new StringBuilder();
        for (Candidate c : chosen) {
            line(list, c, "");
        }
        for (Candidate c : alternates) {
            line(list, c, "alt");
        }
        String system = """
                Eres editor de reels de Instagram. Recibes momentos de un año (id|mes|tipo F=foto V=vídeo|★ favorito|escenas|P=personas|alt=reserva).
                Elige exactamente %d ids (prefiere vídeos, favoritos, variedad de escenas y personas; puedes cambiar momentos por reservas).
                Responde SOLO con JSON compacto: {"title":"máx 4 palabras","ids":[...],"captions":{"id":"máx 3 palabras"}} con como mucho 4 rótulos.
                Sin explicaciones.""".formatted(slots);
        String user = "Año " + year + ". Petición: " + (prompt == null || prompt.isBlank()
                ? "reel alegre con lo mejor del año" : prompt.strip()) + "\n" + list;

        AnthropicClient client = AnthropicOkHttpClient.builder().apiKey(apiKey).build();
        try {
            MessageCreateParams params = MessageCreateParams.builder()
                    .model(model)
                    .maxTokens(2000L)
                    .system(system)
                    .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
                    .addUserMessage(user)
                    .build();
            Message res = client.messages().create(params);
            String text = res.content().stream().flatMap(b -> b.text().stream()).map(t -> t.text())
                    .reduce("", String::concat);
            int a = text.indexOf('{');
            int b = text.lastIndexOf('}');
            if (a < 0 || b <= a) {
                throw new IllegalStateException("La IA no devolvió un guion válido");
            }
            JsonNode j = new ObjectMapper().readTree(text.substring(a, b + 1));
            Set<Long> valid = new LinkedHashSet<>();
            chosen.forEach(c -> valid.add(c.asset().id()));
            alternates.forEach(c -> valid.add(c.asset().id()));
            List<Long> ids = new ArrayList<>();
            j.path("ids").forEach(n -> {
                if (valid.contains(n.asLong()) && !ids.contains(n.asLong())) {
                    ids.add(n.asLong());
                }
            });
            Map<Long, String> caps = new HashMap<>();
            j.path("captions").fields().forEachRemaining(e -> {
                try {
                    long id = Long.parseLong(e.getKey());
                    String t = e.getValue().asText("").strip();
                    if (valid.contains(id) && !t.isEmpty() && caps.size() < 4) {
                        caps.put(id, t.length() > 32 ? t.substring(0, 32) : t);
                    }
                } catch (NumberFormatException ignored) {
                    // id no numérico: se ignora
                }
            });
            String title = j.path("title").asText("").strip();
            long in = res.usage().inputTokens();
            long out = res.usage().outputTokens();
            log.info("Reel: guion con IA ({}), {} tokens de entrada y {} de salida", model, in, out);
            return new Script(title.isEmpty() ? null : (title.length() > 40 ? title.substring(0, 40) : title), ids, caps, in, out);
        } finally {
            client.close();
        }
    }

    private static void line(StringBuilder sb, Candidate c, String extra) {
        boolean video = "video".equals(c.asset().mediaType());
        sb.append(c.asset().id()).append('|')
                .append(c.day().getMonth().getDisplayName(TextStyle.SHORT, ES)).append('|')
                .append(video ? 'V' : 'F').append('|')
                .append(c.asset().favorite() ? "★" : "").append('|')
                .append(String.join(",", c.tags())).append('|')
                .append(c.people() ? "P" : "")
                .append(extra.isEmpty() ? "" : "|" + extra).append('\n');
    }
}
