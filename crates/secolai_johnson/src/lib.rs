//! Namespace `secolai_johnson_contracts`: typed contract registry, canonical SHA-256
//! checksum verification, JSON Schema generator, and anti-predictor compliance guard.

pub mod secolai_johnson_contracts {
    use chrono::{DateTime, Utc};
    use core_telemetry::RiskBounds;
    use serde::{Deserialize, Serialize};
    use sha2::{Digest, Sha256};
    use thiserror::Error;
    use uuid::Uuid;

    const FORBIDDEN_CLAIMS: &[&str] = &[
        "100%",
        "acierto garantizado",
        "predictor determinista",
        "guaranteed win",
        "deterministic predictor",
        "win rate guaranteed",
    ];

    #[derive(Debug, Error)]
    pub enum ContractError {
        #[error("contract checksum mismatch: expected {expected}, computed {computed}")]
        ChecksumMismatch { expected: String, computed: String },
        #[error("forbidden non-rigorous claim detected: '{0}'")]
        ForbiddenClaim(String),
        #[error("invalid risk bounds: {0}")]
        InvalidRiskBounds(String),
        #[error("serialization failed: {0}")]
        Serialization(#[from] serde_json::Error),
    }

    #[derive(Debug, Clone, Serialize, Deserialize)]
    pub struct TelemetryRule {
        pub rule_id: String,
        pub description: String,
        pub max_ocr_error_threshold: f64,
        pub skip_duplicate_hamming: u8,
        pub enabled: bool,
    }

    #[derive(Debug, Clone, Serialize, Deserialize)]
    pub struct Contract {
        pub contract_id: String,
        pub version: String,
        pub sha256_checksum: String,
        pub rules: Vec<TelemetryRule>,
        pub risk_bounds: RiskBounds,
        pub created_at: DateTime<Utc>,
    }

    #[derive(Debug, Clone, Serialize, Deserialize)]
    pub struct ContractValidationReport {
        pub contract_id: String,
        pub is_valid: bool,
        pub checksum_ok: bool,
        pub computed_checksum: String,
        pub compliance_warnings: Vec<String>,
        pub errors: Vec<String>,
    }

    pub fn canonical_payload(
        contract_id: &str,
        version: &str,
        rules: &[TelemetryRule],
        risk_bounds: &RiskBounds,
        created_at: &DateTime<Utc>,
    ) -> Result<String, ContractError> {
        #[derive(Serialize)]
        struct Canonical<'a> {
            contract_id: &'a str,
            version: &'a str,
            rules: &'a [TelemetryRule],
            risk_bounds: &'a RiskBounds,
            created_at: String,
        }
        let body = Canonical {
            contract_id,
            version,
            rules,
            risk_bounds,
            created_at: created_at.to_rfc3339(),
        };
        Ok(serde_json::to_string(&body)?)
    }

    pub fn compute_sha256_hex(input: &str) -> String {
        let mut hasher = Sha256::new();
        hasher.update(input.as_bytes());
        hex::encode(hasher.finalize())
    }

    pub fn create_signed_contract(
        version: String,
        rules: Vec<TelemetryRule>,
        risk_bounds: RiskBounds,
    ) -> Result<Contract, ContractError> {
        let contract_id = format!("sj-{}", Uuid::new_v4().simple());
        let created_at = Utc::now();
        validate_rules_and_bounds(&rules, &risk_bounds)?;
        let payload = canonical_payload(&contract_id, &version, &rules, &risk_bounds, &created_at)?;
        let sha256_checksum = compute_sha256_hex(&payload);
        Ok(Contract {
            contract_id,
            version,
            sha256_checksum,
            rules,
            risk_bounds,
            created_at,
        })
    }

    pub fn validate_rules_and_bounds(
        rules: &[TelemetryRule],
        risk_bounds: &RiskBounds,
    ) -> Result<(), ContractError> {
        if risk_bounds.rtp_declared <= 0.0 || risk_bounds.rtp_declared > 1.0 {
            return Err(ContractError::InvalidRiskBounds(
                "rtp_declared must be in (0.0, 1.0]".to_string(),
            ));
        }
        if risk_bounds.max_exposure_pct <= 0.0 || risk_bounds.max_exposure_pct > 0.25 {
            return Err(ContractError::InvalidRiskBounds(
                "max_exposure_pct must be in (0.0, 0.25]".to_string(),
            ));
        }
        if risk_bounds.kelly_fraction < 0.0 || risk_bounds.kelly_fraction > 0.5 {
            return Err(ContractError::InvalidRiskBounds(
                "kelly_fraction must be in [0.0, 0.5]".to_string(),
            ));
        }
        for rule in rules {
            let lower = rule.description.to_lowercase();
            for forbidden in FORBIDDEN_CLAIMS {
                if lower.contains(forbidden) {
                    return Err(ContractError::ForbiddenClaim((*forbidden).to_string()));
                }
            }
        }
        Ok(())
    }

