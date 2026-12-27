package com.extralife.server.people;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtLoggingLevel;
import ai.onnxruntime.OrtSession;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Detección y reconocimiento de rostros en este PC, sin conexión:
 * YuNet localiza cada cara y sus 5 puntos (ojos, nariz y boca) y SFace la convierte en un vector de 128 números.
 * Dos caras de la misma persona dan vectores con un coseno alto.
 */
public class FaceEngine implements AutoCloseable {

    /** Lado mayor con el que se analiza cada foto: suficiente para rostros pequeños en fotos de grupo. */
    static final int WORK_SIZE = 1600;
    private static final int DET = 640;
    private static final int FACE = 112;
    private static final float MIN_SCORE = 0.75f;
    private static final float NMS = 0.3f;
    private static final int MIN_FACE_PX = 40;
    private static final int MAX_FACES = 40;
    /** Posición de los 5 puntos en el recorte de 112 × 112 con el que se entrenó SFace. */
    private static final double[][] TEMPLATE = {{38.2946, 51.6963}, {73.5318, 51.5014}, {56.0252, 71.7366},
            {41.5493, 92.3655}, {70.7299, 92.2041}};

    /** Rostro en coordenadas de la imagen analizada; {@code points} son x,y de los 5 puntos. */
    public record Detection(float x, float y, float w, float h, float score, float[] points) {
    }

    /** Rostro con posición relativa (0..1) sobre la foto ya girada, calidad y vector normalizado. */
    public record Face(double x, double y, double w, double h, double quality, float[] embedding) {
    }

    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final OrtSession detector;
    private final OrtSession recognizer;

    public FaceEngine(Path detectorModel, Path recognizerModel) throws OrtException {
        try (OrtSession.SessionOptions o = new OrtSession.SessionOptions()) {
            o.setIntraOpNumThreads(Math.max(1, Runtime.getRuntime().availableProcessors() / 2));
            o.setSessionLogLevel(OrtLoggingLevel.ORT_LOGGING_LEVEL_ERROR);
            detector = env.createSession(detectorModel.toString(), o);
            recognizer = env.createSession(recognizerModel.toString(), o);
        }
    }

    public List<Face> analyze(BufferedImage img) throws OrtException {
        List<Face> out = new ArrayList<>();
        for (Detection d : detect(img)) {
            float side = Math.min(d.w(), d.h());
            if (side < MIN_FACE_PX) {
                continue; // gente del fondo: el vector no sería fiable
            }
            double x = clamp(d.x() / img.getWidth());
            double y = clamp(d.y() / img.getHeight());
            double w = clamp((d.x() + d.w()) / img.getWidth()) - x;
            double h = clamp((d.y() + d.h()) / img.getHeight()) - y;
            out.add(new Face(x, y, w, h, d.score() * Math.min(side, 240), embed(img, d.points())));
        }
        return out;
    }

    // ---------------------------------------------------------------- detección (YuNet)

