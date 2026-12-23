use serde::{Deserialize, Serialize};
use std::collections::VecDeque;
use thiserror::Error;

#[derive(Debug, Error)]
pub enum VisionError {
    #[error("empty frame buffer")]
    EmptyFrame,
    #[error("invalid ROI bounds for '{0}'")]
    InvalidRoi(String),
    #[error("buffer dimension mismatch: expected {expected} bytes, got {actual}")]
    BufferMismatch { expected: usize, actual: usize },
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RoiBox {
    pub roi_key: String,
    pub x_norm: f64,
    pub y_norm: f64,
    pub w_norm: f64,
    pub h_norm: f64,
}

/// Zero-copy view into an RGBA or grayscale frame buffer.
pub struct FrameSlice<'a> {
    pub width: usize,
    pub height: usize,
    pub channels: usize,
    pub bytes: &'a [u8],
}

impl<'a> FrameSlice<'a> {
    pub fn new(width: usize, height: usize, channels: usize, bytes: &'a [u8]) -> Result<Self, VisionError> {
        let expected = width.saturating_mul(height).saturating_mul(channels);
        if expected == 0 || bytes.is_empty() {
            return Err(VisionError::EmptyFrame);
        }
        if bytes.len() < expected {
            return Err(VisionError::BufferMismatch {
                expected,
                actual: bytes.len(),
            });
        }
        Ok(Self {
            width,
            height,
            channels,
            bytes: &bytes[..expected],
        })
    }

    /// Computes a zero-copy row slice for a normalized ROI crop without allocating.
    pub fn row_slice(&self, roi: &RoiBox, row_offset: usize) -> Result<&'a [u8], VisionError> {
        if !(0.0..=1.0).contains(&roi.x_norm)
            || !(0.0..=1.0).contains(&roi.y_norm)
            || roi.w_norm <= 0.0
            || roi.h_norm <= 0.0
            || roi.x_norm + roi.w_norm > 1.0001
            || roi.y_norm + roi.h_norm > 1.0001
        {
            return Err(VisionError::InvalidRoi(roi.roi_key.clone()));
        }
        let start_y = ((roi.y_norm * self.height as f64) as usize).min(self.height - 1);
        let y = (start_y + row_offset).min(self.height - 1);
        let start_x = ((roi.x_norm * self.width as f64) as usize).min(self.width - 1);
        let end_x = (((roi.x_norm + roi.w_norm) * self.width as f64) as usize)
            .clamp(start_x + 1, self.width);
        let stride = self.width * self.channels;
        let base = y * stride;
        Ok(&self.bytes[base + start_x * self.channels..base + end_x * self.channels])
    }
}

/// Computes a 64-bit difference hash (dHash) over a 9x8 luma grid sampled from arbitrary byte slices.
pub fn compute_dhash64(frame: &FrameSlice<'_>) -> u64 {
    let mut grid = [0u8; 9 * 8];
    for gy in 0..8usize {
        let sy = (gy * frame.height) / 8;
        for gx in 0..9usize {
            let sx = (gx * frame.width) / 9;
            let idx = (sy * frame.width + sx) * frame.channels;
            let luma = if frame.channels >= 3 {
                let r = frame.bytes[idx] as u32;
                let g = frame.bytes[idx + 1] as u32;
                let b = frame.bytes[idx + 2] as u32;
                ((299 * r + 587 * g + 114 * b) / 1000) as u8
            } else {
                frame.bytes[idx]
            };
            grid[gy * 9 + gx] = luma;
        }
    }
    let mut hash = 0u64;
    let mut bit = 0u32;
    for gy in 0..8usize {
        for gx in 0..8usize {
            if grid[gy * 9 + gx] > grid[gy * 9 + gx + 1] {
                hash |= 1u64 << bit;
            }
            bit += 1;
        }
    }
    hash
}

pub fn hamming_distance(a: u64, b: u64) -> u32 {
    (a ^ b).count_ones()
}

/// Bounded drop-oldest queue to prevent video frame backpressure saturation.
#[derive(Debug)]
pub struct DropOldestQueue<T> {
    capacity: usize,
    items: VecDeque<T>,
    dropped_count: u64,
}

impl<T> DropOldestQueue<T> {
    pub fn new(capacity: usize) -> Self {
        Self {
            capacity: capacity.max(1),
            items: VecDeque::with_capacity(capacity.max(1)),
            dropped_count: 0,
        }
    }

