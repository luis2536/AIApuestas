-- Teleport Telemetry & Rust Analytics Suite
-- Migration 0001: Initial self-auditable SQLite schema
-- Strict mathematical rigor: stores observed RNG outcomes, ROI OCR accuracy,
-- risk bounds, SHA-256 contracts, and audited connector deliveries.

PRAGMA foreign_keys = ON;
PRAGMA journal_mode = WAL;

CREATE TABLE IF NOT EXISTS sessions (
    id                  TEXT PRIMARY KEY,
    label               TEXT NOT NULL,
    currency            TEXT NOT NULL DEFAULT 'VES' CHECK (currency IN ('VES', 'USD', 'USDT')),
    initial_bankroll    REAL NOT NULL CHECK (initial_bankroll > 0),
    current_bankroll    REAL NOT NULL CHECK (current_bankroll >= 0),
    rtp_declared        REAL NOT NULL DEFAULT 0.99 CHECK (rtp_declared > 0.0 AND rtp_declared <= 1.0),
    stop_loss_ves       REAL NOT NULL CHECK (stop_loss_ves >= 0),
    take_profit_ves     REAL NOT NULL CHECK (take_profit_ves > 0),
    max_exposure_pct    REAL NOT NULL DEFAULT 0.02 CHECK (max_exposure_pct > 0.0 AND max_exposure_pct <= 0.25),
    kelly_fraction      REAL NOT NULL DEFAULT 0.25 CHECK (kelly_fraction >= 0.0 AND kelly_fraction <= 0.5),
    status              TEXT NOT NULL DEFAULT 'IDLE'
                        CHECK (status IN ('IDLE', 'CALIBRATING', 'CAPTURING', 'ANALYZING', 'DEGRADED_OFFLINE', 'LOCKED_STOP_LOSS', 'CLOSED')),
    created_at          TEXT NOT NULL,
    updated_at          TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS roi_calibrations (
    id                  TEXT PRIMARY KEY,
    session_id          TEXT REFERENCES sessions(id) ON DELETE SET NULL,
    profile_name        TEXT NOT NULL,
    roi_key             TEXT NOT NULL
                        CHECK (roi_key IN (
                            'saldo_ves',
                            'multiplicador_lateral',
                            'matriz_portales',
                            'selector_portales_malos',
                            'tamano_tablero',
                            'estado_ronda'
                        )),
    x_norm              REAL NOT NULL CHECK (x_norm >= 0.0 AND x_norm <= 1.0),
    y_norm              REAL NOT NULL CHECK (y_norm >= 0.0 AND y_norm <= 1.0),
    w_norm              REAL NOT NULL CHECK (w_norm > 0.0 AND w_norm <= 1.0),
    h_norm              REAL NOT NULL CHECK (h_norm > 0.0 AND h_norm <= 1.0),
    dhash_threshold     INTEGER NOT NULL DEFAULT 6 CHECK (dhash_threshold >= 0 AND dhash_threshold <= 64),
    target_fps          REAL NOT NULL DEFAULT 1.0 CHECK (target_fps > 0.0 AND target_fps <= 10.0),
    avg_ocr_error       REAL NOT NULL DEFAULT 0.0 CHECK (avg_ocr_error >= 0.0),
    updated_at          TEXT NOT NULL,
    UNIQUE(profile_name, roi_key)
);

CREATE TABLE IF NOT EXISTS frame_detections (
    id                  TEXT PRIMARY KEY,
    session_id          TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
    roi_profile         TEXT NOT NULL,
    dhash_hex           TEXT NOT NULL,
    hamming_delta       INTEGER NOT NULL CHECK (hamming_delta >= 0 AND hamming_delta <= 64),
    skipped_duplicate   INTEGER NOT NULL DEFAULT 0 CHECK (skipped_duplicate IN (0, 1)),
    parser_source       TEXT NOT NULL CHECK (parser_source IN ('local_rust', 'gemini_structured', 'manual_ground_truth')),
    detected_state      TEXT NOT NULL,
    detected_balance    REAL,
    detected_multiplier REAL,
    detected_bad_count  INTEGER CHECK (detected_bad_count IS NULL OR (detected_bad_count BETWEEN 1 AND 5)),
    board_size          TEXT CHECK (board_size IS NULL OR board_size IN ('small', 'large')),
    confidence          REAL NOT NULL CHECK (confidence >= 0.0 AND confidence <= 1.0),
    ground_truth_json   TEXT,
    ocr_abs_error       REAL CHECK (ocr_abs_error IS NULL OR ocr_abs_error >= 0.0),
    warnings_json       TEXT NOT NULL DEFAULT '[]',
    audit_metrics_json  TEXT NOT NULL DEFAULT '{}',
    captured_at         TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS rounds (
    id                  TEXT PRIMARY KEY,
    session_id          TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,
    frame_detection_id  TEXT REFERENCES frame_detections(id) ON DELETE SET NULL,
    round_index         INTEGER NOT NULL CHECK (round_index >= 1),
    board_size          TEXT NOT NULL CHECK (board_size IN ('small', 'large')),
    bad_portals         INTEGER NOT NULL CHECK (bad_portals BETWEEN 1 AND 5),
    steps_cleared       INTEGER NOT NULL CHECK (steps_cleared >= 0),
    stake_ves           REAL NOT NULL CHECK (stake_ves > 0),
    observed_multiplier REAL NOT NULL CHECK (observed_multiplier >= 0.0),
    implied_probability REAL NOT NULL CHECK (implied_probability > 0.0 AND implied_probability <= 1.0),
    outcome             TEXT NOT NULL CHECK (outcome IN ('WIN', 'LOSS', 'CASHOUT')),
    net_pnl_ves         REAL NOT NULL,
    bankroll_after_ves  REAL NOT NULL CHECK (bankroll_after_ves >= 0.0),
    notes               TEXT NOT NULL DEFAULT '',
    created_at          TEXT NOT NULL,
    UNIQUE(session_id, round_index)
);

CREATE TABLE IF NOT EXISTS secolai_johnson_contracts (
    contract_id         TEXT PRIMARY KEY,
    version             TEXT NOT NULL,
    sha256_checksum     TEXT NOT NULL,
    rules_json          TEXT NOT NULL,
    risk_bounds_json    TEXT NOT NULL,
    is_valid            INTEGER NOT NULL DEFAULT 1 CHECK (is_valid IN (0, 1)),
    validation_notes    TEXT NOT NULL DEFAULT '',
    created_at          TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS connector_deliveries (
    id                  TEXT PRIMARY KEY,
    session_id          TEXT REFERENCES sessions(id) ON DELETE SET NULL,
    connector_type      TEXT NOT NULL CHECK (connector_type IN ('gemini_test', 'webhook_hmac', 'whatsapp_manual')),
    target_masked       TEXT NOT NULL,
    event_type          TEXT NOT NULL,
    hmac_signature      TEXT,
    http_status         INTEGER,
    success             INTEGER NOT NULL CHECK (success IN (0, 1)),
    fallback_used       INTEGER NOT NULL DEFAULT 0 CHECK (fallback_used IN (0, 1)),
    latency_ms          INTEGER NOT NULL CHECK (latency_ms >= 0),
    error_message       TEXT,
    created_at          TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_rounds_session ON rounds(session_id, round_index);
CREATE INDEX IF NOT EXISTS idx_frames_session ON frame_detections(session_id, captured_at DESC);
CREATE INDEX IF NOT EXISTS idx_deliveries_created ON connector_deliveries(created_at DESC);
CREATE INDEX IF NOT EXISTS idx_roi_profile ON roi_calibrations(profile_name);
