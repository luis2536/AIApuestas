use anyhow::Result;
use chrono::{DateTime, Utc};
use core_telemetry::{
    compute_session_stats, BoardSize, ImpliedOdds, NeuroMemoryState, PlayerIntent, RealTimeSignal,
    RiskBounds, RoundOutcome, RoundRecord, SessionStats, SignalSeverity,
};
use secolai_johnson::secolai_johnson_contracts::Contract;
use serde::{Deserialize, Serialize};
use sqlx::sqlite::SqlitePoolOptions;
use sqlx::{Row, SqlitePool};
use uuid::Uuid;

#[derive(Clone)]
pub struct TelemetryRepository {
    pool: SqlitePool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct StoredSession {
    pub id: String,
    pub label: String,
    pub currency: String,
    pub initial_bankroll: f64,
    pub current_bankroll: f64,
    pub rtp_declared: f64,
    pub stop_loss_ves: f64,
    pub take_profit_ves: f64,
    pub max_exposure_pct: f64,
    pub kelly_fraction: f64,
    pub status: String,
    pub created_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct StoredRoi {
    pub id: String,
    pub profile_name: String,
    pub roi_key: String,
    pub x_norm: f64,
    pub y_norm: f64,
    pub w_norm: f64,
    pub h_norm: f64,
    pub dhash_threshold: i64,
    pub target_fps: f64,
    pub avg_ocr_error: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DeliveryLog {
    pub id: String,
    pub session_id: Option<String>,
    pub connector_type: String,
    pub target_masked: String,
    pub event_type: String,
    pub hmac_signature: Option<String>,
    pub http_status: Option<i64>,
    pub success: bool,
    pub fallback_used: bool,
    pub latency_ms: i64,
    pub error_message: Option<String>,
    pub created_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct StoredAgentSignal {
    pub id: String,
    pub session_id: Option<String>,
    pub title: String,
    pub detail: String,
    pub severity: String,
    pub intent: String,
    pub phase: String,
    pub confidence: f64,
    pub action_advice: String,
    pub created_at: String,
}

impl TelemetryRepository {
    pub async fn connect(database_url: &str) -> Result<Self> {
        let pool = SqlitePoolOptions::new()
            .max_connections(8)
            .connect(database_url)
            .await?;
        let repo = Self { pool };
        repo.run_migrations().await?;
        Ok(repo)
    }

    pub async fn run_migrations(&self) -> Result<()> {
        let sql_init = include_str!("../../../migrations/0001_init.sql");
        sqlx::raw_sql(sql_init).execute(&self.pool).await?;
        let sql_neuro = include_str!("../../../migrations/0002_neuro_agents.sql");
        sqlx::raw_sql(sql_neuro).execute(&self.pool).await?;
        Ok(())
    }

    pub async fn create_session(
        &self,
        label: &str,
        initial_bankroll: f64,
        stop_loss_ves: f64,
        take_profit_ves: f64,
        max_exposure_pct: f64,
        kelly_fraction: f64,
    ) -> Result<StoredSession> {
        let id = Uuid::new_v4().to_string();
        let now = Utc::now().to_rfc3339();
        sqlx::query(
            "INSERT INTO sessions (id, label, currency, initial_bankroll, current_bankroll, \
             rtp_declared, stop_loss_ves, take_profit_ves, max_exposure_pct, kelly_fraction, \
             status, created_at, updated_at) \
             VALUES (?, ?, 'VES', ?, ?, 0.99, ?, ?, ?, ?, 'IDLE', ?, ?)",
        )
        .bind(&id)
        .bind(label)
        .bind(initial_bankroll)
        .bind(initial_bankroll)
        .bind(stop_loss_ves)
        .bind(take_profit_ves)
        .bind(max_exposure_pct)
        .bind(kelly_fraction)
        .bind(&now)
        .bind(&now)
        .execute(&self.pool)
        .await?;

        Ok(StoredSession {
            id,
            label: label.to_string(),
            currency: "VES".to_string(),
            initial_bankroll,
            current_bankroll: initial_bankroll,
            rtp_declared: 0.99,
            stop_loss_ves,
            take_profit_ves,
            max_exposure_pct,
            kelly_fraction,
            status: "IDLE".to_string(),
            created_at: now,
        })
    }

    pub async fn list_sessions(&self) -> Result<Vec<StoredSession>> {
        let rows = sqlx::query(
            "SELECT id, label, currency, initial_bankroll, current_bankroll, rtp_declared, \
             stop_loss_ves, take_profit_ves, max_exposure_pct, kelly_fraction, status, created_at \
             FROM sessions ORDER BY created_at DESC LIMIT 50",
        )
        .fetch_all(&self.pool)
        .await?;
        Ok(rows
            .into_iter()
            .map(|r| StoredSession {
                id: r.get("id"),
                label: r.get("label"),
                currency: r.get("currency"),
                initial_bankroll: r.get("initial_bankroll"),
                current_bankroll: r.get("current_bankroll"),
                rtp_declared: r.get("rtp_declared"),
                stop_loss_ves: r.get("stop_loss_ves"),
                take_profit_ves: r.get("take_profit_ves"),
                max_exposure_pct: r.get("max_exposure_pct"),
                kelly_fraction: r.get("kelly_fraction"),
                status: r.get("status"),
                created_at: r.get("created_at"),
            })
            .collect())
    }

    pub async fn find_session(&self, session_id: &str) -> Result<Option<StoredSession>> {
        let row = sqlx::query(
            "SELECT id, label, currency, initial_bankroll, current_bankroll, rtp_declared, \
             stop_loss_ves, take_profit_ves, max_exposure_pct, kelly_fraction, status, created_at \
             FROM sessions WHERE id = ?",
        )
        .bind(session_id)
        .fetch_optional(&self.pool)
        .await?;
        Ok(row.map(|r| StoredSession {
            id: r.get("id"),
            label: r.get("label"),
            currency: r.get("currency"),
            initial_bankroll: r.get("initial_bankroll"),
            current_bankroll: r.get("current_bankroll"),
            rtp_declared: r.get("rtp_declared"),
            stop_loss_ves: r.get("stop_loss_ves"),
            take_profit_ves: r.get("take_profit_ves"),
            max_exposure_pct: r.get("max_exposure_pct"),
            kelly_fraction: r.get("kelly_fraction"),
            status: r.get("status"),
            created_at: r.get("created_at"),
        }))
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn insert_round(
        &self,
        session_id: &str,
        board_size: BoardSize,
        bad_portals: u8,
        steps_cleared: u8,
        stake_ves: f64,
        outcome: RoundOutcome,
        odds: &ImpliedOdds,
        notes: &str,
    ) -> Result<RoundRecord> {
        let session = self
            .find_session(session_id)
            .await?
            .ok_or_else(|| anyhow::anyhow!("session not found"))?;
        let next_idx: i64 = sqlx::query_scalar(
            "SELECT COALESCE(MAX(round_index), 0) + 1 FROM rounds WHERE session_id = ?",
        )
        .bind(session_id)
        .fetch_one(&self.pool)
        .await?;

        let obs_mult = match outcome {
            RoundOutcome::Loss => 0.0,
            RoundOutcome::Win | RoundOutcome::Cashout => odds.rtp_adjusted_multiplier,
        };
        let net_pnl = match outcome {
            RoundOutcome::Loss => -stake_ves,
            RoundOutcome::Win | RoundOutcome::Cashout => stake_ves * (obs_mult - 1.0),
        };
        let after = (session.current_bankroll + net_pnl).max(0.0);
        let id = Uuid::new_v4().to_string();
        let now = Utc::now();
        let board_str = match board_size {
            BoardSize::Small => "small",
            BoardSize::Large => "large",
        };
        let outcome_str = match outcome {
            RoundOutcome::Win => "WIN",
            RoundOutcome::Loss => "LOSS",
            RoundOutcome::Cashout => "CASHOUT",
        };

        sqlx::query(
            "INSERT INTO rounds (id, session_id, round_index, board_size, bad_portals, \
             steps_cleared, stake_ves, observed_multiplier, implied_probability, outcome, \
             net_pnl_ves, bankroll_after_ves, notes, created_at) \
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        .bind(&id)
        .bind(session_id)
        .bind(next_idx)
        .bind(board_str)
        .bind(i64::from(bad_portals))
        .bind(i64::from(steps_cleared))
        .bind(stake_ves)
        .bind(obs_mult)
        .bind(odds.cumulative_survival_prob)
        .bind(outcome_str)
        .bind(net_pnl)
        .bind(after)
        .bind(notes)
        .bind(now.to_rfc3339())
        .execute(&self.pool)
        .await?;

        let next_status = if session.stop_loss_ves > 0.0
            && session.initial_bankroll - after >= session.stop_loss_ves
        {
            "LOCKED_STOP_LOSS"
        } else {
            "IDLE"
        };
        sqlx::query(
            "UPDATE sessions SET current_bankroll = ?, status = ?, updated_at = ? WHERE id = ?",
        )
        .bind(after)
        .bind(next_status)
        .bind(now.to_rfc3339())
        .bind(session_id)
        .execute(&self.pool)
        .await?;

        Ok(RoundRecord {
            id,
            session_id: session_id.to_string(),
            round_index: next_idx as u32,
            board_size,
            bad_portals,
            steps_cleared,
            stake_ves,
            observed_multiplier: obs_mult,
            implied_probability: odds.cumulative_survival_prob,
            outcome,
            net_pnl_ves: net_pnl,
            bankroll_after_ves: after,
            ocr_abs_error: None,
            created_at: now,
        })
    }

    pub async fn list_rounds(&self, session_id: &str) -> Result<Vec<RoundRecord>> {
        let rows = sqlx::query(
            "SELECT id, session_id, round_index, board_size, bad_portals, steps_cleared, \
             stake_ves, observed_multiplier, implied_probability, outcome, net_pnl_ves, \
             bankroll_after_ves, created_at \
             FROM rounds WHERE session_id = ? ORDER BY round_index ASC",
        )
        .bind(session_id)
        .fetch_all(&self.pool)
        .await?;

        Ok(rows
            .into_iter()
            .map(|r| {
                let board_str: String = r.get("board_size");
                let out_str: String = r.get("outcome");
                let created_str: String = r.get("created_at");
                let created_at = DateTime::parse_from_rfc3339(&created_str)
                    .map(|d| d.with_timezone(&Utc))
                    .unwrap_or_else(|_| Utc::now());
                RoundRecord {
                    id: r.get("id"),
                    session_id: r.get("session_id"),
                    round_index: r.get::<i64, _>("round_index") as u32,
                    board_size: if board_str == "large" {
                        BoardSize::Large
                    } else {
                        BoardSize::Small
                    },
                    bad_portals: r.get::<i64, _>("bad_portals") as u8,
                    steps_cleared: r.get::<i64, _>("steps_cleared") as u8,
                    stake_ves: r.get("stake_ves"),
                    observed_multiplier: r.get("observed_multiplier"),
                    implied_probability: r.get("implied_probability"),
                    outcome: match out_str.as_str() {
                        "WIN" => RoundOutcome::Win,
                        "CASHOUT" => RoundOutcome::Cashout,
                        _ => RoundOutcome::Loss,
                    },
                    net_pnl_ves: r.get("net_pnl_ves"),
                    bankroll_after_ves: r.get("bankroll_after_ves"),
                    ocr_abs_error: None,
                    created_at,
                }
            })
            .collect())
    }

    pub async fn compute_session_stats(&self, session_id: &str) -> Result<Option<SessionStats>> {
        let Some(session) = self.find_session(session_id).await? else {
            return Ok(None);
        };
        let rounds = self.list_rounds(session_id).await?;
        let bounds = RiskBounds {
            rtp_declared: session.rtp_declared,
            stop_loss_ves: session.stop_loss_ves,
            take_profit_ves: session.take_profit_ves,
            max_exposure_pct: session.max_exposure_pct,
            kelly_fraction: session.kelly_fraction,
        };
        Ok(Some(compute_session_stats(
            session.initial_bankroll,
            &rounds,
            &bounds,
        )))
    }

    pub async fn upsert_roi(&self, roi: &StoredRoi) -> Result<()> {
        let now = Utc::now().to_rfc3339();
        sqlx::query(
            "INSERT INTO roi_calibrations (id, profile_name, roi_key, x_norm, y_norm, w_norm, \
             h_norm, dhash_threshold, target_fps, avg_ocr_error, updated_at) \
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) \
             ON CONFLICT(profile_name, roi_key) DO UPDATE SET \
               x_norm = excluded.x_norm, \
               y_norm = excluded.y_norm, \
               w_norm = excluded.w_norm, \
               h_norm = excluded.h_norm, \
               dhash_threshold = excluded.dhash_threshold, \
               target_fps = excluded.target_fps, \
               avg_ocr_error = excluded.avg_ocr_error, \
               updated_at = excluded.updated_at",
        )
        .bind(&roi.id)
        .bind(&roi.profile_name)
        .bind(&roi.roi_key)
        .bind(roi.x_norm)
        .bind(roi.y_norm)
        .bind(roi.w_norm)
        .bind(roi.h_norm)
        .bind(roi.dhash_threshold)
        .bind(roi.target_fps)
        .bind(roi.avg_ocr_error)
        .bind(&now)
        .execute(&self.pool)
        .await?;
        Ok(())
    }

    pub async fn list_rois(&self, profile_name: &str) -> Result<Vec<StoredRoi>> {
        let rows = sqlx::query(
            "SELECT id, profile_name, roi_key, x_norm, y_norm, w_norm, h_norm, \
             dhash_threshold, target_fps, avg_ocr_error \
             FROM roi_calibrations WHERE profile_name = ? ORDER BY roi_key",
        )
        .bind(profile_name)
        .fetch_all(&self.pool)
        .await?;
        Ok(rows
            .into_iter()
            .map(|r| StoredRoi {
                id: r.get("id"),
                profile_name: r.get("profile_name"),
                roi_key: r.get("roi_key"),
                x_norm: r.get("x_norm"),
                y_norm: r.get("y_norm"),
                w_norm: r.get("w_norm"),
                h_norm: r.get("h_norm"),
                dhash_threshold: r.get("dhash_threshold"),
                target_fps: r.get("target_fps"),
                avg_ocr_error: r.get("avg_ocr_error"),
            })
            .collect())
    }

    pub async fn insert_contract(
        &self,
        contract: &Contract,
        is_valid: bool,
        notes: &str,
    ) -> Result<()> {
        let rules_json = serde_json::to_string(&contract.rules)?;
        let bounds_json = serde_json::to_string(&contract.risk_bounds)?;
        sqlx::query(
            "INSERT INTO secolai_johnson_contracts (contract_id, version, sha256_checksum, \
             rules_json, risk_bounds_json, is_valid, validation_notes, created_at) \
             VALUES (?, ?, ?, ?, ?, ?, ?, ?) \
             ON CONFLICT(contract_id) DO UPDATE SET \
               sha256_checksum = excluded.sha256_checksum, \
               rules_json = excluded.rules_json, \
               risk_bounds_json = excluded.risk_bounds_json, \
               is_valid = excluded.is_valid, \
               validation_notes = excluded.validation_notes",
        )
        .bind(&contract.contract_id)
        .bind(&contract.version)
        .bind(&contract.sha256_checksum)
        .bind(&rules_json)
        .bind(&bounds_json)
        .bind(i64::from(is_valid))
        .bind(notes)
        .bind(contract.created_at.to_rfc3339())
        .execute(&self.pool)
        .await?;
        Ok(())
    }

    pub async fn list_contracts(&self) -> Result<Vec<Contract>> {
        let rows = sqlx::query(
            "SELECT contract_id, version, sha256_checksum, rules_json, risk_bounds_json, \
             created_at FROM secolai_johnson_contracts ORDER BY created_at DESC LIMIT 100",
        )
        .fetch_all(&self.pool)
        .await?;
        let mut out = Vec::with_capacity(rows.len());
        for r in rows {
            let rules_str: String = r.get("rules_json");
            let bounds_str: String = r.get("risk_bounds_json");
            let created_str: String = r.get("created_at");
            let created_at = DateTime::parse_from_rfc3339(&created_str)
                .map(|d| d.with_timezone(&Utc))
                .unwrap_or_else(|_| Utc::now());
            out.push(Contract {
                contract_id: r.get("contract_id"),
                version: r.get("version"),
                sha256_checksum: r.get("sha256_checksum"),
                rules: serde_json::from_str(&rules_str).unwrap_or_default(),
                risk_bounds: serde_json::from_str(&bounds_str)?,
                created_at,
            });
        }
        Ok(out)
    }

    pub async fn log_delivery(&self, d: &DeliveryLog) -> Result<()> {
        sqlx::query(
            "INSERT INTO connector_deliveries (id, session_id, connector_type, target_masked, \
             event_type, hmac_signature, http_status, success, fallback_used, latency_ms, \
             error_message, created_at) \
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        .bind(&d.id)
        .bind(&d.session_id)
        .bind(&d.connector_type)
        .bind(&d.target_masked)
        .bind(&d.event_type)
        .bind(&d.hmac_signature)
        .bind(d.http_status)
        .bind(i64::from(d.success))
        .bind(i64::from(d.fallback_used))
        .bind(d.latency_ms)
        .bind(&d.error_message)
        .bind(&d.created_at)
        .execute(&self.pool)
        .await?;
        Ok(())
    }

    pub async fn list_deliveries(&self) -> Result<Vec<DeliveryLog>> {
        let rows = sqlx::query(
            "SELECT id, session_id, connector_type, target_masked, event_type, hmac_signature, \
             http_status, success, fallback_used, latency_ms, error_message, created_at \
             FROM connector_deliveries ORDER BY created_at DESC LIMIT 50",
        )
        .fetch_all(&self.pool)
        .await?;
        Ok(rows
            .into_iter()
            .map(|r| DeliveryLog {
                id: r.get("id"),
                session_id: r.get("session_id"),
                connector_type: r.get("connector_type"),
                target_masked: r.get("target_masked"),
                event_type: r.get("event_type"),
                hmac_signature: r.get("hmac_signature"),
                http_status: r.get("http_status"),
                success: r.get::<i64, _>("success") != 0,
                fallback_used: r.get::<i64, _>("fallback_used") != 0,
                latency_ms: r.get("latency_ms"),
                error_message: r.get("error_message"),
                created_at: r.get("created_at"),
            })
            .collect())
    }

    pub async fn export_rounds_csv(&self, session_id: &str) -> Result<String> {
        let rows = sqlx::query(
            "SELECT round_index, board_size, bad_portals, steps_cleared, stake_ves, \
             observed_multiplier, implied_probability, outcome, net_pnl_ves, bankroll_after_ves, \
             created_at FROM rounds WHERE session_id = ? ORDER BY round_index ASC",
        )
        .bind(session_id)
        .fetch_all(&self.pool)
        .await?;

        let mut csv = String::from(
            "round_index,board_size,bad_portals,steps_cleared,stake_ves,observed_multiplier,\
             implied_probability,outcome,net_pnl_ves,bankroll_after_ves,created_at\n",
        );
        for r in rows {
            csv.push_str(&format!(
                "{},{},{},{},{:.2},{:.4},{:.6},{},{:.2},{:.2},{}\n",
                r.get::<i64, _>("round_index"),
                r.get::<String, _>("board_size"),
                r.get::<i64, _>("bad_portals"),
                r.get::<i64, _>("steps_cleared"),
                r.get::<f64, _>("stake_ves"),
                r.get::<f64, _>("observed_multiplier"),
                r.get::<f64, _>("implied_probability"),
                r.get::<String, _>("outcome"),
                r.get::<f64, _>("net_pnl_ves"),
                r.get::<f64, _>("bankroll_after_ves"),
                r.get::<String, _>("created_at"),
            ));
        }
        Ok(csv)
    }

    pub async fn export_session_json(&self, session_id: &str) -> Result<Option<serde_json::Value>> {
        let Some(session) = self.find_session(session_id).await? else {
            return Ok(None);
        };
        let rounds = self.list_rounds(session_id).await?;
        let stats = self.compute_session_stats(session_id).await?;
        Ok(Some(serde_json::json!({
            "rng_notice": "Server-side RNG (RTP 99.00%). No deterministic predictors.",
            "session": session,
            "stats": stats,
            "rounds": rounds,
        })))
    }

    pub async fn get_or_init_neuro_memory(&self) -> Result<NeuroMemoryState> {
        let row = sqlx::query(
            "SELECT id, level, level_title, experience_points, next_level_xp, samples_learned, \
             rounds_learned, visual_accuracy_pct, ema_bad_ratio, ema_safe_ratio, \
             beta_alpha_json, beta_beta_json, rng_uniformity_z, rng_fairness_label, \
             tilt_risk_score, dominant_intent, calmness_label, updated_at \
             FROM neuro_memory WHERE id = 'primary'",
        )
        .fetch_optional(&self.pool)
        .await?;

        if let Some(r) = row {
            let alpha_str: String = r.get("beta_alpha_json");
            let beta_str: String = r.get("beta_beta_json");
            let intent_str: String = r.get("dominant_intent");
            let dominant_intent = match intent_str.as_str() {
                "STEADY_CONTROL" => PlayerIntent::SteadyControl,
                "IMPULSE_PACE" => PlayerIntent::ImpulsePace,
                "LOSS_CHASING" => PlayerIntent::LossChasing,
                "HIGH_CLIMB_AMBITION" => PlayerIntent::HighClimbAmbition,
                "STOP_LOSS_NEAR" => PlayerIntent::StopLossNear,
                _ => PlayerIntent::CalmExploration,
            };
            Ok(NeuroMemoryState {
                id: r.get("id"),
                level: r.get::<i64, _>("level").clamp(1, 10) as u8,
                level_title: r.get("level_title"),
                experience_points: r.get::<i64, _>("experience_points").max(0) as u32,
                next_level_xp: r.get::<i64, _>("next_level_xp").max(1) as u32,
                samples_learned: r.get::<i64, _>("samples_learned").max(0) as u32,
                rounds_learned: r.get::<i64, _>("rounds_learned").max(0) as u32,
                visual_accuracy_pct: r.get("visual_accuracy_pct"),
                ema_bad_ratio: r.get("ema_bad_ratio"),
                ema_safe_ratio: r.get("ema_safe_ratio"),
                beta_alpha_zones: serde_json::from_str(&alpha_str).unwrap_or_else(|_| vec![1.0; 25]),
                beta_beta_zones: serde_json::from_str(&beta_str).unwrap_or_else(|_| vec![1.0; 25]),
                rng_uniformity_z: r.get("rng_uniformity_z"),
                rng_fairness_label: r.get("rng_fairness_label"),
                tilt_risk_score: r.get::<i64, _>("tilt_risk_score").clamp(0, 100) as u8,
                dominant_intent,
                calmness_label: r.get("calmness_label"),
                updated_at: r.get("updated_at"),
            })
        } else {
            let fresh = NeuroMemoryState::default();
            self.save_neuro_memory(&fresh).await?;
            Ok(fresh)
        }
    }

    pub async fn save_neuro_memory(&self, state: &NeuroMemoryState) -> Result<()> {
        let alpha_json = serde_json::to_string(&state.beta_alpha_zones)?;
        let beta_json = serde_json::to_string(&state.beta_beta_zones)?;
        let intent_str = match state.dominant_intent {
            PlayerIntent::CalmExploration => "CALM_EXPLORATION",
            PlayerIntent::SteadyControl => "STEADY_CONTROL",
            PlayerIntent::ImpulsePace => "IMPULSE_PACE",
            PlayerIntent::LossChasing => "LOSS_CHASING",
            PlayerIntent::HighClimbAmbition => "HIGH_CLIMB_AMBITION",
            PlayerIntent::StopLossNear => "STOP_LOSS_NEAR",
        };
        sqlx::query(
            "INSERT INTO neuro_memory (id, level, level_title, experience_points, next_level_xp, \
             samples_learned, rounds_learned, visual_accuracy_pct, ema_bad_ratio, ema_safe_ratio, \
             beta_alpha_json, beta_beta_json, rng_uniformity_z, rng_fairness_label, \
             tilt_risk_score, dominant_intent, calmness_label, updated_at) \
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) \
             ON CONFLICT(id) DO UPDATE SET \
               level = excluded.level, \
               level_title = excluded.level_title, \
               experience_points = excluded.experience_points, \
               next_level_xp = excluded.next_level_xp, \
               samples_learned = excluded.samples_learned, \
               rounds_learned = excluded.rounds_learned, \
               visual_accuracy_pct = excluded.visual_accuracy_pct, \
               ema_bad_ratio = excluded.ema_bad_ratio, \
               ema_safe_ratio = excluded.ema_safe_ratio, \
               beta_alpha_json = excluded.beta_alpha_json, \
               beta_beta_json = excluded.beta_beta_json, \
               rng_uniformity_z = excluded.rng_uniformity_z, \
               rng_fairness_label = excluded.rng_fairness_label, \
               tilt_risk_score = excluded.tilt_risk_score, \
               dominant_intent = excluded.dominant_intent, \
               calmness_label = excluded.calmness_label, \
               updated_at = excluded.updated_at",
        )
        .bind(&state.id)
        .bind(i64::from(state.level))
        .bind(&state.level_title)
        .bind(i64::from(state.experience_points))
        .bind(i64::from(state.next_level_xp))
        .bind(i64::from(state.samples_learned))
        .bind(i64::from(state.rounds_learned))
        .bind(state.visual_accuracy_pct)
        .bind(state.ema_bad_ratio)
        .bind(state.ema_safe_ratio)
        .bind(&alpha_json)
        .bind(&beta_json)
        .bind(state.rng_uniformity_z)
        .bind(&state.rng_fairness_label)
        .bind(i64::from(state.tilt_risk_score))
        .bind(intent_str)
        .bind(&state.calmness_label)
        .bind(&state.updated_at)
        .execute(&self.pool)
        .await?;
        Ok(())
    }

    pub async fn reset_neuro_memory(&self) -> Result<NeuroMemoryState> {
        sqlx::query("DELETE FROM agent_signals")
            .execute(&self.pool)
            .await?;
        let fresh = NeuroMemoryState::default();
        self.save_neuro_memory(&fresh).await?;
        Ok(fresh)
    }

    pub async fn insert_agent_signal(
        &self,
        session_id: Option<&str>,
        sig: &RealTimeSignal,
    ) -> Result<()> {
        let severity_str = match sig.severity {
            SignalSeverity::Calm => "CALM",
            SignalSeverity::Caution => "CAUTION",
            SignalSeverity::Alert => "ALERT",
        };
        let intent_str = match sig.intent {
            PlayerIntent::CalmExploration => "CALM_EXPLORATION",
            PlayerIntent::SteadyControl => "STEADY_CONTROL",
            PlayerIntent::ImpulsePace => "IMPULSE_PACE",
            PlayerIntent::LossChasing => "LOSS_CHASING",
            PlayerIntent::HighClimbAmbition => "HIGH_CLIMB_AMBITION",
            PlayerIntent::StopLossNear => "STOP_LOSS_NEAR",
        };
        let phase_str = format!("{:?}", sig.phase);
        sqlx::query(
            "INSERT INTO agent_signals (id, session_id, title, detail, severity, intent, phase, \
             confidence, action_advice, created_at) \
             VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        )
        .bind(&sig.id)
        .bind(session_id)
        .bind(&sig.title)
        .bind(&sig.detail)
        .bind(severity_str)
        .bind(intent_str)
        .bind(&phase_str)
        .bind(sig.confidence)
        .bind(&sig.action_advice)
        .bind(&sig.created_at)
        .execute(&self.pool)
        .await?;
        Ok(())
    }

    pub async fn list_agent_signals(&self, limit: i64) -> Result<Vec<StoredAgentSignal>> {
        let rows = sqlx::query(
            "SELECT id, session_id, title, detail, severity, intent, phase, confidence, \
             action_advice, created_at FROM agent_signals ORDER BY created_at DESC LIMIT ?",
        )
        .bind(limit.clamp(1, 200))
        .fetch_all(&self.pool)
        .await?;
        Ok(rows
            .into_iter()
            .map(|r| StoredAgentSignal {
                id: r.get("id"),
                session_id: r.get("session_id"),
                title: r.get("title"),
                detail: r.get("detail"),
                severity: r.get("severity"),
                intent: r.get("intent"),
                phase: r.get("phase"),
                confidence: r.get("confidence"),
                action_advice: r.get("action_advice"),
                created_at: r.get("created_at"),
            })
            .collect())
    }

    pub async fn clear_session_history(&self, session_id: &str) -> Result<Option<f64>> {
        let Some(session) = self.find_session(session_id).await? else {
            return Ok(None);
        };
        sqlx::query("DELETE FROM rounds WHERE session_id = ?")
            .bind(session_id)
            .execute(&self.pool)
            .await?;
        sqlx::query("DELETE FROM frame_detections WHERE session_id = ?")
            .bind(session_id)
            .execute(&self.pool)
            .await?;
        sqlx::query("DELETE FROM agent_signals WHERE session_id = ?")
            .bind(session_id)
            .execute(&self.pool)
            .await?;
        let now = Utc::now().to_rfc3339();
        sqlx::query(
            "UPDATE sessions SET current_bankroll = ?, status = 'IDLE', updated_at = ? WHERE id = ?",
        )
        .bind(session.initial_bankroll)
        .bind(&now)
        .bind(session_id)
        .execute(&self.pool)
        .await?;
        Ok(Some(session.initial_bankroll))
    }

    pub fn pool(&self) -> &SqlitePool {
        &self.pool
    }
}
