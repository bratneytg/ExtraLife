package com.extralife.server.people;

import com.extralife.server.asset.AssetRepository;
import com.extralife.server.pairing.PairingService;
import com.extralife.server.recovery.IndexRebuildService;
import com.extralife.server.storage.ArchiveStorage;
import com.extralife.server.storage.Manifest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Agrupado, nombres, correcciones y búsqueda por persona, con vectores simulados (sin descargar los modelos). */
@SpringBootTest
@AutoConfigureMockMvc
class PeopleIT {

    @TempDir(cleanup = CleanupMode.NEVER)
    static Path tmp;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("extralife.data-dir", () -> tmp.resolve("data").toString());
        r.add("extralife.default-root", () -> tmp.resolve("archivo").toString());
        r.add("extralife.port-routing", () -> "false");
        r.add("spring.datasource.url", () -> "jdbc:sqlite:" + tmp.resolve("test.db").toString().replace('\\', '/') + "?busy_timeout=15000&foreign_keys=on");
    }

    @BeforeAll
    static void dirs() throws Exception {
        Files.createDirectories(tmp.resolve("data/logs"));
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    PairingService pairing;
    @Autowired
    PeopleService people;
    @Autowired
    AssetRepository assets;
    @Autowired
    ArchiveStorage storage;
    @Autowired
    IndexRebuildService rebuild;
    @Autowired
    JdbcTemplate jdbc;

    private final Random random = new Random(3);
    private final float[] ana = identity();
    private final float[] luis = identity();
    private final float[] eva = identity();
    private String phone;
    private String tablet;
    private int shots;

    @BeforeEach
    void clean() throws Exception {
        for (String t : List.of("face", "face_scan", "person", "asset", "device")) {
            jdbc.update("DELETE FROM " + t);
        }
        people.wipe();
        phone = pair("Pixel");
        tablet = pair("Tablet");
    }

    @Test
    void agrupaNombraYBusca() throws Exception {
        long both = shot(phone, ana, luis);
        long soloAna = shot(phone, ana);
        long otraAna = shot(phone, ana);
        long soloLuis = shot(phone, luis);
        shot(tablet, eva);
        people.consolidate();

        List<PeopleService.Person> all = people.list(null, false);
        assertThat(all).extracting(PeopleService.Person::photos).containsExactly(3L, 2L, 1L);
        assertThat(all).allMatch(p -> p.name() == null);
        long idAna = all.get(0).id();
        long idLuis = all.get(1).id();

        // El móvil pone nombre a quien sale en sus fotos, y no ve a quien solo está en otro dispositivo
        JsonNode mine = body(get("/api/v1/people").header("Authorization", phone));
        assertThat(mine.get("people")).hasSize(2);
        body(put("/api/v1/people/" + idAna).header("Authorization", phone).content("{\"name\":\"  Ana   María \"}"));
        mvc.perform(put("/api/v1/people/" + all.get(2).id()).header("Authorization", phone)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"X\"}")).andExpect(status().isNotFound());
        people.rename(idLuis, "Luis");
        assertThat(ids(body(get("/api/v1/people/" + idAna + "/assets").header("Authorization", phone)).get("assetIds")))
                .containsExactlyInAnyOrder(both, soloAna, otraAna);

        // Búsqueda por nombre: sin tildes, por nombre de pila y con varias personas; no necesita los modelos de contenido
        assertThat(hits("ana maria")).containsExactlyInAnyOrder(both, soloAna, otraAna);
        assertThat(hits("Ana")).hasSize(3);
        assertThat(hits("fotos de Ana y luis")).containsExactly(both);
        assertThat(people.parse("Luis en la playa", null).rest()).isEqualTo("en la playa");
        assertThat(people.parse("luisa", null).people()).isEmpty();

        // La biblioteca del panel filtra por persona
        JsonNode page = body(get("/admin/api/library").param("people", String.valueOf(idAna), String.valueOf(idLuis)));
        assertThat(page.get("total").asLong()).isEqualTo(1);
        assertThat(page.get("items").get(0).get("id").asLong()).isEqualTo(both);
        assertThat(people.details(idAna).together()).extracting(PeopleService.Together::name).containsExactly("Luis");
        assertThat(soloLuis).isPositive();
    }

    @Test
    void correcciones() throws Exception {
        long a1 = shot(phone, ana);
        shot(phone, ana);
        long idAna = people.list(null, false).getFirst().id();
        people.rename(idAna, "Ana");

        // «No es Ana»: sale de su grupo y no vuelve solo, ni al llegar más fotos
        assertThat(people.removeFrom(idAna, List.of(a1))).isEqualTo(1);
        shot(phone, ana);
        people.consolidate();
        assertThat(people.photosWith(List.of(idAna), null)).hasSize(2).doesNotContain(a1);

        // Pero si el usuario dice que sí lo es, vuelve
        long face = people.facesIn(a1).getFirst().id();
        people.setFace(face, "ana");
        assertThat(people.photosWith(List.of(idAna), null)).hasSize(3).contains(a1);
        assertThat(people.facesIn(a1).getFirst().confirmed()).isTrue();

        // Poner a otro grupo un nombre que ya existe los une
        shot(phone, luis);
        long idLuis = people.list(null, false).stream().filter(p -> p.name() == null).findFirst().orElseThrow().id();
        assertThat(people.rename(idLuis, "ANA").id()).isEqualTo(idAna);
        assertThat(people.list(null, false)).hasSize(1).first().extracting(PeopleService.Person::photos).isEqualTo(4L);

        // Ocultar
        people.setHidden(idAna, true);
        assertThat(people.list(null, false)).isEmpty();
        assertThat(people.list(null, true)).hasSize(1);
    }

    @Test
    void losNombresVanAlManifiestoYSeRecuperan() throws Exception {
        long id = shot(phone, ana, luis);
        String sha = assets.findById(id).orElseThrow().sha256();
        Path file = storage.resolveStored(assets.findById(id).orElseThrow().storedRelPath());
        List<PeopleService.FaceInPhoto> faces = people.facesIn(id);
        people.setFace(faces.getFirst().id(), "Ana");
        awaitTags(file, 1);
        Manifest.PersonTag tag = storage.readManifest(file).orElseThrow().people().getFirst();
        assertThat(tag.name()).isEqualTo("Ana");
        assertThat(tag.confirmed()).isTrue();

        // Marcar favorita conserva las personas
        body(post("/admin/api/library/favorite").content("{\"ids\":[" + id + "],\"favorite\":true}"));
        assertThat(storage.readManifest(file).orElseThrow().people()).hasSize(1);

        // Reconstruir el índice conserva las caras (van por SHA-256)
        rebuild.rebuild();
        long again = assets.findByDeviceAndSha(deviceId(phone), sha).orElseThrow().id();
        assertThat(people.facesIn(again)).extracting(PeopleService.FaceInPhoto::name).contains("Ana");

        // Base de datos perdida: al volver a analizar, el nombre sale del manifiesto
        jdbc.update("DELETE FROM face");
        jdbc.update("DELETE FROM face_scan");
        jdbc.update("DELETE FROM person");
        people.loadGroups();
        List<FaceEngine.Face> found = List.of(face(0, vary(ana)), face(1, vary(luis)));
        people.store(sha, found, storage.readManifest(file).orElseThrow().people());
        assertThat(people.facesIn(again)).extracting(PeopleService.FaceInPhoto::name).containsExactly("Ana", null);

        // Borrar los datos de rostros también limpia los manifiestos
        people.wipe();
        awaitTags(file, 0);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM face", Integer.class)).isZero();
    }

    @Test
    void noAnalizaNadaSinActivarlo() {
        assertThat(people.enabled()).isFalse();
        assertThat(people.status().modelsPresent()).isFalse();
    }

    // ---------------------------------------------------------------- apoyo

    private void awaitTags(Path file, int n) throws Exception {
        for (int i = 0; i < 100; i++) {
            List<Manifest.PersonTag> t = storage.readManifest(file).orElseThrow().people();
            if ((t == null ? 0 : t.size()) == n) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("El manifiesto no llegó a tener " + n + " personas");
    }

    private float[] identity() {
        float[] v = new float[128];
        for (int i = 0; i < v.length; i++) {
            v[i] = (float) random.nextGaussian();
        }
        return FaceEngine.normalize(v);
    }

    private float[] vary(float[] v) {
        float[] o = v.clone();
        for (int i = 0; i < o.length; i++) {
            o[i] += (float) (random.nextGaussian() * 0.04);
        }
        return FaceEngine.normalize(o);
    }

    private static FaceEngine.Face face(int slot, float[] v) {
        return new FaceEngine.Face(0.1 + slot * 0.3, 0.2, 0.2, 0.25, 100, v);
    }

    private long shot(String token, float[]... who) throws Exception {
        String device = deviceId(token);
        byte[] raw = new byte[32];
        random.nextBytes(raw);
        String sha = HexFormat.of().formatHex(raw);
        String name = "foto" + (++shots) + ".jpg";
        String folder = jdbc.queryForObject("SELECT folder_name FROM device WHERE id = ?", String.class, device);
        Path file = storage.ensureRoot().resolve(folder).resolve("DCIM").resolve(name);
        Files.createDirectories(file.getParent());
        Files.write(file, raw);
        Manifest m = new Manifest(Manifest.FORMAT, device, name, "DCIM/", name, sha, raw.length, "image/jpeg", "image",
                1_700_000_000_000L + shots, null, null, 100, 100, 0, false, null, null, null, "2026-01-01T00:00:00Z", null);
        storage.writeManifest(file, m);
        long id = assets.insert(device, m, folder + "/DCIM/" + name);
        FaceEngine.Face[] faces = new FaceEngine.Face[who.length];
        Arrays.setAll(faces, i -> face(i, vary(who[i])));
        people.store(sha, List.of(faces), List.of());
        return id;
    }

    private final Map<String, String> devices = new HashMap<>();

    private String pair(String name) throws Exception {
        PairingService.Session s = pairing.open();
        JsonNode p = body(post("/api/v1/pair").content(json.writeValueAsString(Map.of("code", s.code(), "deviceName", name, "model", "x"))));
        String token = "Bearer " + p.get("token").asText();
        devices.put(token, p.get("deviceId").asText());
        // El descriptor permite reconstruir el índice
        String folder = jdbc.queryForObject("SELECT folder_name FROM device WHERE id = ?", String.class, devices.get(token));
        Path meta = storage.ensureRoot().resolve(folder).resolve(ArchiveStorage.META_DIR);
        Files.createDirectories(meta);
        json.writeValue(meta.resolve("device.json").toFile(), Map.of("deviceId", devices.get(token), "name", name));
        return token;
    }

    private String deviceId(String token) {
        return devices.get(token);
    }

    private List<Long> hits(String q) throws Exception {
        return ids(body(get("/api/v1/search").param("q", q).header("Authorization", phone)).get("hits"));
    }

    private static List<Long> ids(JsonNode array) {
        List<Long> out = new java.util.ArrayList<>();
        array.forEach(n -> out.add(n.has("assetId") ? n.get("assetId").asLong() : n.asLong()));
        return out;
    }

    private JsonNode body(MockHttpServletRequestBuilder req) throws Exception {
        return json.readTree(mvc.perform(req.contentType(MediaType.APPLICATION_JSON).header("X-ExtraLife-Admin", "1"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }
}
