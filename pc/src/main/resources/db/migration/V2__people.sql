-- Personas: rostros detectados en el PC y agrupados por persona.
-- Se enlaza por SHA-256 (no por id de asset) para que «Reconstruir índice» no pierda los nombres.
-- Los nombres se copian además al manifiesto de cada foto, que sigue siendo la fuente de verdad.

CREATE TABLE person (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    name           TEXT,
    hidden         INTEGER NOT NULL DEFAULT 0,
    cover_face_id  INTEGER,
    created_at     TEXT    NOT NULL
);

CREATE TABLE face (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    sha256     TEXT    NOT NULL,
    x          REAL    NOT NULL,
    y          REAL    NOT NULL,
    w          REAL    NOT NULL,
    h          REAL    NOT NULL,
    quality    REAL    NOT NULL,
    embedding  BLOB    NOT NULL,
    person_id  INTEGER REFERENCES person (id) ON DELETE SET NULL,
    confirmed  INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX idx_face_sha ON face (sha256);
CREATE INDEX idx_face_person ON face (person_id, sha256);

-- Una fila por archivo ya analizado (aunque no tenga rostros). status: OK, UNSUPPORTED, FAILED, WIPE
CREATE TABLE face_scan (
    sha256          TEXT PRIMARY KEY,
    status          TEXT    NOT NULL,
    faces           INTEGER NOT NULL DEFAULT 0,
    manifest_dirty  INTEGER NOT NULL DEFAULT 0,
    scanned_at      TEXT    NOT NULL
);
CREATE INDEX idx_face_scan_dirty ON face_scan (manifest_dirty) WHERE manifest_dirty = 1;

-- «Este rostro no es de esta persona»: no se vuelve a asignar solo.
CREATE TABLE face_reject (
    face_id    INTEGER NOT NULL REFERENCES face (id) ON DELETE CASCADE,
    person_id  INTEGER NOT NULL REFERENCES person (id) ON DELETE CASCADE,
    PRIMARY KEY (face_id, person_id)
);

-- «Estos dos grupos son personas distintas»: no se sugieren ni se unen solos (a < b).
CREATE TABLE person_distinct (
    a  INTEGER NOT NULL REFERENCES person (id) ON DELETE CASCADE,
    b  INTEGER NOT NULL REFERENCES person (id) ON DELETE CASCADE,
    PRIMARY KEY (a, b)
);

CREATE INDEX idx_asset_sha ON asset (sha256);
