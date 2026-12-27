package com.extralife.server.people;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.BufferedWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class FaceEngineTest {

    /** Los 5 puntos de la cara acaban en su sitio aunque la cara esté girada y sea mucho más grande. */
    @Test
    void alineaLaCara() {
        double[][] t = {{38.2946, 51.6963}, {73.5318, 51.5014}, {56.0252, 71.7366}, {41.5493, 92.3655}, {70.7299, 92.2041}};
        double angle = Math.toRadians(25);
        double scale = 5;
        float[] p = new float[10];
        for (int i = 0; i < 5; i++) {
            p[2 * i] = (float) (300 + scale * (t[i][0] * Math.cos(angle) - t[i][1] * Math.sin(angle)));
            p[2 * i + 1] = (float) (100 + scale * (t[i][0] * Math.sin(angle) + t[i][1] * Math.cos(angle)));
        }
        BufferedImage img = new BufferedImage(1000, 1000, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.RED);
        g.fillOval(Math.round(p[4]) - 25, Math.round(p[5]) - 25, 50, 50); // la nariz
        g.dispose();
        BufferedImage face = FaceEngine.align(img, p);
        double sx = 0, sy = 0, n = 0;
        for (int y = 0; y < 112; y++) {
            for (int x = 0; x < 112; x++) {
                if ((face.getRGB(x, y) >> 16 & 255) > 128) {
                    sx += x;
                    sy += y;
                    n++;
                }
            }
        }
        assertThat(sx / n + 0.5).isCloseTo(t[2][0], within(1.0));
        assertThat(sy / n + 0.5).isCloseTo(t[2][1], within(1.0));
    }

    @Test
    void redimensionaYRecorta() {
        BufferedImage img = new BufferedImage(4000, 3000, BufferedImage.TYPE_3BYTE_BGR);
        BufferedImage r = FaceEngine.resize(img, 640, 480);
        assertThat(r.getWidth()).isEqualTo(640);
        assertThat(r.getHeight()).isEqualTo(480);
        BufferedImage c = FaceEngine.crop(img, 0.95, 0.95, 0.2, 0.2, 160);
        assertThat(c.getWidth()).isEqualTo(160);
        assertThat(FaceEngine.iou(0, 0, 1, 1, 0, 0, 1, 1)).isEqualTo(1);
        assertThat(FaceEngine.iou(0, 0, 1, 1, 2, 2, 1, 1)).isZero();
    }

    /** Con los modelos reales: vuelca los vectores de una carpeta de fotos (FACE_IMAGES) para compararlos con OpenCV. */
    @Test
    @EnabledIfEnvironmentVariable(named = "FACE_MODELS", matches = ".+")
    void modelosReales() throws Exception {
        Path models = Path.of(System.getenv("FACE_MODELS"));
        try (FaceEngine e = new FaceEngine(models.resolve("yunet-2023mar.onnx"), models.resolve("sface-2021dec.onnx"));
             var files = Files.walk(Path.of(System.getenv("FACE_IMAGES")));
             BufferedWriter out = Files.newBufferedWriter(Path.of(System.getenv("FACE_OUT")))) {
            for (Path f : files.filter(x -> x.toString().endsWith(".jpg")).sorted().collect(Collectors.toList())) {
                long t0 = System.nanoTime();
                BufferedImage img = FaceEngine.read(f, 0).orElseThrow();
                long t1 = System.nanoTime();
                List<FaceEngine.Face> faces = e.analyze(img);
                long t2 = System.nanoTime();
                out.write(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(Map.of("file", f.getFileName().toString(),
                        "readMs", (t1 - t0) / 1e6, "faceMs", (t2 - t1) / 1e6, "faces", faces)));
                out.newLine();
            }
        }
    }
}
