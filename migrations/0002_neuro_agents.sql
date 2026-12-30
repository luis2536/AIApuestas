-- Teleport Telemetry & Rust Analytics Suite
-- Migration 0002: Adaptive Neuro-IA memory & real-time behavioral signals

CREATE TABLE IF NOT EXISTS neuro_memory (
    id                  TEXT PRIMARY KEY,
    level               INTEGER NOT NULL DEFAULT 1 CHECK (level BETWEEN 1 AND 10),
    level_title         TEXT NOT NULL,
    experience_points   INTEGER NOT NULL DEFAULT 0 CHECK (experience_points >= 0),
    next_level_xp       INTEGER NOT NULL DEFAULT 15 CHECK (next_level_xp >= 1),
    samples_learned     INTEGER NOT NULL DEFAULT 0 CHECK (samples_learned >= 0),
    rounds_learned      INTEGER NOT NULL DEFAULT 0 CHECK (rounds_learned >= 0),
    visual_accuracy_pct REAL NOT NULL DEFAULT 62.0,
    ema_bad_ratio       REAL NOT NULL DEFAULT 0.25,
    ema_safe_ratio      REAL NOT NULL DEFAULT 0.15,
    beta_alpha_json     TEXT NOT NULL,
    beta_beta_json      TEXT NOT NULL,
    rng_uniformity_z    REAL NOT NULL DEFAULT 0.0,
    rng_fairness_label  TEXT NOT NULL,
    tilt_risk_score     INTEGER NOT NULL DEFAULT 12 CHECK (tilt_risk_score BETWEEN 0 AND 100),
    dominant_intent     TEXT NOT NULL DEFAULT 'CALM_EXPLORATION',
    calmness_label      TEXT NOT NULL,
    updated_at          TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS agent_signals (
    id                  TEXT PRIMARY KEY,
    session_id          TEXT REFERENCES sessions(id) ON DELETE CASCADE,
    title               TEXT NOT NULL,
    detail              TEXT NOT NULL,
    severity            TEXT NOT NULL CHECK (severity IN ('CALM', 'CAUTION', 'ALERT')),
    intent              TEXT NOT NULL,
    phase               TEXT NOT NULL,
    confidence          REAL NOT NULL CHECK (confidence >= 0.0 AND confidence <= 1.0),
    action_advice       TEXT NOT NULL,
    created_at          TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_agent_signals_created ON agent_signals(created_at DESC);
