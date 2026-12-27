package com.extralife.server.asset;

import com.extralife.server.storage.Manifest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

@Repository
public class AssetRepository {

    public record FolderStat(String deviceId, String folder, long count, long bytes, Long minTaken, Long maxTaken) {
    }

    private static final RowMapper<Asset> MAPPER = (rs, i) -> new Asset(
            rs.getLong("id"), rs.getString("device_id"), rs.getString("sha256"), rs.getLong("size"),
            rs.getString("mime_type"), rs.getString("media_type"), rs.getString("original_relative_path"),
            rs.getString("original_name"), rs.getString("stored_rel_path"),
            longOrNull(rs, "date_taken"), longOrNull(rs, "date_modified"), longOrNull(rs, "date_added"),
            intOrNull(rs, "width"), intOrNull(rs, "height"), intOrNull(rs, "orientation"),
            rs.getInt("favorite") != 0, longOrNull(rs, "media_store_id"), rs.getString("archived_at"),
            rs.getString("last_verified_at"), rs.getString("verify_status"));

    private final JdbcTemplate jdbc;

    public AssetRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(String deviceId, Manifest m, String storedRelPath) {
        jdbc.update("""
                        INSERT INTO asset(device_id, sha256, size, mime_type, media_type, original_relative_path,
                          original_name, stored_rel_path, date_taken, date_modified, date_added, width, height,
                          orientation, favorite, media_store_id, archived_at, verify_status)
                        VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?, 'OK')
                        ON CONFLICT(device_id, sha256) DO UPDATE SET stored_rel_path = excluded.stored_rel_path
                        """,
                deviceId, m.sha256(), m.size(), m.mimeType(), m.mediaType(), m.originalRelativePath(),
                m.originalName(), storedRelPath, m.dateTaken(), m.dateModified(), m.dateAdded(), m.width(),
                m.height(), m.orientation(), Boolean.TRUE.equals(m.favorite()) ? 1 : 0, m.mediaStoreId(),
                m.archivedAt() == null ? java.time.Instant.now().toString() : m.archivedAt());
        return jdbc.queryForObject("SELECT id FROM asset WHERE device_id = ? AND sha256 = ?", Long.class,
                deviceId, m.sha256());
    }

    public Optional<Asset> findById(long id) {
        return jdbc.query("SELECT * FROM asset WHERE id = ?", MAPPER, id).stream().findFirst();
    }

    public Optional<Asset> findByDeviceAndSha(String deviceId, String sha) {
        return jdbc.query("SELECT * FROM asset WHERE device_id = ? AND sha256 = ?", MAPPER, deviceId, sha)
                .stream().findFirst();
    }

    public List<String> existingShas(String deviceId, Collection<String> shas) {
        List<String> out = new ArrayList<>();
        List<String> list = new ArrayList<>(shas);
        for (int from = 0; from < list.size(); from += 500) {
            List<String> part = list.subList(from, Math.min(list.size(), from + 500));
            String in = String.join(",", java.util.Collections.nCopies(part.size(), "?"));
            List<Object> args = new ArrayList<>();
            args.add(deviceId);
            args.addAll(part);
            out.addAll(jdbc.queryForList("SELECT sha256 FROM asset WHERE device_id = ? AND sha256 IN (" + in + ")",
                    String.class, args.toArray()));
        }
        return out;
    }

    public List<Asset> search(String deviceId, String folder, Long from, Long to, Long afterId, int limit) {
        StringBuilder sql = new StringBuilder("SELECT * FROM asset WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (deviceId != null) {
            sql.append(" AND device_id = ?");
            args.add(deviceId);
        }
        if (folder != null && !folder.isBlank()) {
            sql.append(" AND original_relative_path = ?");
            args.add(folder.endsWith("/") ? folder : folder + "/");
        }
        if (from != null) {
            sql.append(" AND date_taken >= ?");
            args.add(from);
        }
        if (to != null) {
            sql.append(" AND date_taken <= ?");
            args.add(to);
        }
        if (afterId != null) {
            sql.append(" AND id > ?");
            args.add(afterId);
        }
        sql.append(" ORDER BY id LIMIT ?");
        args.add(Math.max(1, Math.min(limit, 2000)));
        return jdbc.query(sql.toString(), MAPPER, args.toArray());
    }

    public List<FolderStat> folders(String deviceId) {
        String sql = "SELECT device_id, original_relative_path, COUNT(*) c, SUM(size) b, MIN(date_taken) mn, "
                + "MAX(date_taken) mx FROM asset" + (deviceId == null ? "" : " WHERE device_id = ?")
                + " GROUP BY device_id, original_relative_path ORDER BY original_relative_path";
        RowMapper<FolderStat> m = (rs, i) -> new FolderStat(rs.getString(1), rs.getString(2), rs.getLong(3),
                rs.getLong(4), longOrNull(rs, "mn"), longOrNull(rs, "mx"));
        return deviceId == null ? jdbc.query(sql, m) : jdbc.query(sql, m, deviceId);
    }

    public long totalBytes() {
        Long v = jdbc.queryForObject("SELECT COALESCE(SUM(size),0) FROM asset", Long.class);
        return v == null ? 0 : v;
    }

