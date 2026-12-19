package com.extralife.server;

import com.extralife.server.common.Hashing;
import com.extralife.server.pairing.PairingService;
import com.extralife.server.recovery.IndexRebuildService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Flujo completo: emparejar → preflight → subida por trozos con reanudación → verificación → descarga. */
@SpringBootTest
@AutoConfigureMockMvc
class UploadFlowIT {

    // SQLite mantiene el archivo abierto hasta que se cierra el contexto: no se limpia al final.
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path tmp;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("extralife.data-dir", () -> tmp.resolve("data").toString());
        r.add("extralife.default-root", () -> tmp.resolve("archivo").toString());
        r.add("extralife.port-routing", () -> "false");
        r.add("spring.datasource.url", () -> "jdbc:sqlite:" + tmp.resolve("test.db").toString().replace('\\', '/'));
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
    IndexRebuildService rebuild;
    @Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void flujoCompleto() throws Exception {
        // Margen bajo para que la prueba no dependa del espacio libre real del disco.
        mvc.perform(put("/admin/api/settings").header("X-ExtraLife-Admin", "1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"space.minFreeBytes\":\"1024\"}")).andExpect(status().isOk());

        // Sin ventana abierta no se puede emparejar
        mvc.perform(post("/api/v1/pair").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"x\"}"))
                .andExpect(status().isForbidden());
        PairingService.Session s = pairing.open();
        JsonNode pair = body(mvc.perform(post("/api/v1/pair").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("code", s.code(), "deviceName", "Pixel 8 Pro", "model", "husky"))))
                .andExpect(status().isOk()).andReturn());
        String token = "Bearer " + pair.get("token").asText();

        // Sin token → 401
        mvc.perform(get("/api/v1/server/info")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/server/info").header("Authorization", token)).andExpect(status().isOk());

        byte[] data = new byte[1_500_000];
        new Random(7).nextBytes(data);
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));

        JsonNode pre = body(mvc.perform(post("/api/v1/uploads/preflight").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[{\"sha256\":\"" + sha + "\",\"size\":" + data.length + "}]}"))
                .andExpect(status().isOk()).andReturn());
        assertThat(pre.get("bytesToUpload").asLong()).isEqualTo(data.length);

        String init = json.writeValueAsString(Map.of("sha256", sha, "size", data.length, "metadata", Map.of(
                "originalName", "PXL_2024:01.jpg", "relativePath", "DCIM/Camera/", "mimeType", "image/jpeg",
                "mediaType", "image", "dateTaken", 1704104100123L, "dateModified", 1704104101L)));
        JsonNode st = body(mvc.perform(post("/api/v1/uploads").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(init)).andExpect(status().isOk()).andReturn());
        String id = st.get("uploadId").asText();

        // Primer trozo
        byte[] c1 = Arrays.copyOfRange(data, 0, 1_000_000);
        mvc.perform(put("/api/v1/uploads/" + id + "/chunks").param("offset", "0").header("Authorization", token)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(c1)).andExpect(status().isOk());
        // Repetirlo es idempotente
        mvc.perform(put("/api/v1/uploads/" + id + "/chunks").param("offset", "0").header("Authorization", token)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(c1)).andExpect(status().isOk());
        // Offset por delante → 409 con el offset correcto
        JsonNode conflict = body(mvc.perform(put("/api/v1/uploads/" + id + "/chunks").param("offset", "1200000")
                .header("Authorization", token).contentType(MediaType.APPLICATION_OCTET_STREAM).content(new byte[10]))
                .andExpect(status().isConflict()).andReturn());
        assertThat(conflict.get("receivedBytes").asLong()).isEqualTo(1_000_000);

        // Reanudar: init devuelve los bytes ya recibidos
        JsonNode resumed = body(mvc.perform(post("/api/v1/uploads").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(init)).andExpect(status().isOk()).andReturn());
        assertThat(resumed.get("uploadId").asText()).isEqualTo(id);
        assertThat(resumed.get("receivedBytes").asLong()).isEqualTo(1_000_000);

        byte[] c2 = Arrays.copyOfRange(data, 1_000_000, data.length);
        mvc.perform(put("/api/v1/uploads/" + id + "/chunks").param("offset", "1000000").header("Authorization", token)
                .header("X-Chunk-SHA256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(c2)))
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(c2)).andExpect(status().isOk());

        JsonNode done = body(mvc.perform(post("/api/v1/uploads/" + id + "/complete").header("Authorization", token))
                .andExpect(status().isOk()).andReturn());
        assertThat(done.get("status").asText()).isEqualTo("VERIFIED");
        String storedPath = done.get("storedPath").asText();
        assertThat(storedPath).endsWith("DCIM/Camera/PXL_2024_01.jpg");

        // El archivo es idéntico byte a byte, con manifiesto y fechas
        Path file = tmp.resolve("archivo").resolve(storedPath);
        assertThat(Files.readAllBytes(file)).isEqualTo(data);
        assertThat(Files.getLastModifiedTime(file)).isEqualTo(FileTime.fromMillis(1704104101000L));
        Path manifest = file.getParent().resolve(".extralife").resolve("PXL_2024_01.jpg.json");
        JsonNode m = json.readTree(manifest.toFile());
        assertThat(m.get("originalName").asText()).isEqualTo("PXL_2024:01.jpg");
        assertThat(m.get("sha256").asText()).isEqualTo(sha);

        // Subir de nuevo el mismo archivo → ya archivado (sin duplicados)
        JsonNode again = body(mvc.perform(post("/api/v1/uploads").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(init)).andExpect(status().isOk()).andReturn());
        assertThat(again.get("status").asText()).isEqualTo("ALREADY_STORED");

        // Descarga del original
        long assetId = done.get("assetId").asLong();
        MvcResult dl = mvc.perform(get("/api/v1/assets/" + assetId + "/content").header("Authorization", token))
                .andExpect(status().isOk()).andReturn();
        assertThat(Hashing.sha256Hex(new String(new char[0])).length()).isEqualTo(64);
        assertThat(dl.getResponse().getContentAsByteArray()).isEqualTo(data);

        // Reconstruir el índice solo con los manifiestos
        jdbc.update("DELETE FROM asset");
        IndexRebuildService.Result r = rebuild.rebuild();
        assertThat(r.assets()).isEqualTo(1);
        JsonNode page = body(mvc.perform(get("/api/v1/assets").header("Authorization", token))
                .andExpect(status().isOk()).andReturn());
        assertThat(page.get("items").get(0).get("sha256").asText()).isEqualTo(sha);
    }

    @Test
    void hashIncorrectoSeRechaza() throws Exception {
        mvc.perform(put("/admin/api/settings").header("X-ExtraLife-Admin", "1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"space.minFreeBytes\":\"1024\"}")).andExpect(status().isOk());
        PairingService.Session s = pairing.open();
        JsonNode pair = body(mvc.perform(post("/api/v1/pair").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + s.code() + "\",\"deviceName\":\"Otro\"}")).andExpect(status().isOk()).andReturn());
        String token = "Bearer " + pair.get("token").asText();
        byte[] data = "hola mundo".getBytes();
        String fakeSha = "0".repeat(64);
        JsonNode st = body(mvc.perform(post("/api/v1/uploads").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("sha256", fakeSha, "size", data.length,
                        "metadata", Map.of("originalName", "a.jpg"))))).andExpect(status().isOk()).andReturn());
        String id = st.get("uploadId").asText();
        mvc.perform(put("/api/v1/uploads/" + id + "/chunks").param("offset", "0").header("Authorization", token)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).content(data)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/uploads/" + id + "/complete").header("Authorization", token))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void preflightBloqueaSiNoHayEspacio() throws Exception {
        mvc.perform(put("/admin/api/settings").header("X-ExtraLife-Admin", "1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"space.minFreeBytes\":\"1024\"}")).andExpect(status().isOk());
        PairingService.Session s = pairing.open();
        JsonNode pair = body(mvc.perform(post("/api/v1/pair").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + s.code() + "\",\"deviceName\":\"Grande\"}")).andExpect(status().isOk()).andReturn());
        String token = "Bearer " + pair.get("token").asText();
        long enorme = 1L << 52; // 4 PiB
        JsonNode pre = body(mvc.perform(post("/api/v1/uploads/preflight").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[{\"sha256\":\"" + "a".repeat(64) + "\",\"size\":" + enorme + "}]}"))
                .andExpect(status().isOk()).andReturn());
        assertThat(pre.get("allowed").asBoolean()).isFalse();
        assertThat(pre.get("reason").asText()).contains("Espacio insuficiente");
        mvc.perform(post("/api/v1/uploads").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("sha256", "a".repeat(64), "size", enorme,
                        "metadata", Map.of("originalName", "big.mp4"))))).andExpect(status().isInsufficientStorage());
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }
}