    List<Detection> detect(BufferedImage img) throws OrtException {
        double s = (double) DET / Math.max(img.getWidth(), img.getHeight());
        BufferedImage small = resize(img, Math.max(1, (int) Math.round(img.getWidth() * s)),
                Math.max(1, (int) Math.round(img.getHeight() * s)));
        BufferedImage canvas = new BufferedImage(DET, DET, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        g.drawImage(small, 0, 0, null);
        g.dispose();
        List<Detection> found = new ArrayList<>();
        try (OnnxTensor in = OnnxTensor.createTensor(env, FloatBuffer.wrap(planes(canvas, false)), new long[]{1, 3, DET, DET});
             OrtSession.Result r = detector.run(Map.of(detector.getInputNames().iterator().next(), in))) {
            for (int stride : new int[]{8, 16, 32}) {
                float[][] cls = output(r, "cls_" + stride);
                float[][] obj = output(r, "obj_" + stride);
                float[][] box = output(r, "bbox_" + stride);
                float[][] kps = output(r, "kps_" + stride);
                int cols = DET / stride;
                for (int i = 0; i < cls.length; i++) {
                    float score = (float) Math.sqrt(clamp(cls[i][0]) * clamp(obj[i][0]));
                    if (score < MIN_SCORE) {
                        continue;
                    }
                    int c = i % cols;
                    int row = i / cols;
                    double w = Math.exp(box[i][2]) * stride;
                    double h = Math.exp(box[i][3]) * stride;
                    double x = (c + box[i][0]) * stride - w / 2;
                    double y = (row + box[i][1]) * stride - h / 2;
                    float[] pts = new float[10];
                    for (int k = 0; k < 5; k++) {
                        pts[2 * k] = (float) ((kps[i][2 * k] + c) * stride / s);
                        pts[2 * k + 1] = (float) ((kps[i][2 * k + 1] + row) * stride / s);
                    }
                    found.add(new Detection((float) (x / s), (float) (y / s), (float) (w / s), (float) (h / s), score, pts));
                }
            }
        }
        found.sort(Comparator.comparingDouble(Detection::score).reversed());
        List<Detection> kept = new ArrayList<>();
        for (Detection d : found) {
            if (kept.size() < MAX_FACES && kept.stream().noneMatch(k -> iou(k.x(), k.y(), k.w(), k.h(), d.x(), d.y(), d.w(), d.h()) > NMS)) {
                kept.add(d);
            }
        }
        return kept;
    }

    private static float[][] output(OrtSession.Result r, String name) throws OrtException {
        return ((float[][][]) r.get(name).orElseThrow(() -> new OrtException("Falta la salida " + name)).getValue())[0];
    }

    // ---------------------------------------------------------------- reconocimiento (SFace)

    float[] embed(BufferedImage img, float[] points) throws OrtException {
        BufferedImage face = align(img, points);
        try (OnnxTensor in = OnnxTensor.createTensor(env, FloatBuffer.wrap(planes(face, true)), new long[]{1, 3, FACE, FACE});
             OrtSession.Result r = recognizer.run(Map.of(recognizer.getInputNames().iterator().next(), in))) {
            return normalize(((float[][]) r.get(0).getValue())[0]);
        }
    }

    /** Gira, escala y desplaza la cara para que ojos, nariz y boca caigan en su sitio (transformación de semejanza). */
    static BufferedImage align(BufferedImage img, float[] p) {
        double mx = 0, my = 0, tx = 0, ty = 0;
        for (int i = 0; i < 5; i++) {
            mx += p[2 * i] / 5;
            my += p[2 * i + 1] / 5;
            tx += TEMPLATE[i][0] / 5;
            ty += TEMPLATE[i][1] / 5;
        }
        double a = 0, b = 0, n = 0;
        for (int i = 0; i < 5; i++) {
            double x = p[2 * i] - mx, y = p[2 * i + 1] - my, u = TEMPLATE[i][0] - tx, v = TEMPLATE[i][1] - ty;
            a += x * u + y * v;
            b += x * v - y * u;
            n += x * x + y * y;
        }
        a /= Math.max(n, 1e-9);
        b /= Math.max(n, 1e-9);
        // Caras grandes: se reduce antes la imagen para no perder detalle al muestrear
        double shrink = Math.min(1, 2 * Math.hypot(a, b));
        BufferedImage src = img;
        AffineTransform t = new AffineTransform(a, b, -b, a, tx - a * mx + b * my, ty - b * mx - a * my);
        if (shrink < 0.75) {
            src = resize(img, Math.max(1, (int) Math.round(img.getWidth() * shrink)), Math.max(1, (int) Math.round(img.getHeight() * shrink)));
            t.scale((double) img.getWidth() / src.getWidth(), (double) img.getHeight() / src.getHeight());
        }
        BufferedImage out = new BufferedImage(FACE, FACE, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(src, t, null);
        g.dispose();
        return out;
    }

    // ---------------------------------------------------------------- imágenes

    /** Lee una foto reducida a {@link #WORK_SIZE} (sin cargarla entera en memoria) y la gira según su EXIF. Vacío si Java no la decodifica. */
    public static Optional<BufferedImage> read(Path file, int degrees) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
            if (in == null) {
                throw new IOException("No se puede abrir " + file);
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                return Optional.empty();
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int max = Math.max(reader.getWidth(0), reader.getHeight(0));
                ImageReadParam param = reader.getDefaultReadParam();
                int step = Math.max(1, max / WORK_SIZE);
                param.setSourceSubsampling(step, step, 0, 0);
                BufferedImage img = reader.read(0, param);
                double s = Math.min(1, (double) WORK_SIZE / Math.max(img.getWidth(), img.getHeight()));
                img = resize(img, Math.max(1, (int) Math.round(img.getWidth() * s)), Math.max(1, (int) Math.round(img.getHeight() * s)));
                return Optional.of(com.extralife.server.asset.ThumbnailService.rotate(img, ((degrees % 360) + 360) % 360));
            } finally {
                reader.dispose();
            }
        }
    }

