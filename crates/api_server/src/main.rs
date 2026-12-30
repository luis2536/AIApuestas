use std::collections::HashMap;
use std::net::SocketAddr;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use axum::extract::{ConnectInfo, Path, Query, State};
use axum::http::{Method, StatusCode};
use axum::response::IntoResponse;
use axum::routing::{get, post};
use axum::{Json, Router};
use chrono::Utc;
use connectors::{mask_secret, GeminiClient, VisionAuditPort, WebhookDispatcher, WhatsAppClient};
use core_telemetry::{
    academy_modules, compute_implied_odds, compute_session_stats, evaluate_behavioral_intent,
    evaluate_bounded_kelly, infer_live_phase, learn_from_observation, run_monte_carlo_variance_sim,
    AgentAnalyzeRequest, AgentAnalyzeResponse, BoardSize, MonteCarloRequest, RiskBounds,
    RoundOutcome, SignalSeverity, TELEPORT_DECLARED_RTP,
};
use secolai_johnson::secolai_johnson_contracts::{
    create_signed_contract, json_schema as contract_json_schema, validate_contract, Contract,
    TelemetryRule,
};
use serde::{Deserialize, Serialize};
use storage_sqlite::{DeliveryLog, StoredRoi, TelemetryRepository};
use tower_http::cors::{Any, CorsLayer};
use tower_http::limit::RequestBodyLimitLayer;
use tower_http::trace::TraceLayer;
use uuid::Uuid;
use vision_roi::parse_frame_local;

#[derive(Clone)]
struct AppState {
    repo: TelemetryRepository,
    gemini: Arc<GeminiClient>,
    webhook: Arc<WebhookDispatcher>,
    whatsapp: Arc<WhatsAppClient>,
    rate_limiter: Arc<Mutex<HashMap<String, (u32, Instant)>>>,
    requests_total: Arc<AtomicU64>,
}

#[derive(Deserialize)]
struct CreateSessionReq {
    label: String,
    initial_bankroll: f64,
    stop_loss_ves: f64,
    take_profit_ves: f64,
    #[serde(default = "default_exposure")]
    max_exposure_pct: f64,
    #[serde(default = "default_kelly")]
    kelly_fraction: f64,
}

#[derive(Deserialize)]
struct RecordRoundReq {
    board_size: String,
    bad_portals: u8,
    steps_cleared: u8,
    stake_ves: f64,
    outcome: RoundOutcome,
    #[serde(default)]
    notes: String,
}

fn default_exposure() -> f64 {
    0.02
}

fn default_kelly() -> f64 {
    0.25
}

fn default_dhash_threshold() -> u32 {
    6
}

#[derive(Deserialize)]
struct OddsQuery {
    board_size: Option<String>,
    bad_portals: Option<u8>,
    step: Option<u8>,
    bankroll: Option<f64>,
    max_exposure_pct: Option<f64>,
    kelly_fraction: Option<f64>,
}

#[derive(Deserialize)]
struct FrameAnalyzeReq {
    sample_bytes_hex: String,
    previous_dhash_hex: Option<String>,
    #[serde(default = "default_dhash_threshold")]
    dhash_threshold: u32,
}

#[derive(Deserialize)]
struct CreateContractReq {
    version: String,
    rules: Vec<TelemetryRule>,
    risk_bounds: RiskBounds,
}

#[derive(Deserialize)]
struct GeminiTestReq {
    api_key: Option<String>,
    model: Option<String>,
}

#[derive(Deserialize)]
struct WebhookTestReq {
    target_url: String,
    hmac_secret: String,
    event_type: Option<String>,
    payload: serde_json::Value,
}

#[derive(Deserialize)]
struct WhatsAppSendReq {
    token: String,
    phone_number_id: String,
    recipient: String,
    event_type: String,
    message: String,
    #[serde(default)]
    is_manual_request: bool,
}

#[derive(Deserialize)]
struct ExportQuery {
    session_id: String,
}

#[derive(Serialize)]
struct HealthResponse {
    status: &'static str,
    version: &'static str,
    rng_notice: &'static str,
    rtp_declared: f64,
    gemini_circuit_open: bool,
    requests_total: u64,
    timestamp: String,
}

