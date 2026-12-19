package com.extralife.server.system;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.config.ExtraLifeProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Exporta los registros y el historial de actividad en un zip. */
@Service
public class LogExportService {

    private final ExtraLifeProperties props;
    private final ActivityService activity;

    public LogExportService(ExtraLifeProperties props, ActivityService activity) {
        this.props = props;
        this.activity = activity;
    }

    public void writeZip(OutputStream out) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            Path logs = Path.of(props.dataDir(), "logs");
            if (Files.isDirectory(logs)) {
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(logs)) {
                    for (Path p : ds) {
                        if (Files.isRegularFile(p)) {
                            zip.putNextEntry(new ZipEntry("logs/" + p.getFileName()));
                            Files.copy(p, zip);
                            zip.closeEntry();
                        }
                    }
                }
            }
            zip.putNextEntry(new ZipEntry("actividad.csv"));
            StringBuilder sb = new StringBuilder("fecha;nivel;dispositivo;tipo;mensaje\n");
            for (ActivityService.Entry e : activity.recent(1000)) {
                sb.append(e.ts()).append(';').append(e.level()).append(';')
                        .append(e.deviceId() == null ? "" : e.deviceId()).append(';').append(e.type()).append(';')
                        .append(e.message().replace(';', ',').replace('\n', ' ')).append('\n');
            }
            zip.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
    }
}
