package com.extralife.server.pairing;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.common.ApiException;
import com.extralife.server.common.Hashing;
import com.extralife.server.config.ExtraLifeProperties;
import com.extralife.server.device.DeviceService;
import com.extralife.server.net.NetworkService;
import com.extralife.server.settings.SettingsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Emparejamiento: el PC abre una ventana de 5 minutos con un código aleatorio de un solo uso.
 * El QR contiene el código, la huella del certificado TLS y las direcciones del PC.
 */
@Service
public class PairingService {

    public static final Duration WINDOW = Duration.ofMinutes(5);
    private static final int MAX_FAILURES = 10;

    public record Session(String code, Instant expiresAt, String qrText, Map<String, Object> payload) {
    }

    private final DeviceService devices;
    private final NetworkService network;
    private final SettingsService settings;
    private final ExtraLifeProperties props;
    private final ActivityService activity;
    private final ObjectMapper mapper;
    private Session current;
    private int failures;

    public PairingService(DeviceService devices, NetworkService network, SettingsService settings,
                          ExtraLifeProperties props, ActivityService activity, ObjectMapper mapper) {
        this.devices = devices;
        this.network = network;
        this.settings = settings;
        this.props = props;
        this.activity = activity;
        this.mapper = mapper;
    }

    public synchronized Session open() {
        String code = Hashing.randomToken(16);
        Instant exp = Instant.now().plus(WINDOW);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("v", 1);
        payload.put("sid", settings.serverId());
        payload.put("n", settings.get(SettingsService.SERVER_NAME));
        payload.put("c", code);
        payload.put("fp", props.fingerprint());
        payload.put("e", network.endpoints().stream()
                .map(e -> Map.of("t", e.type(), "u", e.url(), "p", e.pinned())).toList());
        payload.put("x", exp.getEpochSecond());
        String text;
        try {
            text = "extralife:" + Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mapper.writeValueAsBytes(payload));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        current = new Session(code, exp, text, payload);
        failures = 0;
        activity.info(null, "PAIRING", "Ventana de emparejamiento abierta durante 5 minutos");
        return current;
    }

    public synchronized Session current() {
        if (current != null && Instant.now().isAfter(current.expiresAt())) {
            current = null;
        }
        return current;
    }

    public synchronized void close() {
        current = null;
    }

    public record PairResult(String deviceId, String token, String serverId, String serverName, String folderName) {
    }

    public synchronized PairResult pair(String code, String deviceName, String model) {
        Session s = current();
        if (s == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PAIRING_CLOSED",
                    "No hay ninguna ventana de emparejamiento abierta en el PC");
        }
        if (!Hashing.constantTimeEquals(s.code(), code)) {
            if (++failures >= MAX_FAILURES) {
                current = null;
                activity.warn(null, "PAIRING", "Demasiados intentos fallidos; ventana cerrada");
            }
            throw new ApiException(HttpStatus.FORBIDDEN, "PAIRING_CODE", "Código de emparejamiento incorrecto");
        }
        current = null;
        DeviceService.Registration reg = devices.register(deviceName, model);
        activity.info(reg.device().id(), "PAIRED", "Dispositivo vinculado: " + reg.device().name());
        return new PairResult(reg.device().id(), reg.token(), settings.serverId(),
                settings.get(SettingsService.SERVER_NAME), reg.device().folderName());
    }

    public byte[] qrPng(String text, int size) {
        try {
            Map<EncodeHintType, Object> hints = Map.of(
                    EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
                    EncodeHintType.CHARACTER_SET, StandardCharsets.UTF_8.name(),
                    EncodeHintType.MARGIN, 2);
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(m, "PNG", out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo generar el QR", e);
        }
    }

    public List<NetworkService.Endpoint> endpoints() {
        return network.endpoints();
    }
}
