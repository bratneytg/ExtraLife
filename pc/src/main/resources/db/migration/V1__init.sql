-- ExtraLife: esquema inicial. La base de datos es una CACHÉ del índice:
-- la fuente de verdad son los manifiestos junto a cada archivo.

CREATE TABLE device (
    id            TEXT PRIMARY KEY,
    name          TEXT    NOT NULL,
    model         TEXT,
    folder_name   TEXT    NOT NULL UNIQUE,
    token_hash    TEXT UNIQUE,
    created_at    TEXT    NOT NULL,
    last_seen_at  TEXT,
    revoked       INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE asset (
    id                      INTEGER PRIMARY KEY AUTOINCREMENT,
    device_id               TEXT    NOT NULL REFERENCES device (id),
    sha256                  TEXT    NOT NULL,
    size                    INTEGER NOT NULL,
    mime_type               TEXT,
    media_type              TEXT,
    original_relative_path  TEXT    NOT NULL,
    original_name           TEXT    NOT NULL,
    stored_rel_path         TEXT    NOT NULL,
    date_taken              INTEGER,
    date_modified           INTEGER,
    date_added              INTEGER,
    width                   INTEGER,
    height                  INTEGER,
    orientation             INTEGER,
    favorite                INTEGER NOT NULL DEFAULT 0,
    media_store_id          INTEGER,
    archived_at             TEXT    NOT NULL,
    last_verified_at        TEXT,
    verify_status           TEXT,
    UNIQUE (device_id, sha256)
);
CREATE INDEX idx_asset_device_folder ON asset (device_id, original_relative_path);
CREATE INDEX idx_asset_device_taken ON asset (device_id, date_taken);

CREATE TABLE upload (
    id              TEXT PRIMARY KEY,
    device_id       TEXT    NOT NULL REFERENCES device (id),
    sha256          TEXT    NOT NULL,
    size            INTEGER NOT NULL,
    received_bytes  INTEGER NOT NULL DEFAULT 0,
    temp_file       TEXT    NOT NULL,
    metadata_json   TEXT    NOT NULL,
    status          TEXT    NOT NULL,
    created_at      TEXT    NOT NULL,
    updated_at      TEXT    NOT NULL
);
CREATE INDEX idx_upload_device_sha ON upload (device_id, sha256, status);

CREATE TABLE activity (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    ts         TEXT NOT NULL,
    level      TEXT NOT NULL,
    device_id  TEXT,
    type       TEXT NOT NULL,
    message    TEXT NOT NULL
);
CREATE INDEX idx_activity_ts ON activity (ts);

CREATE TABLE setting (
    key    TEXT PRIMARY KEY,
    value  TEXT
);
