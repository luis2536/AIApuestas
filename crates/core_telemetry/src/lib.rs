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
        assert_eq!(eval.recommended_stake_ves, 0.0);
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
}