fn check_rate_limit(state: &AppState, ip: &str) -> bool {
    let mut map = state.rate_limiter.lock().unwrap_or_else(|e| e.into_inner());
    let now = Instant::now();
    let entry = map.entry(ip.to_string()).or_insert((0, now));
    if now.duration_since(entry.1) >= Duration::from_secs(60) {
        *entry = (1, now);
        return true;
    }
    entry.0 += 1;
    entry.0 <= 120
}

#[tokio::main]
async fn main() -> anyhow::Result<()> {
    tracing_subscriber::fmt()
        .json()
        .with_env_filter(
            tracing_subscriber::EnvFilter::try_from_default_env()
                .unwrap_or_else(|_| "info,api_server=debug".into()),
        )
        .init();

    let db_url = std::env::var("DATABASE_URL")
        .unwrap_or_else(|_| "sqlite://teleport_telemetry.db?mode=rwc".to_string());
    let bind_addr: SocketAddr = std::env::var("BIND_ADDR")
        .unwrap_or_else(|_| "127.0.0.1:8080".to_string())
        .parse()?;

    let repo = TelemetryRepository::connect(&db_url).await?;
    let state = AppState {
        repo,
        gemini: Arc::new(GeminiClient::new()),
        webhook: Arc::new(WebhookDispatcher::new()),
        whatsapp: Arc::new(WhatsAppClient::new()),
        rate_limiter: Arc::new(Mutex::new(HashMap::new())),
        requests_total: Arc::new(AtomicU64::new(0)),
    };

    let cors = CorsLayer::new()
        .allow_methods([Method::GET, Method::POST, Method::OPTIONS])
        .allow_headers(Any)
        .allow_origin(Any);

    let app = Router::new()
        .route("/health", get(health))
        .route("/metrics", get(metrics))
        .route("/api/v1/sessions", get(list_sessions).post(create_session))
        .route(
            "/api/v1/sessions/{id}/rounds",
            get(list_session_rounds).post(create_session_round),
        )
        .route("/api/v1/sessions/{id}/stats", get(get_session_stats))
        .route("/api/v1/sessions/{id}/clear", post(clear_session_history))
        .route("/api/v1/odds", get(get_odds))
        .route("/api/v1/simulation/monte-carlo", post(run_monte_carlo))
        .route("/api/v1/academy/modules", get(get_academy_modules))
        .route("/api/v1/frames/analyze", post(analyze_frame))
        .route("/api/v1/agent/analyze", post(analyze_agent_realtime))
        .route("/api/v1/neuro/state", get(get_neuro_state))
        .route("/api/v1/neuro/reset", post(reset_neuro_state))
        .route("/api/v1/rois", get(list_rois).post(upsert_roi))
        .route(
            "/api/v1/secolai-johnson/contracts",
            get(list_contracts).post(create_contract),
        )
        .route(
            "/api/v1/secolai-johnson/contracts/validate",
            post(validate_contract_endpoint),
        )
        .route(
            "/api/v1/secolai-johnson/schema",
            get(|| async { Json(contract_json_schema()) }),
        )
        .route("/api/v1/connectors/gemini/test", post(test_gemini))
        .route("/api/v1/connectors/webhook/test", post(test_webhook))
        .route("/api/v1/connectors/whatsapp/send", post(send_whatsapp))
        .route("/api/v1/connectors/deliveries", get(list_deliveries))
        .route("/api/v1/export/csv", get(export_csv))
        .route("/api/v1/export/json", get(export_json))
        .layer(RequestBodyLimitLayer::new(2 * 1024 * 1024))
        .layer(TraceLayer::new_for_http())
        .layer(cors)
        .with_state(state);

    tracing::info!(%bind_addr, "teleport telemetry api_server listening");
    let listener = tokio::net::TcpListener::bind(bind_addr).await?;
    axum::serve(
        listener,
        app.into_make_service_with_connect_info::<SocketAddr>(),
    )
    .await?;
    Ok(())
}

async fn health(State(state): State<AppState>) -> impl IntoResponse {
    let total = state.requests_total.fetch_add(1, Ordering::Relaxed) + 1;
    Json(HealthResponse {
        status: "ok",
        version: env!("CARGO_PKG_VERSION"),
        rng_notice: "Server-side RNG (RTP 99.00%). No deterministic predictors.",
        rtp_declared: TELEPORT_DECLARED_RTP,
        gemini_circuit_open: state.gemini.circuit_open(),
        requests_total: total,
        timestamp: Utc::now().to_rfc3339(),
    })
}

