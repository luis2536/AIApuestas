export class TelemetryApiClient {
  constructor(private baseUrl: string) {}

  public setBaseUrl(url: string): void {
    this.baseUrl = url.replace(/\/+$/, "");
  }

  private async request<T>(path: string, init?: RequestInit): Promise<T> {
    const resp = await fetch(`${this.baseUrl}${path}`, {
      ...init,
      headers: {
        "Content-Type": "application/json",
        ...(init?.headers ?? {}),
      },
    });
    const text = await resp.text();
    if (!resp.ok) {
      throw new Error(`HTTP ${resp.status}: ${text}`);
    }
    return text ? (JSON.parse(text) as T) : ({} as T);
  }

  public health(): Promise<unknown> {
    return this.request("/health");
  }

  public listSessions(): Promise<unknown> {
    return this.request("/api/v1/sessions");
  }

  public createSession(label: string, initialBankroll: number): Promise<unknown> {
    return this.request("/api/v1/sessions", {
      method: "POST",
      body: JSON.stringify({
        label,
        initial_bankroll: initialBankroll,
        stop_loss_ves: initialBankroll * 0.2,
        take_profit_ves: initialBankroll * 0.3,
        max_exposure_pct: 0.02,
        kelly_fraction: 0.25,
      }),
    });
  }

  public getOdds(boardSize: string, badPortals: number, step: number, bankroll: number): Promise<unknown> {
    const params = new URLSearchParams({
      board_size: boardSize,
      bad_portals: String(badPortals),
      step: String(step),
      bankroll: String(bankroll),
    });
    return this.request(`/api/v1/odds?${params.toString()}`);
  }

  public analyzeFrame(sampleHex: string, threshold: number, prevDhash?: string): Promise<unknown> {
    return this.request("/api/v1/frames/analyze", {
      method: "POST",
      body: JSON.stringify({
        sample_bytes_hex: sampleHex,
        dhash_threshold: threshold,
        previous_dhash_hex: prevDhash ?? null,
      }),
    });
  }

  public listContracts(): Promise<unknown> {
    return this.request("/api/v1/secolai-johnson/contracts");
  }

  public createContract(version: string, ruleDesc: string): Promise<unknown> {
    return this.request("/api/v1/secolai-johnson/contracts", {
      method: "POST",
      body: JSON.stringify({
        version,
        rules: [
          {
            rule_id: "roi-ocr-audit",
            description: ruleDesc,
            max_ocr_error_threshold: 0.05,
            skip_duplicate_hamming: 6,
            enabled: true,
          },
        ],
        risk_bounds: {
          rtp_declared: 0.99,
          stop_loss_ves: 200,
          take_profit_ves: 300,
          max_exposure_pct: 0.02,
          kelly_fraction: 0.25,
        },
      }),
    });
  }

  public testGemini(model: string, apiKey?: string): Promise<unknown> {
    return this.request("/api/v1/connectors/gemini/test", {
      method: "POST",
      body: JSON.stringify({
        model,
        api_key: apiKey?.trim() ? apiKey.trim() : null,
      }),
    });
  }

  public academyModules(): Promise<unknown> {
    return this.request("/api/v1/academy/modules");
  }

  public listDeliveries(): Promise<unknown> {
    return this.request("/api/v1/connectors/deliveries");
  }

  public runMonteCarlo(boardSize: string, badPortals: number, step: number, bankroll: number): Promise<unknown> {
    return this.request("/api/v1/simulation/monte-carlo", {
      method: "POST",
      body: JSON.stringify({
        initial_bankroll: bankroll,
        stake_ves: Math.max(1, bankroll * 0.02),
        board_size: boardSize,
        bad_portals: badPortals,
        step,
        rounds_per_trial: 80,
        trials: 120,
        stop_loss_ves: bankroll * 0.2,
        take_profit_ves: bankroll * 0.3,
        seed: 42,
      }),
    });
  }

  public exportJson(sessionId: string): Promise<unknown> {
    return this.request(`/api/v1/export/json?session_id=${encodeURIComponent(sessionId)}`);
  }
}