    pub fn validate_contract(contract: &Contract) -> ContractValidationReport {
        let mut errors = Vec::new();
        let mut warnings = Vec::new();

        let computed = match canonical_payload(
            &contract.contract_id,
            &contract.version,
            &contract.rules,
            &contract.risk_bounds,
            &contract.created_at,
        ) {
            Ok(p) => compute_sha256_hex(&p),
            Err(e) => {
                errors.push(e.to_string());
                String::new()
            }
        };

        let checksum_ok = !computed.is_empty() && computed == contract.sha256_checksum;
        if !checksum_ok {
            errors.push(format!(
                "SHA-256 mismatch: expected {}, got {}",
                contract.sha256_checksum, computed
            ));
        }

        if let Err(e) = validate_rules_and_bounds(&contract.rules, &contract.risk_bounds) {
            errors.push(e.to_string());
        }

        if contract.rules.is_empty() {
            warnings.push("El contrato no define reglas de auditoría visual.".to_string());
        }

        ContractValidationReport {
            contract_id: contract.contract_id.clone(),
            is_valid: errors.is_empty(),
            checksum_ok,
            computed_checksum: computed,
            compliance_warnings: warnings,
            errors,
        }
    }

    pub fn json_schema() -> serde_json::Value {
        serde_json::json!({
            "$schema": "https://json-schema.org/draft/2020-12/schema",
            "title": "secolai_johnson_contracts.Contract",
            "type": "object",
            "required": ["contract_id", "version", "sha256_checksum", "rules", "risk_bounds", "created_at"],
            "properties": {
                "contract_id": { "type": "string", "minLength": 4 },
                "version": { "type": "string", "pattern": "^\\d+\\.\\d+\\.\\d+$" },
                "sha256_checksum": { "type": "string", "pattern": "^[a-f0-9]{64}$" },
                "rules": {
                    "type": "array",
                    "items": {
                        "type": "object",
                        "required": ["rule_id", "description", "max_ocr_error_threshold", "skip_duplicate_hamming", "enabled"],
                        "properties": {
                            "rule_id": { "type": "string" },
                            "description": { "type": "string" },
                            "max_ocr_error_threshold": { "type": "number", "minimum": 0.0 },
                            "skip_duplicate_hamming": { "type": "integer", "minimum": 0, "maximum": 64 },
                            "enabled": { "type": "boolean" }
                        }
                    }
                },
                "risk_bounds": {
                    "type": "object",
                    "required": ["rtp_declared", "stop_loss_ves", "take_profit_ves", "max_exposure_pct", "kelly_fraction"],
                    "properties": {
                        "rtp_declared": { "type": "number", "exclusiveMinimum": 0.0, "maximum": 1.0 },
                        "stop_loss_ves": { "type": "number", "minimum": 0.0 },
                        "take_profit_ves": { "type": "number", "minimum": 0.0 },
                        "max_exposure_pct": { "type": "number", "exclusiveMinimum": 0.0, "maximum": 0.25 },
                        "kelly_fraction": { "type": "number", "minimum": 0.0, "maximum": 0.5 }
                    }
                },
                "created_at": { "type": "string", "format": "date-time" }
            }
        })
    }
}

#[cfg(test)]
mod tests {
    use super::secolai_johnson_contracts::*;
    use core_telemetry::RiskBounds;

    fn sample_bounds() -> RiskBounds {
        RiskBounds {
            rtp_declared: 0.99,
            stop_loss_ves: 150.0,
            take_profit_ves: 300.0,
            max_exposure_pct: 0.02,
            kelly_fraction: 0.25,
        }
    }

    #[test]
    fn signed_contract_validates_cleanly() {
        let contract = create_signed_contract(
            "1.0.0".to_string(),
            vec![TelemetryRule {
                rule_id: "roi-ocr-audit".to_string(),
                description: "Verify ground-truth OCR error stays under threshold".to_string(),
                max_ocr_error_threshold: 0.05,
                skip_duplicate_hamming: 6,
                enabled: true,
            }],
            sample_bounds(),
        )
        .unwrap();

        let report = validate_contract(&contract);
        assert!(report.is_valid);
        assert!(report.checksum_ok);
        assert_eq!(report.computed_checksum.len(), 64);
    }

    #[test]
    fn tampered_contract_fails_checksum_validation() {
        let mut contract = create_signed_contract(
            "1.0.0".to_string(),
            vec![],
            sample_bounds(),
        )
        .unwrap();
        contract.risk_bounds.stop_loss_ves = 9999.0;
        let report = validate_contract(&contract);
        assert!(!report.is_valid);
        assert!(!report.checksum_ok);
    }

    #[test]
    fn forbidden_predictor_claim_is_rejected() {
        let res = create_signed_contract(
            "1.0.0".to_string(),
            vec![TelemetryRule {
                rule_id: "bad".to_string(),
                description: "Predictor determinista de acierto garantizado".to_string(),
                max_ocr_error_threshold: 0.01,
                skip_duplicate_hamming: 4,
                enabled: true,
            }],
            sample_bounds(),
        );
        assert!(res.is_err());
    }
}
