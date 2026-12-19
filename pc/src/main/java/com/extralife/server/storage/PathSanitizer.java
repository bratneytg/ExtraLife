package com.extralife.server.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Convierte nombres y rutas de Android en nombres válidos en Windows sin perder legibilidad.
 * El nombre original siempre se conserva en el manifiesto para restaurar tal cual.
 */
public final class PathSanitizer {

    static final int MAX_COMPONENT = 200;
    private static final Set<String> RESERVED = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    private PathSanitizer() {
    }

    public static String sanitizeComponent(String name) {
        if (name == null) {
            return "_";
        }
        StringBuilder sb = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); ) {
            int cp = name.codePointAt(i);
            i += Character.charCount(cp);
            if (cp < 32 || "<>:\"/\\|?*".indexOf(cp) >= 0) {
                sb.append('_');
            } else {
                sb.appendCodePoint(cp);
            }
        }
        String s = sb.toString();
        // Windows no admite puntos ni espacios al final.
        int end = s.length();
        while (end > 0 && (s.charAt(end - 1) == '.' || s.charAt(end - 1) == ' ')) {
            end--;
        }
        s = s.substring(0, end).stripLeading();
        if (s.isEmpty() || s.equals(".") || s.equals("..")) {
            s = "_";
        }
        String base = s.contains(".") ? s.substring(0, s.indexOf('.')) : s;
        if (RESERVED.contains(base.toUpperCase(Locale.ROOT))) {
            s = base + "_" + s.substring(base.length());
        }
        if (s.length() > MAX_COMPONENT) {
            int dot = s.lastIndexOf('.');
            String ext = dot > 0 && s.length() - dot <= 10 ? s.substring(dot) : "";
            s = s.substring(0, MAX_COMPONENT - ext.length()) + ext;
        }
        return s;
    }

    /** "DCIM/Camera/" → ["DCIM", "Camera"], saneando cada parte y eliminando "..". */
    public static List<String> sanitizeRelativePath(String relativePath) {
        List<String> out = new ArrayList<>();
        if (relativePath == null) {
            return out;
        }
        for (String part : relativePath.replace('\\', '/').split("/")) {
            if (part.isBlank() || part.equals(".") || part.equals("..")) {
                continue;
            }
            out.add(sanitizeComponent(part));
        }
        return out;
    }

    /** "foto.jpg", 2 → "foto (2).jpg" */
    public static String withCounter(String name, int n) {
        int dot = name.lastIndexOf('.');
        if (dot <= 0) {
            return name + " (" + n + ")";
        }
        return name.substring(0, dot) + " (" + n + ")" + name.substring(dot);
    }
}
