package com.extralife.server.storage;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PathSanitizerTest {

    @Test
    void reemplazaCaracteresNoValidosEnWindows() {
        assertThat(PathSanitizer.sanitizeComponent("a<b>c:d\"e|f?g*h.jpg")).isEqualTo("a_b_c_d_e_f_g_h.jpg");
    }

    @Test
    void quitaPuntosYEspaciosFinales() {
        assertThat(PathSanitizer.sanitizeComponent("carpeta. . ")).isEqualTo("carpeta");
    }

    @Test
    void protegeNombresReservados() {
        assertThat(PathSanitizer.sanitizeComponent("CON")).isEqualTo("CON_");
        assertThat(PathSanitizer.sanitizeComponent("nul.txt")).isEqualTo("nul_.txt");
        assertThat(PathSanitizer.sanitizeComponent("COM1.jpg")).isEqualTo("COM1_.jpg");
        assertThat(PathSanitizer.sanitizeComponent("CONTENIDO.jpg")).isEqualTo("CONTENIDO.jpg");
    }

    @Test
    void limitaLongitudConservandoExtension() {
        String largo = "x".repeat(400) + ".jpeg";
        String s = PathSanitizer.sanitizeComponent(largo);
        assertThat(s).hasSize(PathSanitizer.MAX_COMPONENT).endsWith(".jpeg");
    }

    @Test
    void rutasRelativasSinEscapes() {
        assertThat(PathSanitizer.sanitizeRelativePath("DCIM/../Camera/./x:y/"))
                .isEqualTo(List.of("DCIM", "Camera", "x_y"));
        assertThat(PathSanitizer.sanitizeRelativePath("Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/"))
                .containsExactly("Android", "media", "com.whatsapp", "WhatsApp", "Media", "WhatsApp Images");
    }

    @Test
    void contadorDeColisiones() {
        assertThat(PathSanitizer.withCounter("IMG_1.jpg", 1)).isEqualTo("IMG_1 (1).jpg");
        assertThat(PathSanitizer.withCounter("sinext", 2)).isEqualTo("sinext (2)");
    }
}