    /** Recorte cuadrado de la cara con algo de margen, para mostrarla en las apps. */
    public static BufferedImage crop(BufferedImage img, double x, double y, double w, double h, int size) {
        double cx = (x + w / 2) * img.getWidth();
        double cy = (y + h / 2) * img.getHeight();
        double side = Math.min(Math.max(w * img.getWidth(), h * img.getHeight()) * 1.5, Math.min(img.getWidth(), img.getHeight()));
        int s = Math.max(1, (int) side);
        int left = (int) Math.max(0, Math.min(img.getWidth() - s, cx - side / 2));
        int top = (int) Math.max(0, Math.min(img.getHeight() - s, cy - side / 2));
        return resize(img.getSubimage(left, top, s, s), size, size);
    }

    /** Redimensiona a RGB; al reducir mucho va por mitades, que conserva mejor el detalle que un solo paso. */
    static BufferedImage resize(BufferedImage src, int w, int h) {
        BufferedImage cur = src;
        while (true) {
            int nw = Math.max(w, (cur.getWidth() + 1) / 2);
            int nh = Math.max(h, (cur.getHeight() + 1) / 2);
            if (cur.getWidth() <= w) {
                nw = w;
            }
            if (cur.getHeight() <= h) {
                nh = h;
            }
            if (cur.getType() == BufferedImage.TYPE_INT_RGB && cur.getWidth() == w && cur.getHeight() == h) {
                return cur;
            }
            BufferedImage out = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(cur, 0, 0, nw, nh, null);
            g.dispose();
            cur = out;
        }
    }

    /** Píxeles 0..255 por planos: RGB (SFace) o BGR (YuNet), como espera cada modelo. */
    private static float[] planes(BufferedImage img, boolean rgb) {
        int[] px = ((DataBufferInt) img.getRaster().getDataBuffer()).getData();
        int n = px.length;
        float[] out = new float[3 * n];
        int r = rgb ? 0 : 2 * n;
        int b = rgb ? 2 * n : 0;
        for (int i = 0; i < n; i++) {
            out[r + i] = (px[i] >> 16) & 255;
            out[n + i] = (px[i] >> 8) & 255;
            out[b + i] = px[i] & 255;
        }
        return out;
    }

    // ---------------------------------------------------------------- utilidades

    static double iou(double ax, double ay, double aw, double ah, double bx, double by, double bw, double bh) {
        double ix = Math.min(ax + aw, bx + bw) - Math.max(ax, bx);
        double iy = Math.min(ay + ah, by + bh) - Math.max(ay, by);
        if (ix <= 0 || iy <= 0) {
            return 0;
        }
        double inter = ix * iy;
        return inter / (aw * ah + bw * bh - inter);
    }

    static float[] normalize(float[] v) {
        double n = 0;
        for (float f : v) {
            n += f * f;
        }
        float inv = (float) (1 / Math.max(1e-9, Math.sqrt(n)));
        float[] out = new float[v.length];
        for (int i = 0; i < v.length; i++) {
            out[i] = v[i] * inv;
        }
        return out;
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    @Override
    public void close() throws OrtException {
        detector.close();
        recognizer.close();
    }
}