    /** Bytes archivados por tipo («photo», «video»…), según el índice. */
    public java.util.Map<String, Long> bytesByMediaType() {
        java.util.Map<String, Long> m = new java.util.LinkedHashMap<>();
        jdbc.query("SELECT COALESCE(media_type,'') t, COALESCE(SUM(size),0) b FROM asset GROUP BY media_type",
                rs -> { m.merge(rs.getString(1), rs.getLong(2), Long::sum); });
        return m;
    }

    public long count() {
        Long v = jdbc.queryForObject("SELECT COUNT(*) FROM asset", Long.class);
        return v == null ? 0 : v;
    }

    public long countByDevice(String deviceId) {
        Long v = jdbc.queryForObject("SELECT COUNT(*) FROM asset WHERE device_id = ?", Long.class, deviceId);
        return v == null ? 0 : v;
    }

    public long bytesByDevice(String deviceId) {
        Long v = jdbc.queryForObject("SELECT COALESCE(SUM(size),0) FROM asset WHERE device_id = ?", Long.class, deviceId);
        return v == null ? 0 : v;
    }

    /** Filtros y orden de la biblioteca del panel. Todos los campos son opcionales. */
    public record LibraryQuery(String deviceId, String folder, String type, String q, Long from, Long to,
                               Boolean favorite, List<Long> people, String sort, boolean desc, int offset, int limit) {
    }

    public record LibraryPage(long total, long totalBytes, List<Asset> items) {
    }

    private static final java.util.Map<String, String> SORTS = java.util.Map.of(
            "taken", "COALESCE(date_taken, 0)",
            "archived", "archived_at",
            "name", "original_name COLLATE NOCASE",
            "size", "size",
            "folder", "original_relative_path COLLATE NOCASE",
            "type", "mime_type");

    public LibraryPage library(LibraryQuery f) {
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (f.deviceId() != null && !f.deviceId().isBlank()) {
            where.append(" AND device_id = ?");
            args.add(f.deviceId());
        }
        if (f.folder() != null && !f.folder().isBlank()) {
            where.append(" AND original_relative_path = ?");
            args.add(f.folder().endsWith("/") ? f.folder() : f.folder() + "/");
        }
        if ("image".equals(f.type()) || "video".equals(f.type())) {
            where.append(" AND media_type = ?");
            args.add(f.type());
        }
        if (f.q() != null && !f.q().isBlank()) {
            where.append(" AND (original_name LIKE ? ESCAPE '\\' OR original_relative_path LIKE ? ESCAPE '\\')");
            String like = "%" + f.q().trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            args.add(like);
            args.add(like);
        }
        if (f.from() != null) {
            where.append(" AND date_taken >= ?");
            args.add(f.from());
        }
        if (f.to() != null) {
            where.append(" AND date_taken <= ?");
            args.add(f.to());
        }
        if (f.favorite() != null) {
            where.append(" AND favorite = ?");
            args.add(f.favorite() ? 1 : 0);
        }
        for (Long person : f.people() == null ? List.<Long>of() : f.people()) {
            where.append(" AND sha256 IN (SELECT sha256 FROM face WHERE person_id = ?)");
            args.add(person);
        }
        java.util.Map<String, Object> agg = jdbc.queryForMap(
                "SELECT COUNT(*) c, COALESCE(SUM(size),0) b FROM asset" + where, args.toArray());
        String order = SORTS.getOrDefault(f.sort() == null ? "taken" : f.sort(), SORTS.get("taken"));
        String dir = f.desc() ? " DESC" : " ASC";
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(Math.max(1, Math.min(f.limit(), 1000)));
        pageArgs.add(Math.max(0, f.offset()));
        List<Asset> items = jdbc.query("SELECT * FROM asset" + where + " ORDER BY " + order + dir + ", id" + dir
                + " LIMIT ? OFFSET ?", MAPPER, pageArgs.toArray());
        return new LibraryPage(((Number) agg.get("c")).longValue(), ((Number) agg.get("b")).longValue(), items);
    }

    public void setFavorite(long id, boolean favorite) {
        jdbc.update("UPDATE asset SET favorite = ? WHERE id = ?", favorite ? 1 : 0, id);
    }

    public void delete(long id) {
        jdbc.update("DELETE FROM asset WHERE id = ?", id);
    }

    public void forEach(Consumer<Asset> consumer) {
        jdbc.query("SELECT * FROM asset ORDER BY id", rs -> {
            consumer.accept(MAPPER.mapRow(rs, 0));
        });
    }

    public void markVerified(long id, String status, String at) {
        jdbc.update("UPDATE asset SET verify_status = ?, last_verified_at = ? WHERE id = ?", status, at, id);
    }

    public void deleteAll() {
        jdbc.update("DELETE FROM asset");
    }

    private static Long longOrNull(ResultSet rs, String col) throws SQLException {
        long v = rs.getLong(col);
        return rs.wasNull() ? null : v;
    }

    private static Integer intOrNull(ResultSet rs, String col) throws SQLException {
        int v = rs.getInt(col);
        return rs.wasNull() ? null : v;
    }
}