    pub fn push(&mut self, item: T) -> bool {
        let mut dropped = false;
        if self.items.len() >= self.capacity {
            self.items.pop_front();
            self.dropped_count += 1;
            dropped = true;
        }
        self.items.push_back(item);
        dropped
    }

    pub fn pop(&mut self) -> Option<T> {
        self.items.pop_front()
    }

    pub fn len(&self) -> usize {
        self.items.len()
    }

    pub fn is_empty(&self) -> bool {
        self.items.is_empty()
    }

    pub fn dropped_count(&self) -> u64 {
        self.dropped_count
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LocalParseResult {
    pub parser_source: String,
    pub dhash_hex: String,
    pub hamming_delta: u32,
    pub skipped_duplicate: bool,
    pub detected_state: String,
    pub confidence: f64,
    pub audit_metrics: serde_json::Value,
    pub warnings: Vec<String>,
}

/// Deterministic local fallback parser used when Gemini API is absent, timed out, or quota-limited.
/// Evaluates visual perceptual delta and luminance telemetry only (never predicts RNG outcomes).
pub fn parse_frame_local(
    raw_bytes: &[u8],
    previous_dhash: Option<u64>,
    dhash_threshold: u32,
) -> LocalParseResult {
    let side = ((raw_bytes.len() as f64).sqrt().floor() as usize).max(1);
    let len = side * side;
    let slice = FrameSlice::new(side, side, 1, &raw_bytes[..len.min(raw_bytes.len())]);
    let (hash, mean_luma) = match slice {
        Ok(f) => {
            let sum: u64 = f.bytes.iter().map(|&b| b as u64).sum();
            let mean = sum as f64 / f.bytes.len() as f64;
            (compute_dhash64(&f), mean)
        }
        Err(_) => (0u64, 0.0),
    };
    let delta = previous_dhash.map(|prev| hamming_distance(prev, hash)).unwrap_or(64);
    let skipped = previous_dhash.is_some() && delta <= dhash_threshold;

    let detected_state = if raw_bytes.is_empty() {
        "EMPTY_BUFFER"
    } else if skipped {
        "DUPLICATE_FRAME_SKIPPED"
    } else {
        "FRAME_READY_FOR_AUDIT"
    };

    LocalParseResult {
        parser_source: "local_rust".to_string(),
        dhash_hex: format!("{hash:016x}"),
        hamming_delta: delta,
        skipped_duplicate: skipped,
        detected_state: detected_state.to_string(),
        confidence: if raw_bytes.is_empty() { 0.0 } else { 0.62 },
        audit_metrics: serde_json::json!({
            "mean_luma": mean_luma,
            "bytes_sampled": raw_bytes.len(),
            "dhash_threshold": dhash_threshold
        }),
        warnings: vec![
            "Fallback local activo: parser perceptual sin inferencia LLM.".to_string(),
            "Teleport opera con RNG del lado del servidor (RTP 99.00%).".to_string(),
        ],
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn drop_oldest_queue_caps_capacity() {
        let mut q = DropOldestQueue::new(2);
        assert!(!q.push(1));
        assert!(!q.push(2));
        assert!(q.push(3));
        assert_eq!(q.dropped_count(), 1);
        assert_eq!(q.pop(), Some(2));
        assert_eq!(q.pop(), Some(3));
    }

    #[test]
    fn identical_frames_yield_zero_hamming_delta() {
        let data: Vec<u8> = (0u8..81).collect();
        let f = FrameSlice::new(9, 9, 1, &data).unwrap();
        let h1 = compute_dhash64(&f);
        let h2 = compute_dhash64(&f);
        assert_eq!(hamming_distance(h1, h2), 0);
    }

    #[test]
    fn zero_copy_roi_slice_works() {
        let data: Vec<u8> = (0u8..100).collect();
        let f = FrameSlice::new(10, 10, 1, &data).unwrap();
        let roi = RoiBox {
            roi_key: "saldo_ves".to_string(),
            x_norm: 0.2,
            y_norm: 0.1,
            w_norm: 0.4,
            h_norm: 0.2,
        };
        let row = f.row_slice(&roi, 0).unwrap();
        assert_eq!(row, &[12, 13, 14, 15]);
    }
}
