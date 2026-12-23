export type TelemetryState =
  | "IDLE"
  | "CALIBRATING"
  | "CAPTURING"
  | "ANALYZING"
  | "DEGRADED_OFFLINE"
  | "LOCKED_STOP_LOSS";

export interface FrameJob {
  id: string;
  sampleHex: string;
  capturedAtMs: number;
}

export class TelemetryStateMachine {
  private state: TelemetryState = "IDLE";
  private readonly listeners = new Set<(next: TelemetryState) => void>();

  public get current(): TelemetryState {
    return this.state;
  }

  public transition(next: TelemetryState): void {
    if (this.state === "LOCKED_STOP_LOSS" && next !== "IDLE") {
      return;
    }
    this.state = next;
    for (const listener of this.listeners) {
      listener(next);
    }
  }

  public subscribe(listener: (next: TelemetryState) => void): () => void {
    this.listeners.add(listener);
    listener(this.state);
    return () => this.listeners.delete(listener);
  }
}

export class DropOldestFrameQueue {
  private readonly buffer: FrameJob[] = [];
  public dropped = 0;

  constructor(public readonly capacity: number = 8) {}

  public push(job: FrameJob): boolean {
    let wasDropped = false;
    if (this.buffer.length >= this.capacity) {
      this.buffer.shift();
      this.dropped += 1;
      wasDropped = true;
    }
    this.buffer.push(job);
    return wasDropped;
  }

  public pop(): FrameJob | undefined {
    return this.buffer.shift();
  }

  public get length(): number {
    return this.buffer.length;
  }
}
