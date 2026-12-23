import { TelemetryApiClient } from "./api_client.js";
import { DropOldestFrameQueue, TelemetryStateMachine } from "./state_machine.js";

const fsm = new TelemetryStateMachine();
const queue = new DropOldestFrameQueue(8);
const api = new TelemetryApiClient("http://127.0.0.1:8080");

const byId = <T extends HTMLElement>(id: string): T => document.getElementById(id) as T;
const write = (id: string, data: unknown) => {
  byId(id).textContent = typeof data === "string" ? data : JSON.stringify(data, null, 2);
};

let lastDhash: string | undefined;

const badge = byId("fsm-badge");
fsm.subscribe((state) => {
  badge.textContent = state;
  badge.className = `fsm-badge state-${state.toLowerCase()}`;
});

// Tab switching
document.querySelectorAll<HTMLButtonElement>(".tab").forEach((btn) => {
  btn.addEventListener("click", () => {
    document.querySelectorAll(".tab").forEach((b) => b.classList.remove("active"));
    document.querySelectorAll(".panel").forEach((p) => p.classList.remove("active"));
    btn.classList.add("active");
    byId(`tab-${btn.dataset.tab}`).classList.add("active");
  });
});

// Decoupled ROI overlay drawing
const roiCanvas = byId<HTMLCanvasElement>("roi-overlay");
const roiCtx = roiCanvas.getContext("2d");
const defaultRois = [
  { label: "saldo_ves", x: 0.04, y: 0.05, w: 0.24, h: 0.12, color: "#8be34a" },
  { label: "multiplicador_lateral", x: 0.74, y: 0.18, w: 0.22, h: 0.56, color: "#22d3ee" },
  { label: "matriz_portales", x: 0.18, y: 0.24, w: 0.52, h: 0.62, color: "#5b3df5" },
  { label: "selector_portales_malos", x: 0.04, y: 0.24, w: 0.12, h: 0.34, color: "#f59e0b" },
];

function drawRois() {
  if (!roiCtx) return;
  roiCtx.clearRect(0, 0, roiCanvas.width, roiCanvas.height);
  for (const r of defaultRois) {
    const px = r.x * roiCanvas.width;
    const py = r.y * roiCanvas.height;
    const pw = r.w * roiCanvas.width;
    const ph = r.h * roiCanvas.height;
    roiCtx.strokeStyle = r.color;
    roiCtx.lineWidth = 2;
    roiCtx.strokeRect(px, py, pw, ph);
    roiCtx.fillStyle = r.color;
    roiCtx.font = "11px JetBrains Mono, monospace";
    roiCtx.fillText(r.label, px + 4, py + 13);
  }
}
drawRois();

function updateQueueMeter() {
  byId("queue-meter").textContent = `Cola: ${queue.length}/${queue.capacity} | Drop: ${queue.dropped}`;
}

byId<HTMLInputElement>("fps-range").addEventListener("input", (e) => {
  byId("fps-val").textContent = Number((e.target as HTMLInputElement).value).toFixed(1);
});
byId<HTMLInputElement>("dhash-range").addEventListener("input", (e) => {
  byId("dhash-val").textContent = (e.target as HTMLInputElement).value;
});

byId("btn-calibrate").addEventListener("click", () => {
  fsm.transition(fsm.current === "CALIBRATING" ? "IDLE" : "CALIBRATING");
  drawRois();
  write("live-output", { status: fsm.current, rois: defaultRois });
});

byId("btn-capture").addEventListener("click", async () => {
  fsm.transition("CAPTURING");
  const sampleHex = Array.from({ length: 81 }, (_, i) => ((i * 7) % 256).toString(16).padStart(2, "0")).join("");
  queue.push({ id: String(Date.now()), sampleHex, capturedAtMs: Date.now() });
  updateQueueMeter();
  const job = queue.pop();
  updateQueueMeter();
  if (!job) return;
  fsm.transition("ANALYZING");
  try {
    const threshold = Number(byId<HTMLInputElement>("dhash-range").value);
    const res = (await api.analyzeFrame(job.sampleHex, threshold, lastDhash)) as { dhash_hex?: string };
    lastDhash = res.dhash_hex;
    write("live-output", res);
    fsm.transition("IDLE");
  } catch (err) {
    fsm.transition("DEGRADED_OFFLINE");
    write("live-output", { fallback: "local_offline", error: String(err) });
  }
});

byId("btn-create-session").addEventListener("click", async () => {
  try {
    const res = await api.createSession(
      byId<HTMLInputElement>("session-label").value,
      Number(byId<HTMLInputElement>("session-bankroll").value),
    );
    write("sessions-output", res);
  } catch (err) {
    write("sessions-output", String(err));
  }
});

byId("btn-load-sessions").addEventListener("click", async () => {
  try {
    write("sessions-output", await api.listSessions());
  } catch (err) {
    write("sessions-output", String(err));
  }
});

byId("btn-export-csv").addEventListener("click", async () => {
  try {
    const sessions = (await api.listSessions()) as { sessions?: Array<{ id: string }> };
    const id = sessions.sessions?.[0]?.id;
    if (!id) {
      write("sessions-output", "No hay sesiones para exportar.");
      return;
    }
    const base = byId<HTMLInputElement>("vault-base-url").value.replace(/\/+$/, "");
    const resp = await fetch(`${base}/api/v1/export/csv?session_id=${encodeURIComponent(id)}`);
    write("sessions-output", await resp.text());
  } catch (err) {
    write("sessions-output", String(err));
  }
});

byId("btn-calc-odds").addEventListener("click", async () => {
  try {
    const res = await api.getOdds(
      byId<HTMLSelectElement>("risk-board").value,
      Number(byId<HTMLInputElement>("risk-bad").value),
      Number(byId<HTMLInputElement>("risk-step").value),
      Number(byId<HTMLInputElement>("risk-bankroll").value),
    );
    write("risk-output", res);
  } catch (err) {
    write("risk-output", String(err));
  }
});

byId("btn-create-contract").addEventListener("click", async () => {
  try {
    write(
      "contracts-output",
      await api.createContract(
        byId<HTMLInputElement>("contract-version").value,
        byId<HTMLInputElement>("contract-rule-desc").value,
      ),
    );
  } catch (err) {
    write("contracts-output", String(err));
  }
});

byId("btn-list-contracts").addEventListener("click", async () => {
  try {
    write("contracts-output", await api.listContracts());
  } catch (err) {
    write("contracts-output", String(err));
  }
});

byId("btn-test-gemini").addEventListener("click", async () => {
  api.setBaseUrl(byId<HTMLInputElement>("vault-base-url").value);
  try {
    const keyInput = byId<HTMLInputElement>("vault-gemini-key");
    const res = await api.testGemini(byId<HTMLInputElement>("vault-model").value, keyInput.value);
    write("vault-output", res);
  } catch (err) {
    fsm.transition("DEGRADED_OFFLINE");
    write("vault-output", { error: String(err), fallback: "local_rust" });
  }
});

byId("btn-health").addEventListener("click", async () => {
  api.setBaseUrl(byId<HTMLInputElement>("vault-base-url").value);
  try {
    write("vault-output", await api.health());
  } catch (err) {
    write("vault-output", String(err));
  }
});
