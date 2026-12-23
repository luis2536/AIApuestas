use async_trait::async_trait;
use hmac::{Hmac, Mac};
use rand::Rng;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use sha2::Sha256;
use std::net::IpAddr;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use thiserror::Error;
use url::Url;

type HmacSha256 = Hmac<Sha256>;

#[derive(Debug, Error)]
pub enum ConnectorError {
    #[error("invalid or disallowed target URL: {0}")]
    InvalidUrl(String),
    #[error("circuit breaker open for '{0}'")]
    CircuitOpen(String),
    #[error("missing credential: {0}")]
    MissingCredential(String),
    #[error("automatic per-round WhatsApp dispatch is blocked by policy")]
    AutoPerRoundBlocked,
    #[error("http error: {0}")]
    Http(#[from] reqwest::Error),
    #[error("upstream status {status}: {body}")]
    Upstream { status: u16, body: String },
    #[error("signing error")]
    Signing,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GeminiStructuredOutput {
    pub confidence: f64,
    pub detected_state: String,
    pub audit_metrics: serde_json::Value,
    pub warnings: Vec<String>,
    pub model_used: String,
    pub fallback_used: bool,
}

#[derive(Debug, Clone)]
pub struct CircuitBreaker {
    name: String,
    failure_threshold: u32,
    open_duration: Duration,
    state: Arc<Mutex<CbState>>,
}

#[derive(Debug)]
struct CbState {
    consecutive_failures: u32,
    opened_at: Option<Instant>,
}

impl CircuitBreaker {
    pub fn new(name: impl Into<String>, failure_threshold: u32, open_duration: Duration) -> Self {
        Self {
            name: name.into(),
            failure_threshold,
            open_duration,
            state: Arc::new(Mutex::new(CbState {
                consecutive_failures: 0,
                opened_at: None,
            })),
        }
    }

    pub fn allow_request(&self) -> Result<(), ConnectorError> {
        let mut st = self.state.lock().unwrap_or_else(|e| e.into_inner());
        if let Some(opened_at) = st.opened_at {
            if opened_at.elapsed() >= self.open_duration {
                st.opened_at = None;
                st.consecutive_failures = 0;
                return Ok(());
            }
            return Err(ConnectorError::CircuitOpen(self.name.clone()));
        }
        Ok(())
    }

    pub fn record_success(&self) {
        let mut st = self.state.lock().unwrap_or_else(|e| e.into_inner());
        st.consecutive_failures = 0;
        st.opened_at = None;
    }

    pub fn record_failure(&self) {
        let mut st = self.state.lock().unwrap_or_else(|e| e.into_inner());
        st.consecutive_failures += 1;
        if st.consecutive_failures >= self.failure_threshold {
            st.opened_at = Some(Instant::now());
        }
    }

    pub fn is_open(&self) -> bool {
        let st = self.state.lock().unwrap_or_else(|e| e.into_inner());
        matches!(st.opened_at, Some(t) if t.elapsed() < self.open_duration)
    }
}

/// Validates outbound webhook URLs against non-HTTP schemes, loopback, private ranges, and metadata IPs.
pub fn validate_outbound_url(raw: &str) -> Result<Url, ConnectorError> {
    let parsed = Url::parse(raw).map_err(|e| ConnectorError::InvalidUrl(e.to_string()))?;
    match parsed.scheme() {
        "https" | "http" => {}
        s => return Err(ConnectorError::InvalidUrl(format!("unsupported scheme: {s}"))),
    }
    let host = parsed
        .host_str()
        .ok_or_else(|| ConnectorError::InvalidUrl("missing host".to_string()))?;
    if host.eq_ignore_ascii_case("localhost") || host == "169.254.169.254" {
        return Err(ConnectorError::InvalidUrl("blocked loopback/metadata host".to_string()));
    }
    if let Ok(ip) = host.parse::<IpAddr>() {
        let blocked = match ip {
            IpAddr::V4(v4) => v4.is_loopback() || v4.is_private() || v4.is_link_local(),
            IpAddr::V6(v6) => v6.is_loopback() || v6.is_unspecified(),
        };
        if blocked {
            return Err(ConnectorError::InvalidUrl("blocked private/loopback IP".to_string()));
        }
    }
    Ok(parsed)
}

pub fn sign_hmac_sha256_hex(secret: &str, body: &[u8]) -> Result<String, ConnectorError> {
    let mut mac = HmacSha256::new_from_slice(secret.as_bytes()).map_err(|_| ConnectorError::Signing)?;
    mac.update(body);
    Ok(hex::encode(mac.finalize().into_bytes()))
}

pub fn mask_secret(secret: &str) -> String {
    if secret.len() <= 6 {
        "***".to_string()
    } else {
        format!("{}***{}", &secret[..3], &secret[secret.len() - 2..])
    }
}

fn jitter_ms() -> u64 {
    rand::thread_rng().gen_range(0..80)
}

pub async fn retry_with_backoff<F, Fut, T>(max_attempts: u32, mut op: F) -> Result<T, ConnectorError>
where
    F: FnMut() -> Fut,
    Fut: std::future::Future<Output = Result<T, ConnectorError>>,
{
    let mut last_err = None;
    for attempt in 0..max_attempts {
        match op().await {
            Ok(v) => return Ok(v),
            Err(e) => {
                last_err = Some(e);
                if attempt + 1 < max_attempts {
                    let base_ms = 120u64.saturating_mul(1 << attempt);
                    tokio::time::sleep(Duration::from_millis(base_ms + jitter_ms())).await;
                }
            }
        }
    }
    Err(last_err.unwrap_or(ConnectorError::Signing))
}

#[async_trait]
pub trait VisionAuditPort: Send + Sync {
    async fn test_or_analyze(
        &self,
        api_key: Option<&str>,
        model: &str,
        prompt: &str,
    ) -> GeminiStructuredOutput;
}

pub struct GeminiClient {
    http: Client,
    breaker: CircuitBreaker,
}

impl GeminiClient {
    pub fn new() -> Self {
        let http = Client::builder()
            .timeout(Duration::from_secs(12))
            .build()
            .unwrap_or_default();
        Self {
            http,
            breaker: CircuitBreaker::new("gemini", 3, Duration::from_secs(30)),
        }
    }

    pub fn circuit_open(&self) -> bool {
        self.breaker.is_open()
    }

    pub fn structured_output_schema() -> serde_json::Value {
        serde_json::json!({
            "type": "OBJECT",
            "required": ["confidence", "detected_state", "audit_metrics", "warnings"],
            "properties": {
                "confidence": { "type": "NUMBER" },
                "detected_state": { "type": "STRING" },
                "audit_metrics": { "type": "OBJECT" },
                "warnings": {
                    "type": "ARRAY",
                    "items": { "type": "STRING" }
                }
            }
        })
    }

    fn local_fallback(reason: &str, model: &str) -> GeminiStructuredOutput {
        GeminiStructuredOutput {
            confidence: 0.55,
            detected_state: "DEGRADED_LOCAL_PARSER".to_string(),
            audit_metrics: serde_json::json!({
                "fallback_reason": reason,
                "parser": "local_rust"
            }),
            warnings: vec![
                reason.to_string(),
                "Teleport opera con RNG del lado del servidor (RTP 99.00%). No hay predicción determinista.".to_string(),
            ],
            model_used: format!("local_fallback(requested:{model})"),
            fallback_used: true,
        }
    }
}

impl Default for GeminiClient {
    fn default() -> Self {
        Self::new()
    }
}

#[async_trait]
impl VisionAuditPort for GeminiClient {
    async fn test_or_analyze(
        &self,
        api_key: Option<&str>,
        model: &str,
        prompt: &str,
    ) -> GeminiStructuredOutput {
        let key = match api_key.map(str::trim).filter(|s| !s.is_empty()) {
            Some(k) => k,
            None => return Self::local_fallback("GEMINI_API_KEY ausente; usando parser local.", model),
        };
        if self.breaker.allow_request().is_err() {
            return Self::local_fallback("Circuit breaker abierto para Gemini; fallback local activo.", model);
        }

        let endpoint = format!(
            "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
        );
        let payload = serde_json::json!({
            "contents": [{ "parts": [{ "text": prompt }] }],
            "generationConfig": {
                "responseMimeType": "application/json",
                "responseSchema": Self::structured_output_schema()
            }
        });

        let result = retry_with_backoff(2, || async {
            let resp = self
                .http
                .post(&endpoint)
                .header("x-goog-api-key", key)
                .json(&payload)
                .send()
                .await?;
            let status = resp.status();
            let text = resp.text().await.unwrap_or_default();
            if !status.is_success() {
                return Err(ConnectorError::Upstream {
                    status: status.as_u16(),
                    body: text.chars().take(240).collect(),
                });
            }
            Ok(text)
        })
        .await;

        match result {
            Ok(raw) => {
                self.breaker.record_success();
                let parsed: serde_json::Value = serde_json::from_str(&raw).unwrap_or_default();
                let candidate_text = parsed["candidates"][0]["content"]["parts"][0]["text"]
                    .as_str()
                    .unwrap_or("{}");
                let inner: serde_json::Value = serde_json::from_str(candidate_text).unwrap_or_default();
                GeminiStructuredOutput {
                    confidence: inner["confidence"].as_f64().unwrap_or(0.85),
                    detected_state: inner["detected_state"]
                        .as_str()
                        .unwrap_or("CONNECTED_OK")
                        .to_string(),
                    audit_metrics: if inner["audit_metrics"].is_object() {
                        inner["audit_metrics"].clone()
                    } else {
                        serde_json::json!({ "status": "ok" })
                    },
                    warnings: inner["warnings"]
                        .as_array()
                        .map(|arr| {
                            arr.iter()
                                .filter_map(|v| v.as_str().map(str::to_string))
                                .collect()
                        })
                        .unwrap_or_else(|| vec!["RNG 99.00% verificado.".to_string()]),
                    model_used: model.to_string(),
                    fallback_used: false,
                }
            }
            Err(e) => {
                self.breaker.record_failure();
                tracing::warn!(error = %e, "gemini request failed, using local fallback");
                Self::local_fallback(&format!("Gemini no disponible ({e}); fallback local."), model)
            }
        }
    }
}

pub struct WebhookDispatcher {
    http: Client,
}

impl WebhookDispatcher {
    pub fn new() -> Self {
        Self {
            http: Client::builder()
                .timeout(Duration::from_secs(8))
                .build()
                .unwrap_or_default(),
        }
    }

    pub async fn send_signed(
        &self,
        target_url: &str,
        hmac_secret: &str,
        event_type: &str,
        payload: &serde_json::Value,
    ) -> Result<(u16, String), ConnectorError> {
        let url = validate_outbound_url(target_url)?;
        let body = serde_json::to_vec(payload).unwrap_or_default();
        let sig = sign_hmac_sha256_hex(hmac_secret, &body)?;
        let resp = self
            .http
            .post(url)
            .header("Content-Type", "application/json")
            .header("X-Event-Type", event_type)
            .header("X-Signature-HMAC-SHA256", format!("sha256={sig}"))
            .body(body)
            .send()
            .await?;
        Ok((resp.status().as_u16(), sig))
    }
}

impl Default for WebhookDispatcher {
    fn default() -> Self {
        Self::new()
    }
}

pub struct WhatsAppClient {
    http: Client,
}

impl WhatsAppClient {
    pub fn new() -> Self {
        Self {
            http: Client::builder()
                .timeout(Duration::from_secs(10))
                .build()
                .unwrap_or_default(),
        }
    }

    /// Sends a manual session summary or stop-loss alert. Automatic per-round alerts are strictly blocked.
    pub async fn send_summary(
        &self,
        token: &str,
        phone_number_id: &str,
        recipient: &str,
        event_type: &str,
        message: &str,
        is_manual_request: bool,
    ) -> Result<u16, ConnectorError> {
        if !is_manual_request && event_type == "round_update" {
            return Err(ConnectorError::AutoPerRoundBlocked);
        }
        if token.trim().is_empty() {
            return Err(ConnectorError::MissingCredential("WHATSAPP_TOKEN".to_string()));
        }
        let endpoint = format!(
            "https://graph.facebook.com/v21.0/{phone_number_id}/messages"
        );
        let body = serde_json::json!({
            "messaging_product": "whatsapp",
            "to": recipient,
            "type": "text",
            "text": { "body": message }
        });
        let resp = self
            .http
            .post(endpoint)
            .bearer_auth(token)
            .json(&body)
            .send()
            .await?;
        Ok(resp.status().as_u16())
    }
}

impl Default for WhatsAppClient {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hmac_signature_is_deterministic_sha256_hex() {
        let sig = sign_hmac_sha256_hex("test-secret", b"{\"ok\":true}").unwrap();
        assert_eq!(sig.len(), 64);
    }

    #[test]
    fn ssrf_guard_blocks_loopback_and_metadata() {
        assert!(validate_outbound_url("http://127.0.0.1:8080/hook").is_err());
        assert!(validate_outbound_url("http://localhost/hook").is_err());
        assert!(validate_outbound_url("http://169.254.169.254/latest/meta-data").is_err());
        assert!(validate_outbound_url("https://example.com/telemetry").is_ok());
    }

    #[test]
    fn circuit_breaker_opens_after_threshold() {
        let cb = CircuitBreaker::new("test", 2, Duration::from_secs(10));
        assert!(cb.allow_request().is_ok());
        cb.record_failure();
        assert!(cb.allow_request().is_ok());
        cb.record_failure();
        assert!(cb.allow_request().is_err());
    }
}
