use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use thiserror::Error;
use uuid::Uuid;

pub const TELEPORT_DECLARED_RTP: f64 = 0.99;

#[derive(Debug, Error)]
pub enum TelemetryError {
    #[error("bad_portals must be between 1 and 5, got {0}")]
    InvalidBadPortals(u8),
    #[error("board_size must be Small or Large")]
    InvalidBoardSize,
    #[error("stake must be positive, got {0}")]
    InvalidStake(f64),
    #[error("bankroll must be non-negative, got {0}")]
    InvalidBankroll(f64),
    #[error("rtp must be in (0.0, 1.0], got {0}")]
    InvalidRtp(f64),
    #[error("kelly fraction must be in [0.0, 0.5], got {0}")]
    InvalidKellyFraction(f64),
    #[error("stop-loss threshold violated: drawdown {drawdown:.2} >= limit {limit:.2}")]
    StopLossTriggered { drawdown: f64, limit: f64 },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum SystemState {
    Idle,
    Calibrating,
    Capturing,
    Analyzing,
    DegradedOffline,
    LockedStopLoss,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum BoardSize {
    Small,
    Large,
}

impl BoardSize {
    /// Base number of portal columns/choices per row for each Teleport board configuration.
    pub fn portals_per_row(self) -> u8 {
        match self {
            BoardSize::Small => 6,
            BoardSize::Large => 20,
        }
    }

    pub fn max_rows(self) -> u8 {
        match self {
            BoardSize::Small => 12,
            BoardSize::Large => 13,
        }
    }

    /// Stepped pyramid width at 1-based row (Large: 20 at row 1 down to 8 at row 13).
    pub fn portals_at_row(self, row_one_based: u8) -> u8 {
        match self {
            BoardSize::Small => 6,
            BoardSize::Large => {
                let r = row_one_based.clamp(1, 13);
                (20 - (r - 1)).max(8)
            }
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum RoundOutcome {
    Win,
    Loss,
    Cashout,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ImpliedOdds {
    pub board_size: BoardSize,
    pub bad_portals: u8,
    pub step: u8,
    pub survival_prob_per_step: f64,
    pub cumulative_survival_prob: f64,
    pub fair_multiplier: f64,
    pub rtp_adjusted_multiplier: f64,
    pub house_edge: f64,
    pub expected_value_per_unit: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RiskBounds {
    pub rtp_declared: f64,
    pub stop_loss_ves: f64,
    pub take_profit_ves: f64,
    pub max_exposure_pct: f64,
    pub kelly_fraction: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct KellyEvaluation {
    pub raw_kelly_fraction: f64,
    pub fractional_kelly: f64,
    pub bounded_exposure_pct: f64,
    pub recommended_stake_ves: f64,
    pub expected_value: f64,
    pub warning: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RoundRecord {
    pub id: String,
    pub session_id: String,
    pub round_index: u32,
    pub board_size: BoardSize,
    pub bad_portals: u8,
    pub steps_cleared: u8,
    pub stake_ves: f64,
    pub observed_multiplier: f64,
    pub implied_probability: f64,
    pub outcome: RoundOutcome,
    pub net_pnl_ves: f64,
    pub bankroll_after_ves: f64,
    pub ocr_abs_error: Option<f64>,
    pub created_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SessionStats {
    pub total_rounds: usize,
    pub wins: usize,
    pub losses: usize,
    pub observed_win_rate: f64,
    pub mean_implied_prob: f64,
    pub calibration_delta: f64,
    pub total_staked_ves: f64,
    pub net_pnl_ves: f64,
    pub observed_rtp: f64,
    pub return_variance: f64,
    pub return_std_dev: f64,
    pub max_win_streak: usize,
    pub max_loss_streak: usize,
    pub peak_bankroll_ves: f64,
    pub max_drawdown_ves: f64,
    pub max_drawdown_pct: f64,
    pub mean_ocr_abs_error: Option<f64>,
    pub risk_state: SystemState,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MonteCarloRequest {
    pub initial_bankroll: f64,
    pub stake_ves: f64,
    pub board_size: BoardSize,
    pub bad_portals: u8,
    pub step: u8,
    pub rounds_per_trial: usize,
    pub trials: usize,
    pub stop_loss_ves: f64,
    pub take_profit_ves: f64,
    pub seed: Option<u64>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MonteCarloResult {
    pub trials_run: usize,
    pub rounds_per_trial: usize,
    pub theoretical_ev_per_round: f64,
    pub mean_final_bankroll: f64,
    pub median_final_bankroll: f64,
    pub p10_final_bankroll: f64,
    pub p90_final_bankroll: f64,
    pub stop_loss_hit_rate: f64,
    pub take_profit_hit_rate: f64,
    pub mean_max_drawdown_pct: f64,
    pub sample_curve: Vec<f64>,
    pub didactic_note: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AcademyLesson {
    pub id: &'static str,
    pub title: &'static str,
    pub category: &'static str,
    pub summary: &'static str,
    pub formula: &'static str,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum SignalSeverity {
    Calm,
    Caution,
    Alert,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum LiveAgentPhase {
    Standby,
    Watching,
    RoundActive,
    RoundRevealed,
    Navigating,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum PlayerIntent {
    CalmExploration,
    SteadyControl,
    ImpulsePace,
    LossChasing,
    HighClimbAmbition,
    StopLossNear,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RealTimeSignal {
    pub id: String,
    pub title: String,
    pub detail: String,
    pub severity: SignalSeverity,
    pub intent: PlayerIntent,
    pub phase: LiveAgentPhase,
    pub confidence: f64,
    pub action_advice: String,
    pub created_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct NeuroMemoryState {
    pub id: String,
    pub level: u8,
    pub level_title: String,
    pub experience_points: u32,
    pub next_level_xp: u32,
    pub samples_learned: u32,
    pub rounds_learned: u32,
    pub visual_accuracy_pct: f64,
    pub ema_bad_ratio: f64,
    pub ema_safe_ratio: f64,
    pub beta_alpha_zones: Vec<f64>,
    pub beta_beta_zones: Vec<f64>,
    pub rng_uniformity_z: f64,
    pub rng_fairness_label: String,
    pub tilt_risk_score: u8,
    pub dominant_intent: PlayerIntent,
    pub calmness_label: String,
    pub updated_at: String,
}

impl Default for NeuroMemoryState {
    fn default() -> Self {
        Self {
            id: "primary".to_string(),
            level: 1,
            level_title: "Nivel 1 · Inicial".to_string(),
            experience_points: 0,
            next_level_xp: 15,
            samples_learned: 0,
            rounds_learned: 0,
            visual_accuracy_pct: 62.0,
            ema_bad_ratio: 0.25,
            ema_safe_ratio: 0.15,
            beta_alpha_zones: vec![1.0; 25],
            beta_beta_zones: vec![1.0; 25],
            rng_uniformity_z: 0.0,
            rng_fairness_label: "Muestra pequeña (sigue capturando para calibrar)".to_string(),
            tilt_risk_score: 12,
            dominant_intent: PlayerIntent::CalmExploration,
            calmness_label: "Calma (12/100) · Ritmo saludable".to_string(),
            updated_at: Utc::now().to_rfc3339(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BehavioralEvaluation {
    pub tilt_risk_score: u8,
    pub dominant_intent: PlayerIntent,
    pub calmness_label: String,
    pub signals: Vec<RealTimeSignal>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct AgentAnalyzeRequest {
    pub session_id: Option<String>,
    pub bad_portals_detected: u32,
    pub safe_portals_detected: u32,
    #[serde(default)]
    pub bad_zone_counts_5x5: Vec<u32>,
    #[serde(default)]
    pub hamming_delta: u32,
    #[serde(default)]
    pub is_same_screen: bool,
    #[serde(default = "default_step")]
    pub target_step: u8,
    #[serde(default = "default_board_large")]
    pub board_size: BoardSize,
    #[serde(default)]
    pub recent_gap_seconds: Option<f64>,
}

fn default_step() -> u8 {
    1
}

fn default_board_large() -> BoardSize {
    BoardSize::Large
}

#[derive(Debug, Clone, Serialize)]
pub struct AgentAnalyzeResponse {
    pub phase: LiveAgentPhase,
    pub behavioral: BehavioralEvaluation,
    pub neuro_state: NeuroMemoryState,
}

/// Computes exact implied survival probabilities and RTP-adjusted multipliers for a Teleport step.
/// Note: Server-side RNG is independent per round; this describes mathematical odds only.
pub fn compute_implied_odds(
    board_size: BoardSize,
    bad_portals: u8,
    step: u8,
    rtp: f64,
) -> Result<ImpliedOdds, TelemetryError> {
    if !(1..=5).contains(&bad_portals) {
        return Err(TelemetryError::InvalidBadPortals(bad_portals));
    }
    if rtp <= 0.0 || rtp > 1.0 {
        return Err(TelemetryError::InvalidRtp(rtp));
    }
    let safe_step = step.clamp(1, board_size.max_rows());
    let mut cumulative_survival = 1.0_f64;
    let mut per_step_survival = 1.0_f64;
    for r in 1..=safe_step {
        let choices = board_size.portals_at_row(r) as f64;
        let safe_choices = (choices - bad_portals as f64).max(1.0);
        let p_row = safe_choices / choices;
        cumulative_survival *= p_row;
        per_step_survival = p_row;
    }
    let fair_multiplier = 1.0 / cumulative_survival;
    let rtp_adjusted_multiplier = (fair_multiplier * rtp * 100.0).floor() / 100.0;
    let ev = (cumulative_survival * rtp_adjusted_multiplier) - 1.0;

    Ok(ImpliedOdds {
        board_size,
        bad_portals,
        step: safe_step,
        survival_prob_per_step: per_step_survival,
        cumulative_survival_prob: cumulative_survival,
        fair_multiplier,
        rtp_adjusted_multiplier: rtp_adjusted_multiplier.max(1.01),
        house_edge: 1.0 - rtp,
        expected_value_per_unit: ev,
    })
}

/// Bounded fractional Kelly criterion.
/// Under server-side 99.00% RTP, expected value is negative; bounded stake is strictly 0.0.
pub fn evaluate_bounded_kelly(
    bankroll_ves: f64,
    win_prob: f64,
    payout_multiplier: f64,
    bounds: &RiskBounds,
) -> Result<KellyEvaluation, TelemetryError> {
    if bankroll_ves < 0.0 {
        return Err(TelemetryError::InvalidBankroll(bankroll_ves));
    }
    if !(0.0..=0.5).contains(&bounds.kelly_fraction) {
        return Err(TelemetryError::InvalidKellyFraction(bounds.kelly_fraction));
    }
    let p = win_prob.clamp(0.0, 1.0);
    let q = 1.0 - p;
    let b = (payout_multiplier - 1.0).max(0.0001);
    let raw_kelly = ((b * p) - q) / b;
    let ev = (p * payout_multiplier) - 1.0;

    let (fractional, bounded_pct, warning) = if raw_kelly <= 0.0 {
        (
            0.0,
            0.0,
            Some(
                "EV <= 0 bajo RNG con RTP 99.00%. Exposición óptima matemática: 0.00%.".to_string(),
            ),
        )
    } else {
        let frac = raw_kelly * bounds.kelly_fraction;
        let clamped = frac.min(bounds.max_exposure_pct).max(0.0);
        (frac, clamped, None)
    };

    Ok(KellyEvaluation {
        raw_kelly_fraction: raw_kelly,
        fractional_kelly: fractional,
        bounded_exposure_pct: bounded_pct,
        recommended_stake_ves: bankroll_ves * bounded_pct,
        expected_value: ev,
        warning,
    })
}

/// Computes descriptive session statistics, calibration error, variance, drawdown, and risk state.
pub fn compute_session_stats(
    initial_bankroll: f64,
    rounds: &[RoundRecord],
    bounds: &RiskBounds,
) -> SessionStats {
    let total_rounds = rounds.len();
    let mut wins = 0usize;
    let mut losses = 0usize;
    let mut total_staked = 0.0f64;
    let mut total_returned = 0.0f64;
    let mut net_pnl = 0.0f64;
    let mut implied_sum = 0.0f64;

    let mut cur_win_streak = 0usize;
    let mut cur_loss_streak = 0usize;
    let mut max_win_streak = 0usize;
    let mut max_loss_streak = 0usize;

    let mut peak = initial_bankroll;
    let mut max_dd_ves = 0.0f64;
    let mut max_dd_pct = 0.0f64;

    let mut returns: Vec<f64> = Vec::with_capacity(total_rounds);
    let mut ocr_errors: Vec<f64> = Vec::new();

    for r in rounds {
        total_staked += r.stake_ves;
        total_returned += (r.stake_ves + r.net_pnl_ves).max(0.0);
        net_pnl += r.net_pnl_ves;
        implied_sum += r.implied_probability;
        returns.push(if r.stake_ves > 0.0 {
            r.net_pnl_ves / r.stake_ves
        } else {
            0.0
        });

        if let Some(err) = r.ocr_abs_error {
            ocr_errors.push(err);
        }

        match r.outcome {
            RoundOutcome::Win | RoundOutcome::Cashout => {
                wins += 1;
                cur_win_streak += 1;
                cur_loss_streak = 0;
                max_win_streak = max_win_streak.max(cur_win_streak);
            }
            RoundOutcome::Loss => {
                losses += 1;
                cur_loss_streak += 1;
                cur_win_streak = 0;
                max_loss_streak = max_loss_streak.max(cur_loss_streak);
            }
        }

        if r.bankroll_after_ves > peak {
            peak = r.bankroll_after_ves;
        }
        let dd = (peak - r.bankroll_after_ves).max(0.0);
        if dd > max_dd_ves {
            max_dd_ves = dd;
        }
        if peak > 0.0 {
            max_dd_pct = max_dd_pct.max(dd / peak);
        }
    }

    let observed_win_rate = if total_rounds > 0 {
        wins as f64 / total_rounds as f64
    } else {
        0.0
    };
    let mean_implied_prob = if total_rounds > 0 {
        implied_sum / total_rounds as f64
    } else {
        0.0
    };
    let observed_rtp = if total_staked > 0.0 {
        total_returned / total_staked
    } else {
        bounds.rtp_declared
    };

    let mean_ret = if !returns.is_empty() {
        returns.iter().sum::<f64>() / returns.len() as f64
    } else {
        0.0
    };
    let return_variance = if returns.len() > 1 {
        returns
            .iter()
            .map(|x| (x - mean_ret).powi(2))
            .sum::<f64>()
            / (returns.len() - 1) as f64
    } else {
        0.0
    };

    let mean_ocr_abs_error = if !ocr_errors.is_empty() {
        Some(ocr_errors.iter().sum::<f64>() / ocr_errors.len() as f64)
    } else {
        None
    };

    let risk_state = if net_pnl <= -bounds.stop_loss_ves && bounds.stop_loss_ves > 0.0 {
        SystemState::LockedStopLoss
    } else {
        SystemState::Idle
    };

    SessionStats {
        total_rounds,
        wins,
        losses,
        observed_win_rate,
        mean_implied_prob,
        calibration_delta: observed_win_rate - mean_implied_prob,
        total_staked_ves: total_staked,
        net_pnl_ves: net_pnl,
        observed_rtp,
        return_variance,
        return_std_dev: return_variance.sqrt(),
        max_win_streak,
        max_loss_streak,
        peak_bankroll_ves: peak,
        max_drawdown_ves: max_dd_ves,
        max_drawdown_pct: max_dd_pct,
        mean_ocr_abs_error,
        risk_state,
    }
}

/// Deterministic xorshift64* generator for reproducible didactic Monte Carlo variance studies.
fn next_unit_f64(state: &mut u64) -> f64 {
    let mut x = *state;
    x ^= x >> 12;
    x ^= x << 25;
    x ^= x >> 27;
    *state = x;
    let mixed = x.wrapping_mul(0x2545_F491_4F6C_DD1D);
    (mixed as f64) / (u64::MAX as f64)
}

/// Educational Monte Carlo RNG variance simulation showing distribution of outcomes under 99% RTP.
pub fn run_monte_carlo_variance_sim(
    req: &MonteCarloRequest,
) -> Result<MonteCarloResult, TelemetryError> {
    if req.initial_bankroll <= 0.0 {
        return Err(TelemetryError::InvalidBankroll(req.initial_bankroll));
    }
    if req.stake_ves <= 0.0 {
        return Err(TelemetryError::InvalidStake(req.stake_ves));
    }
    let odds = compute_implied_odds(
        req.board_size,
        req.bad_portals,
        req.step,
        TELEPORT_DECLARED_RTP,
    )?;
    let trials = req.trials.clamp(10, 500);
    let rounds = req.rounds_per_trial.clamp(10, 500);
    let mut rng_state = req.seed.unwrap_or(0x9E37_79B9_7F4A_7C15).max(1);

    let mut finals = Vec::with_capacity(trials);
    let mut sl_hits = 0usize;
    let mut tp_hits = 0usize;
    let mut dd_sum = 0.0f64;
    let mut sample_curve = Vec::with_capacity(rounds + 1);

    for t in 0..trials {
        let mut bank = req.initial_bankroll;
        let mut peak = bank;
        let mut max_dd = 0.0f64;
        if t == 0 {
            sample_curve.push(bank);
        }
        for _ in 0..rounds {
            if bank < req.stake_ves {
                break;
            }
            let pnl = if next_unit_f64(&mut rng_state) < odds.cumulative_survival_prob {
                req.stake_ves * (odds.rtp_adjusted_multiplier - 1.0)
            } else {
                -req.stake_ves
            };
            bank = (bank + pnl).max(0.0);
            if bank > peak {
                peak = bank;
            }
            if peak > 0.0 {
                max_dd = max_dd.max((peak - bank) / peak);
            }
            if t == 0 {
                sample_curve.push(bank);
            }
            if req.stop_loss_ves > 0.0 && req.initial_bankroll - bank >= req.stop_loss_ves {
                sl_hits += 1;
                break;
            }
            if req.take_profit_ves > 0.0 && bank - req.initial_bankroll >= req.take_profit_ves {
                tp_hits += 1;
                break;
            }
        }
        dd_sum += max_dd;
        finals.push(bank);
    }

    finals.sort_by(|a, b| a.total_cmp(b));
    let mean_final = finals.iter().sum::<f64>() / finals.len() as f64;
    let median = finals[finals.len() / 2];
    let p10 = finals[(finals.len() as f64 * 0.10) as usize];
    let p90 = finals[((finals.len() as f64 * 0.90) as usize).min(finals.len() - 1)];

    Ok(MonteCarloResult {
        trials_run: trials,
        rounds_per_trial: rounds,
        theoretical_ev_per_round: odds.expected_value_per_unit * req.stake_ves,
        mean_final_bankroll: mean_final,
        median_final_bankroll: median,
        p10_final_bankroll: p10,
        p90_final_bankroll: p90,
        stop_loss_hit_rate: sl_hits as f64 / trials as f64,
        take_profit_hit_rate: tp_hits as f64 / trials as f64,
        mean_max_drawdown_pct: dd_sum / trials as f64,
        sample_curve,
        didactic_note: "Simulación educativa con RNG independiente: incluso con rachas positivas \
            en el percentil 90, la esperanza matemática media converge por debajo del bankroll \
            inicial debido al margen de la casa."
            .to_string(),
    })
}

pub fn academy_modules() -> Vec<AcademyLesson> {
    vec![
        AcademyLesson {
            id: "rng-independence",
            title: "Independencia RNG y Falacia del Jugador",
            category: "Probabilidad",
            summary: "Cada ronda de Teleport se resuelve en servidor sin memoria de rachas previas.",
            formula: "P(A_n | A_{n-1}) = P(A_n)",
        },
        AcademyLesson {
            id: "rtp-house-edge",
            title: "RTP 99.00% y Esperanza Negativa",
            category: "Matemática",
            summary: "El redondeo del multiplicador y el 1% de margen generan EV <= 0 a largo plazo.",
            formula: "EV = p * m - 1 <= -0.01",
        },
        AcademyLesson {
            id: "bounded-kelly",
            title: "Kelly Fraccional Acotado",
            category: "Riesgo",
            summary: "Cuando EV <= 0, Kelly recomienda 0% de exposición; ante ventaja teórica se acota.",
            formula: "f* = max(0, min(f_max, k * (bp - q)/b))",
        },
        AcademyLesson {
            id: "dhash-vision",
            title: "dHash64 y Deduplicación Perceptual",
            category: "Visión",
            summary: "Reduce carga comparando gradientes 9x8 mediante distancia de Hamming.",
            formula: "delta = popcount(h_t XOR h_{t-1})",
        },
        AcademyLesson {
            id: "secolai-sha256",
            title: "Integridad SHA-256 en Contratos",
            category: "Auditoría",
            summary: "Detecta cualquier modificación en límites de riesgo o reglas visuales.",
            formula: "H = SHA256(canonical_json(contract))",
        },
        AcademyLesson {
            id: "hmac-ssrf",
            title: "Webhooks HMAC-SHA256 y Anti-SSRF",
            category: "Seguridad",
            summary: "Firma payloads y bloquea destinos loopback o metadatos cloud.",
            formula: "X-Signature = HMAC_SHA256(secret, body)",
        },
    ]
}

pub fn new_round_id() -> String {
    Uuid::new_v4().to_string()
}

pub fn level_for_xp(xp: u32) -> (u8, String) {
    match xp {
        0..=14 => (1, "Nivel 1 · Inicial".to_string()),
        15..=39 => (2, "Nivel 2 · Observador".to_string()),
        40..=79 => (3, "Nivel 3 · Calibrado".to_string()),
        80..=139 => (4, "Nivel 4 · Analítico".to_string()),
        140..=219 => (5, "Nivel 5 · Avanzado".to_string()),
        _ => {
            let lvl = (6 + ((xp - 220) / 100)).min(10) as u8;
            (lvl, format!("Nivel {lvl} · Experto Local"))
        }
    }
}

pub fn next_level_threshold(level: u8) -> u32 {
    match level {
        1 => 15,
        2 => 40,
        3 => 80,
        4 => 140,
        5 => 220,
        n => 220 + (u32::from(n.saturating_sub(5)) * 100),
    }
}

pub fn compute_zone_uniformity_z(alpha_zones: &[f64]) -> f64 {
    let observed: Vec<f64> = alpha_zones.iter().map(|a| (a - 1.0).max(0.0)).collect();
    let total: f64 = observed.iter().sum();
    if total < 15.0 {
        return 0.0;
    }
    let expected = total / 25.0;
    if expected <= 0.0 {
        return 0.0;
    }
    let chi_sq: f64 = observed
        .iter()
        .map(|obs| {
            let diff = obs - expected;
            (diff * diff) / expected
        })
        .sum();
    let df = 24.0_f64;
    let w = (chi_sq / df).max(0.0).cbrt();
    (w - (1.0 - 2.0 / (9.0 * df))) / (2.0 / (9.0 * df)).sqrt()
}

pub fn fairness_label_for_z(total_samples: f64, z: f64) -> String {
    if total_samples < 15.0 {
        "Muestra pequeña (sigue capturando para calibrar)".to_string()
    } else if z <= 1.96 {
        "RNG normal y parejo (sin sesgo fuera de lo esperado)".to_string()
    } else if z <= 2.8 {
        "Leve variación temporal (esperable en rachas cortas)".to_string()
    } else {
        "Alta concentración visual en esta muestra (revisa el zoom/encuadre)".to_string()
    }
}

pub fn infer_live_phase(req: &AgentAnalyzeRequest) -> LiveAgentPhase {
    if req.bad_portals_detected >= 4 {
        LiveAgentPhase::RoundRevealed
    } else if req.safe_portals_detected >= 1 && req.bad_portals_detected <= 3 {
        LiveAgentPhase::RoundActive
    } else if req.hamming_delta >= 20 && req.bad_portals_detected == 0 {
        LiveAgentPhase::Navigating
    } else {
        LiveAgentPhase::Watching
    }
}

pub fn evaluate_behavioral_intent(
    req: &AgentAnalyzeRequest,
    phase: LiveAgentPhase,
    rounds: &[RoundRecord],
    stats: &SessionStats,
    bounds: &RiskBounds,
) -> BehavioralEvaluation {
    let now_str = Utc::now().to_rfc3339();
    let avg_gap = req.recent_gap_seconds.unwrap_or(10.0);
    let fast_pace = avg_gap < 3.0;

    let mut ordered = rounds.to_vec();
    ordered.sort_by_key(|r| r.round_index);
    let increased_stake_after_loss = ordered.len() >= 2 && {
        let prev = &ordered[ordered.len() - 2];
        let last = &ordered[ordered.len() - 1];
        prev.outcome == RoundOutcome::Loss && last.stake_ves > prev.stake_ves * 1.25
    };

    let drawdown_ratio = if bounds.stop_loss_ves > 0.0 {
        ((-stats.net_pnl_ves).max(0.0) / bounds.stop_loss_ves).clamp(0.0, 1.5)
    } else {
        0.0
    };

    let mut tilt: i32 = 10;
    if fast_pace {
        tilt += 28;
    }
    if increased_stake_after_loss {
        tilt += 35;
    }
    if stats.max_loss_streak >= 3
        && ordered.last().map(|r| r.outcome == RoundOutcome::Loss).unwrap_or(false)
    {
        tilt += 18;
    }
    if drawdown_ratio >= 0.7 {
        tilt += 24;
    }
    if f64::from(req.target_step) >= f64::from(req.board_size.max_rows()) * 0.65 {
        tilt += 12;
    }
    let tilt_score = tilt.clamp(0, 100) as u8;

    let dominant_intent = if drawdown_ratio >= 0.75 {
        PlayerIntent::StopLossNear
    } else if increased_stake_after_loss {
        PlayerIntent::LossChasing
    } else if fast_pace {
        PlayerIntent::ImpulsePace
    } else if req.target_step >= 6 {
        PlayerIntent::HighClimbAmbition
    } else if ordered.len() >= 3 {
        PlayerIntent::SteadyControl
    } else {
        PlayerIntent::CalmExploration
    };

    let mut signals = Vec::new();
    let visual_detail = match phase {
        LiveAgentPhase::RoundRevealed => format!(
            "El agente observó {} zonas rojas y {} azules al cierre de ronda.",
            req.bad_portals_detected, req.safe_portals_detected
        ),
        LiveAgentPhase::RoundActive => format!(
            "Detecto {} casilla(s) azul(es) abiertas en juego activo.",
            req.safe_portals_detected
        ),
        LiveAgentPhase::Navigating => {
            "Cambio grande de pantalla: navegación o ajustes.".to_string()
        }
        _ => "Vigilando tablero en espera de nuevos movimientos.".to_string(),
    };
    signals.push(RealTimeSignal {
        id: new_round_id(),
        title: "Observador en vivo".to_string(),
        detail: visual_detail,
        severity: if phase == LiveAgentPhase::RoundRevealed {
            SignalSeverity::Caution
        } else {
            SignalSeverity::Calm
        },
        intent: dominant_intent,
        phase,
        confidence: if req.bad_portals_detected + req.safe_portals_detected > 0 {
            0.86
        } else {
            0.68
        },
        action_advice: if phase == LiveAgentPhase::RoundActive {
            "Si alcanzaste tu fila objetivo, cobra a tiempo.".to_string()
        } else {
            "Observación continua activa.".to_string()
        },
        created_at: now_str.clone(),
    });

    let intent_severity = if tilt_score >= 65 {
        SignalSeverity::Alert
    } else if tilt_score >= 38 {
        SignalSeverity::Caution
    } else {
        SignalSeverity::Calm
    };
    let intent_detail = if increased_stake_after_loss {
        "Aumento de apuesta tras pérdida reciente (riesgo de persecución emocional).".to_string()
    } else if fast_pace {
        format!("Ritmo acelerado ({avg_gap:.1}s entre jugadas). Conviene desacelerar.")
    } else {
        "Ritmo estable dentro de parámetros observados.".to_string()
    };
    signals.push(RealTimeSignal {
        id: new_round_id(),
        title: "Análisis de intención".to_string(),
        detail: intent_detail,
        severity: intent_severity,
        intent: dominant_intent,
        phase,
        confidence: 0.82,
        action_advice: match intent_severity {
            SignalSeverity::Alert => "Haz una pausa breve y revisa tu stop-loss.".to_string(),
            SignalSeverity::Caution => "Mantén monto fijo sin escalar tras pérdida.".to_string(),
            SignalSeverity::Calm => "Sigue con control y disciplina de límites.".to_string(),
        },
        created_at: now_str,
    });

    let calmness_label = if tilt_score >= 65 {
        format!("Tensión alta ({tilt_score}/100) · Conviene pausar")
    } else if tilt_score >= 38 {
        format!("Atención ({tilt_score}/100) · Vigila tu ritmo")
    } else {
        format!("Calma ({tilt_score}/100) · Ritmo saludable")
    };

    BehavioralEvaluation {
        tilt_risk_score: tilt_score,
        dominant_intent,
        calmness_label,
        signals,
    }
}

pub fn learn_from_observation(
    current: &NeuroMemoryState,
    req: &AgentAnalyzeRequest,
    rounds_count: u32,
    behavioral: &BehavioralEvaluation,
) -> NeuroMemoryState {
    let lr = 0.18;
    let mut alphas = if current.beta_alpha_zones.len() == 25 {
        current.beta_alpha_zones.clone()
    } else {
        vec![1.0; 25]
    };
    let mut betas = if current.beta_beta_zones.len() == 25 {
        current.beta_beta_zones.clone()
    } else {
        vec![1.0; 25]
    };

    let mut samples = current.samples_learned;
    let mut xp = current.experience_points;
    let mut ema_bad = current.ema_bad_ratio;
    let mut ema_safe = current.ema_safe_ratio;
    let mut visual_acc = current.visual_accuracy_pct;

    if !req.is_same_screen {
        samples += 1;
        let has_det = req.bad_portals_detected + req.safe_portals_detected > 0;
        xp += if has_det { 4 } else { 2 };

        for (i, (alpha, beta)) in alphas.iter_mut().zip(betas.iter_mut()).enumerate() {
            let count = req.bad_zone_counts_5x5.get(i).copied().unwrap_or(0);
            if count > 0 {
                *alpha = (*alpha + f64::from(count)).min(5000.0);
            } else {
                *beta = (*beta + 0.15).min(5000.0);
            }
        }

        let obs_bad = (f64::from(req.bad_portals_detected) / 40.0).clamp(0.0, 1.0);
        let obs_safe = (f64::from(req.safe_portals_detected) / 25.0).clamp(0.0, 1.0);
        ema_bad = (1.0 - lr) * ema_bad + lr * obs_bad;
        ema_safe = (1.0 - lr) * ema_safe + lr * obs_safe;
        let target_acc = if has_det { 91.0 } else { 72.0 };
        visual_acc = ((1.0 - lr) * visual_acc + lr * target_acc).clamp(55.0, 97.0);
    }

    let total_xp = xp.max(samples * 3 + rounds_count * 5);
    let (level, level_title) = level_for_xp(total_xp);
    let next_level_xp = next_level_threshold(level);
    let total_hits: f64 = alphas.iter().map(|a| (a - 1.0).max(0.0)).sum();
    let z_score = compute_zone_uniformity_z(&alphas);
    let fairness = fairness_label_for_z(total_hits, z_score);

    NeuroMemoryState {
        id: current.id.clone(),
        level,
        level_title,
        experience_points: total_xp,
        next_level_xp,
        samples_learned: samples,
        rounds_learned: rounds_count,
        visual_accuracy_pct: visual_acc,
        ema_bad_ratio: ema_bad,
        ema_safe_ratio: ema_safe,
        beta_alpha_zones: alphas,
        beta_beta_zones: betas,
        rng_uniformity_z: z_score,
        rng_fairness_label: fairness,
        tilt_risk_score: behavioral.tilt_risk_score,
        dominant_intent: behavioral.dominant_intent,
        calmness_label: behavioral.calmness_label.clone(),
        updated_at: Utc::now().to_rfc3339(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn implied_odds_respects_99_rtp_house_edge() {
        let odds = compute_implied_odds(BoardSize::Small, 1, 1, TELEPORT_DECLARED_RTP).unwrap();
        assert!((odds.survival_prob_per_step - (5.0 / 6.0)).abs() < 1e-9);
        assert!(
            odds.expected_value_per_unit < 0.0,
            "RTP 99% must yield negative EV"
        );
    }

    #[test]
    fn implied_odds_rejects_out_of_bounds_portals() {
        assert!(compute_implied_odds(BoardSize::Large, 0, 1, 0.99).is_err());
        assert!(compute_implied_odds(BoardSize::Large, 6, 1, 0.99).is_err());
    }

    #[test]
    fn bounded_kelly_returns_zero_on_negative_ev() {
        let bounds = RiskBounds {
            rtp_declared: 0.99,
            stop_loss_ves: 200.0,
            take_profit_ves: 300.0,
            max_exposure_pct: 0.02,
            kelly_fraction: 0.25,
        };
        let eval = evaluate_bounded_kelly(1000.0, 0.8333, 1.18, &bounds).unwrap();
        assert!((eval.recommended_stake_ves - 0.0).abs() < 1e-9);
        assert!(eval.warning.is_some());
    }

    #[test]
    fn bounded_kelly_clamps_positive_edge_to_max_exposure() {
        let bounds = RiskBounds {
            rtp_declared: 0.99,
            stop_loss_ves: 200.0,
            take_profit_ves: 300.0,
            max_exposure_pct: 0.02,
            kelly_fraction: 0.25,
        };
        let eval = evaluate_bounded_kelly(1000.0, 0.75, 2.5, &bounds).unwrap();
        assert!((eval.bounded_exposure_pct - 0.02).abs() < 1e-9);
        assert!((eval.recommended_stake_ves - 20.0).abs() < 1e-9);
    }

    #[test]
    fn monte_carlo_variance_sim_is_reproducible() {
        let req = MonteCarloRequest {
            initial_bankroll: 1000.0,
            stake_ves: 20.0,
            board_size: BoardSize::Small,
            bad_portals: 1,
            step: 1,
            rounds_per_trial: 60,
            trials: 50,
            stop_loss_ves: 200.0,
            take_profit_ves: 200.0,
            seed: Some(42),
        };
        let r1 = run_monte_carlo_variance_sim(&req).unwrap();
        let r2 = run_monte_carlo_variance_sim(&req).unwrap();
        assert!((r1.mean_final_bankroll - r2.mean_final_bankroll).abs() < 1e-9);
        assert!(r1.theoretical_ev_per_round < 0.0);
        assert!(!r1.sample_curve.is_empty());
    }

    #[test]
    fn session_stats_triggers_stop_loss_lock() {
        let bounds = RiskBounds {
            rtp_declared: 0.99,
            stop_loss_ves: 100.0,
            take_profit_ves: 500.0,
            max_exposure_pct: 0.02,
            kelly_fraction: 0.25,
        };
        let rounds = vec![RoundRecord {
            id: new_round_id(),
            session_id: "s1".to_string(),
            round_index: 1,
            board_size: BoardSize::Small,
            bad_portals: 2,
            steps_cleared: 0,
            stake_ves: 120.0,
            observed_multiplier: 0.0,
            implied_probability: 4.0 / 6.0,
            outcome: RoundOutcome::Loss,
            net_pnl_ves: -120.0,
            bankroll_after_ves: 880.0,
            ocr_abs_error: Some(0.01),
            created_at: Utc::now(),
        }];
        let stats = compute_session_stats(1000.0, &rounds, &bounds);
        assert_eq!(stats.risk_state, SystemState::LockedStopLoss);
        assert_eq!(stats.max_loss_streak, 1);
        assert!((stats.max_drawdown_ves - 120.0).abs() < 1e-6);
    }

    #[test]
    fn neuro_engine_detects_loss_chasing_and_updates_bayesian_weights() {
        let bounds = RiskBounds {
            rtp_declared: 0.99,
            stop_loss_ves: 200.0,
            take_profit_ves: 300.0,
            max_exposure_pct: 0.02,
            kelly_fraction: 0.25,
        };
        let rounds = vec![
            RoundRecord {
                id: new_round_id(),
                session_id: "s1".to_string(),
                round_index: 1,
                board_size: BoardSize::Large,
                bad_portals: 5,
                steps_cleared: 0,
                stake_ves: 10.0,
                observed_multiplier: 0.0,
                implied_probability: 0.75,
                outcome: RoundOutcome::Loss,
                net_pnl_ves: -10.0,
                bankroll_after_ves: 990.0,
                ocr_abs_error: None,
                created_at: Utc::now(),
            },
            RoundRecord {
                id: new_round_id(),
                session_id: "s1".to_string(),
                round_index: 2,
                board_size: BoardSize::Large,
                bad_portals: 5,
                steps_cleared: 1,
                stake_ves: 30.0,
                observed_multiplier: 1.32,
                implied_probability: 0.75,
                outcome: RoundOutcome::Win,
                net_pnl_ves: 9.6,
                bankroll_after_ves: 999.6,
                ocr_abs_error: None,
                created_at: Utc::now(),
            },
        ];
        let stats = compute_session_stats(1000.0, &rounds, &bounds);
        let req = AgentAnalyzeRequest {
            session_id: Some("s1".to_string()),
            bad_portals_detected: 5,
            safe_portals_detected: 1,
            bad_zone_counts_5x5: vec![1; 25],
            hamming_delta: 8,
            is_same_screen: false,
            target_step: 1,
            board_size: BoardSize::Large,
            recent_gap_seconds: Some(2.0),
        };
        let phase = infer_live_phase(&req);
        assert_eq!(phase, LiveAgentPhase::RoundRevealed);
        let eval = evaluate_behavioral_intent(&req, phase, &rounds, &stats, &bounds);
        assert_eq!(eval.dominant_intent, PlayerIntent::LossChasing);
        assert!(eval.tilt_risk_score >= 65);

        let initial = NeuroMemoryState::default();
        let next = learn_from_observation(&initial, &req, rounds.len() as u32, &eval);
        assert_eq!(next.samples_learned, 1);
        assert!(next.experience_points >= 13);
        assert!(next.rng_uniformity_z <= 1.96);
        assert!(next.rng_fairness_label.contains("normal y parejo"));
    }
}
