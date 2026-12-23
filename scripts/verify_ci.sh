#!/usr/bin/env bash
set -euo pipefail

echo "== Teleport Telemetry Local Verification (Termux / Linux) =="

if command -v cargo >/dev/null 2>&1; then
  echo "[1/4] Formatting check"
  cargo fmt --all -- --check || cargo fmt --all
  echo "[2/4] Clippy"
  cargo clippy --workspace --all-targets -- -D warnings
  echo "[3/4] Rust unit tests"
  cargo test --workspace --all-targets
  echo "[4/4] Release build"
  cargo build --workspace --release
else
  echo "cargo not found; skipping Rust checks."
fi

if [ -x ./gradlew ]; then
  echo "[Android] Running unit tests & assembling debug APK"
  ./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon
fi