async fn metrics(State(state): State<AppState>) -> impl IntoResponse {
    let total = state.requests_total.load(Ordering::Relaxed);
    let cb_open = i32::from(state.gemini.circuit_open());
    format!(
        "# HELP teleport_requests_total Total HTTP requests\n\
         # TYPE teleport_requests_total counter\n\
         teleport_requests_total {total}\n\
         # HELP teleport_gemini_circuit_open Gemini circuit breaker open flag\n\
         # TYPE teleport_gemini_circuit_open gauge\n\
         teleport_gemini_circuit_open {cb_open}\n"
    )
}

async fn get_academy_modules() -> impl IntoResponse {
    Json(serde_json::json!({ "modules": academy_modules() }))
}

async fn run_monte_carlo(Json(req): Json<MonteCarloRequest>) -> impl IntoResponse {
    match run_monte_carlo_variance_sim(&req) {
        Ok(res) => (StatusCode::OK, Json(serde_json::json!(res))),
        Err(e) => (
            StatusCode::BAD_REQUEST,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn list_sessions(State(state): State<AppState>) -> impl IntoResponse {
    match state.repo.list_sessions().await {
        Ok(sessions) => (
            StatusCode::OK,
            Json(serde_json::json!({ "sessions": sessions })),
        ),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn create_session(
    State(state): State<AppState>,
    Json(req): Json<CreateSessionReq>,
) -> impl IntoResponse {
    if req.initial_bankroll <= 0.0 || req.take_profit_ves <= 0.0 || req.stop_loss_ves < 0.0 {
        return (
            StatusCode::BAD_REQUEST,
            Json(serde_json::json!({ "error": "Invalid bankroll or risk bounds" })),
        );
    }
    match state
        .repo
        .create_session(
            &req.label,
            req.initial_bankroll,
            req.stop_loss_ves,
            req.take_profit_ves,
            req.max_exposure_pct.clamp(0.001, 0.25),
            req.kelly_fraction.clamp(0.0, 0.5),
        )
        .await
    {
        Ok(session) => (StatusCode::CREATED, Json(serde_json::json!(session))),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn list_session_rounds(
    State(state): State<AppState>,
    Path(session_id): Path<String>,
) -> impl IntoResponse {
    match state.repo.list_rounds(&session_id).await {
        Ok(rounds) => (
            StatusCode::OK,
            Json(serde_json::json!({ "session_id": session_id, "rounds": rounds })),
        ),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn create_session_round(
    State(state): State<AppState>,
    Path(session_id): Path<String>,
    Json(req): Json<RecordRoundReq>,
) -> impl IntoResponse {
    if req.stake_ves <= 0.0 {
        return (
            StatusCode::BAD_REQUEST,
            Json(serde_json::json!({ "error": "stake_ves must be positive" })),
        );
    }
    let board = if req.board_size.eq_ignore_ascii_case("large") {
        BoardSize::Large
    } else {
        BoardSize::Small
    };
    let odds = match compute_implied_odds(
        board,
        req.bad_portals,
        req.steps_cleared.max(1),
        TELEPORT_DECLARED_RTP,
    ) {
        Ok(o) => o,
        Err(e) => {
            return (
                StatusCode::BAD_REQUEST,
                Json(serde_json::json!({ "error": e.to_string() })),
            )
        }
    };
    match state
        .repo
        .insert_round(
            &session_id,
            board,
            req.bad_portals,
            req.steps_cleared,
            req.stake_ves,
            req.outcome,
            &odds,
            &req.notes,
        )
        .await
    {
        Ok(round) => (StatusCode::CREATED, Json(serde_json::json!(round))),
        Err(e) => (
            StatusCode::BAD_REQUEST,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn get_session_stats(
    State(state): State<AppState>,
    Path(session_id): Path<String>,
) -> impl IntoResponse {
    match state.repo.compute_session_stats(&session_id).await {
        Ok(Some(stats)) => (StatusCode::OK, Json(serde_json::json!(stats))),
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(serde_json::json!({ "error": "session not found" })),
        ),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn get_odds(Query(q): Query<OddsQuery>) -> impl IntoResponse {
    let board = match q.board_size.as_deref() {
        Some("large") => BoardSize::Large,
        _ => BoardSize::Small,
    };
    let bad = q.bad_portals.unwrap_or(1);
    let step = q.step.unwrap_or(1);
    match compute_implied_odds(board, bad, step, TELEPORT_DECLARED_RTP) {
        Ok(odds) => {
            let bounds = RiskBounds {
                rtp_declared: TELEPORT_DECLARED_RTP,
                stop_loss_ves: 200.0,
                take_profit_ves: 300.0,
                max_exposure_pct: q.max_exposure_pct.unwrap_or(0.02).clamp(0.001, 0.25),
                kelly_fraction: q.kelly_fraction.unwrap_or(0.25).clamp(0.0, 0.5),
            };
            let kelly = evaluate_bounded_kelly(
                q.bankroll.unwrap_or(1000.0),
                odds.cumulative_survival_prob,
                odds.rtp_adjusted_multiplier,
                &bounds,
            )
            .ok();
            (
                StatusCode::OK,
                Json(serde_json::json!({ "implied_odds": odds, "kelly": kelly })),
            )
        }
        Err(e) => (
            StatusCode::BAD_REQUEST,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn analyze_frame(Json(req): Json<FrameAnalyzeReq>) -> impl IntoResponse {
    let bytes: Vec<u8> = (0..req.sample_bytes_hex.len())
        .step_by(2)
        .filter_map(|i| {
            req.sample_bytes_hex
                .get(i..i + 2)
                .and_then(|s| u8::from_str_radix(s, 16).ok())
        })
        .collect();
    let prev = req
        .previous_dhash_hex
        .as_deref()
        .and_then(|h| u64::from_str_radix(h, 16).ok());
    let parsed = parse_frame_local(&bytes, prev, req.dhash_threshold);
    (StatusCode::OK, Json(parsed))
}

async fn list_rois(
    State(state): State<AppState>,
    Query(q): Query<HashMap<String, String>>,
) -> impl IntoResponse {
    let profile = q.get("profile").map(String::as_str).unwrap_or("default");
    match state.repo.list_rois(profile).await {
        Ok(rois) => (StatusCode::OK, Json(serde_json::json!({ "rois": rois }))),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn upsert_roi(
    State(state): State<AppState>,
    Json(mut roi): Json<StoredRoi>,
) -> impl IntoResponse {
    if roi.id.is_empty() {
        roi.id = Uuid::new_v4().to_string();
    }
    match state.repo.upsert_roi(&roi).await {
        Ok(_) => (
            StatusCode::OK,
            Json(serde_json::json!({ "saved": true, "roi": roi })),
        ),
        Err(e) => (
            StatusCode::BAD_REQUEST,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn list_contracts(State(state): State<AppState>) -> impl IntoResponse {
    match state.repo.list_contracts().await {
        Ok(contracts) => (
            StatusCode::OK,
            Json(serde_json::json!({ "contracts": contracts })),
        ),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn create_contract(
    State(state): State<AppState>,
    Json(req): Json<CreateContractReq>,
) -> impl IntoResponse {
    match create_signed_contract(req.version, req.rules, req.risk_bounds) {
        Ok(contract) => {
            if let Err(e) = state
                .repo
                .insert_contract(&contract, true, "Signed and verified via SHA-256")
                .await
            {
                return (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    Json(serde_json::json!({ "error": e.to_string() })),
                );
            }
            (StatusCode::CREATED, Json(serde_json::json!(contract)))
        }
        Err(e) => (
            StatusCode::UNPROCESSABLE_ENTITY,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn validate_contract_endpoint(Json(contract): Json<Contract>) -> impl IntoResponse {
    let report = validate_contract(&contract);
    let code = if report.is_valid {
        StatusCode::OK
    } else {
        StatusCode::UNPROCESSABLE_ENTITY
    };
    (code, Json(report))
}

async fn list_deliveries(State(state): State<AppState>) -> impl IntoResponse {
    match state.repo.list_deliveries().await {
        Ok(items) => (
            StatusCode::OK,
            Json(serde_json::json!({ "deliveries": items })),
        ),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn test_gemini(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    Json(req): Json<GeminiTestReq>,
) -> impl IntoResponse {
    if !check_rate_limit(&state, &addr.ip().to_string()) {
        return (
            StatusCode::TOO_MANY_REQUESTS,
            Json(serde_json::json!({ "error": "rate limit exceeded" })),
        );
    }
    let start = Instant::now();
    let model = req
        .model
        .or_else(|| std::env::var("GEMINI_MODEL").ok())
        .unwrap_or_else(|| "gemini-2.5-flash".to_string());
    let env_key = std::env::var("GEMINI_API_KEY").ok();
    let effective_key = req.api_key.as_deref().or(env_key.as_deref());

    let out = state
        .gemini
        .test_or_analyze(
            effective_key,
            &model,
            "Verify JSON telemetry schema readiness for RNG 99.00% auditing only.",
        )
        .await;

    let _ = state
        .repo
        .log_delivery(&DeliveryLog {
            id: Uuid::new_v4().to_string(),
            session_id: None,
            connector_type: "gemini_test".to_string(),
            target_masked: effective_key
                .map(mask_secret)
                .unwrap_or_else(|| "local_fallback".to_string()),
            event_type: "connection_test".to_string(),
            hmac_signature: None,
            http_status: Some(if out.fallback_used { 503 } else { 200 }),
            success: !out.fallback_used,
            fallback_used: out.fallback_used,
            latency_ms: start.elapsed().as_millis() as i64,
            error_message: if out.fallback_used {
                out.warnings.first().cloned()
            } else {
                None
            },
            created_at: Utc::now().to_rfc3339(),
        })
        .await;

    (StatusCode::OK, Json(serde_json::json!(out)))
}

async fn test_webhook(
    State(state): State<AppState>,
    Json(req): Json<WebhookTestReq>,
) -> impl IntoResponse {
    let start = Instant::now();
    let event_type = req
        .event_type
        .unwrap_or_else(|| "session_audit".to_string());
    match state
        .webhook
        .send_signed(&req.target_url, &req.hmac_secret, &event_type, &req.payload)
        .await
    {
        Ok((status, sig)) => {
            let _ = state
                .repo
                .log_delivery(&DeliveryLog {
                    id: Uuid::new_v4().to_string(),
                    session_id: None,
                    connector_type: "webhook_hmac".to_string(),
                    target_masked: mask_secret(&req.target_url),
                    event_type,
                    hmac_signature: Some(sig.clone()),
                    http_status: Some(i64::from(status)),
                    success: (200..300).contains(&status),
                    fallback_used: false,
                    latency_ms: start.elapsed().as_millis() as i64,
                    error_message: None,
                    created_at: Utc::now().to_rfc3339(),
                })
                .await;
            (
                StatusCode::OK,
                Json(serde_json::json!({ "status": status, "signature_hmac_sha256": sig })),
            )
        }
        Err(e) => (
            StatusCode::BAD_REQUEST,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn send_whatsapp(
    State(state): State<AppState>,
    Json(req): Json<WhatsAppSendReq>,
) -> impl IntoResponse {
    let start = Instant::now();
    match state
        .whatsapp
        .send_summary(
            &req.token,
            &req.phone_number_id,
            &req.recipient,
            &req.event_type,
            &req.message,
            req.is_manual_request,
        )
        .await
    {
        Ok(status) => {
            let _ = state
                .repo
                .log_delivery(&DeliveryLog {
                    id: Uuid::new_v4().to_string(),
                    session_id: None,
                    connector_type: "whatsapp_manual".to_string(),
                    target_masked: mask_secret(&req.recipient),
                    event_type: req.event_type,
                    hmac_signature: None,
                    http_status: Some(i64::from(status)),
                    success: (200..300).contains(&status),
                    fallback_used: false,
                    latency_ms: start.elapsed().as_millis() as i64,
                    error_message: None,
                    created_at: Utc::now().to_rfc3339(),
                })
                .await;
            (StatusCode::OK, Json(serde_json::json!({ "status": status })))
        }
        Err(e) => (
            StatusCode::FORBIDDEN,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn export_csv(
    State(state): State<AppState>,
    Query(q): Query<ExportQuery>,
) -> impl IntoResponse {
    match state.repo.export_rounds_csv(&q.session_id).await {
        Ok(csv) => (
            StatusCode::OK,
            [("Content-Type", "text/csv; charset=utf-8")],
            csv,
        )
            .into_response(),
        Err(e) => (StatusCode::INTERNAL_SERVER_ERROR, e.to_string()).into_response(),
    }
}

async fn export_json(
    State(state): State<AppState>,
    Query(q): Query<ExportQuery>,
) -> impl IntoResponse {
    match state.repo.export_session_json(&q.session_id).await {
        Ok(Some(payload)) => (StatusCode::OK, Json(payload)),
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(serde_json::json!({ "error": "session not found" })),
        ),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn analyze_agent_realtime(
    State(state): State<AppState>,
    Json(req): Json<AgentAnalyzeRequest>,
) -> impl IntoResponse {
    let phase = infer_live_phase(&req);
    let rounds = match req.session_id.as_deref() {
        Some(sid) => state.repo.list_rounds(sid).await.unwrap_or_default(),
        None => Vec::new(),
    };
    let bounds = if let Some(sid) = req.session_id.as_deref() {
        state
            .repo
            .find_session(sid)
            .await
            .ok()
            .flatten()
            .map(|s| RiskBounds {
                rtp_declared: s.rtp_declared,
                stop_loss_ves: s.stop_loss_ves,
                take_profit_ves: s.take_profit_ves,
                max_exposure_pct: s.max_exposure_pct,
                kelly_fraction: s.kelly_fraction,
            })
            .unwrap_or(RiskBounds {
                rtp_declared: TELEPORT_DECLARED_RTP,
                stop_loss_ves: 200.0,
                take_profit_ves: 300.0,
                max_exposure_pct: 0.02,
                kelly_fraction: 0.25,
            })
    } else {
        RiskBounds {
            rtp_declared: TELEPORT_DECLARED_RTP,
            stop_loss_ves: 200.0,
            take_profit_ves: 300.0,
            max_exposure_pct: 0.02,
            kelly_fraction: 0.25,
        }
    };
    let stats = compute_session_stats(1000.0, &rounds, &bounds);
    let behavioral = evaluate_behavioral_intent(&req, phase, &rounds, &stats, &bounds);
    let current_neuro = match state.repo.get_or_init_neuro_memory().await {
        Ok(n) => n,
        Err(e) => {
            return (
                StatusCode::INTERNAL_SERVER_ERROR,
                Json(serde_json::json!({ "error": e.to_string() })),
            )
        }
    };
    let next_neuro = learn_from_observation(&current_neuro, &req, rounds.len() as u32, &behavioral);
    if let Err(e) = state.repo.save_neuro_memory(&next_neuro).await {
        return (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(serde_json::json!({ "error": e.to_string() })),
        );
    }
    for sig in &behavioral.signals {
        if sig.severity != SignalSeverity::Calm {
            let _ = state
                .repo
                .insert_agent_signal(req.session_id.as_deref(), sig)
                .await;
        }
    }
    (
        StatusCode::OK,
        Json(serde_json::json!(AgentAnalyzeResponse {
            phase,
            behavioral,
            neuro_state: next_neuro,
        })),
    )
}

async fn get_neuro_state(State(state): State<AppState>) -> impl IntoResponse {
    match state.repo.get_or_init_neuro_memory().await {
        Ok(neuro) => {
            let signals = state.repo.list_agent_signals(20).await.unwrap_or_default();
            (
                StatusCode::OK,
                Json(serde_json::json!({ "neuro_state": neuro, "recent_signals": signals })),
            )
        }
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn reset_neuro_state(State(state): State<AppState>) -> impl IntoResponse {
    match state.repo.reset_neuro_memory().await {
        Ok(fresh) => (StatusCode::OK, Json(serde_json::json!(fresh))),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}

async fn clear_session_history(
    State(state): State<AppState>,
    Path(session_id): Path<String>,
) -> impl IntoResponse {
    match state.repo.clear_session_history(&session_id).await {
        Ok(Some(restored)) => (
            StatusCode::OK,
            Json(serde_json::json!({ "cleared": true, "restored_bankroll": restored })),
        ),
        Ok(None) => (
            StatusCode::NOT_FOUND,
            Json(serde_json::json!({ "error": "session not found" })),
        ),
        Err(e) => (
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(serde_json::json!({ "error": e.to_string() })),
        ),
    }
}
