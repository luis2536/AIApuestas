# Teleport Telemetry Web / Capacitor Shell

Modular HTML/TS/CSS client designed to run standalone or wrapped inside Capacitor/WebView against the Rust `api_server` backend (`http://127.0.0.1:8080`).

## Local Setup (Termux / Linux)

```bash
# 1. Start the Rust telemetry server
cargo run -p api_server

# 2. Compile TypeScript (requires tsc) and serve apps/web_android_shell
tsc --target ES2022 --module ES2022 apps/web_android_shell/*.ts
python3 -m http.server 4173 --directory apps/web_android_shell
```

## Security & Mathematical Rigor
- Non-dismissible RNG & financial risk warning banner pinned at top.
- Zero secrets stored in `localStorage`, `sessionStorage`, or bundled assets.
- Explicit FSM (`IDLE`, `CALIBRATING`, `CAPTURING`, `ANALYZING`, `DEGRADED_OFFLINE`, `LOCKED_STOP_LOSS`).
- Bounded drop-oldest frame queue prevents backpressure saturation during sampled capture.
