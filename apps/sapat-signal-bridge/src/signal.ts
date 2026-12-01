// signal-cli in JSON-RPC mode (stdin/stdout, multi-account).
// Started with --receive-mode manual: messages are fetched from Signal only while we are
// subscribed, so nothing is acknowledged (and lost) while the bridge is down.
import { spawn, type ChildProcess } from "node:child_process";
import { createInterface } from "node:readline";

type Pending = { resolve: (r: any) => void; reject: (e: Error) => void; timer: NodeJS.Timeout };

export class SignalRpc {
  private proc!: ChildProcess;
  private nextId = 1;
  private pending = new Map<string, Pending>();
  private onReceive: (account: string, envelope: any) => void;
  private cmd: string[];
  onExit: (code: number | null) => void = () => {};

  constructor(cmd: string[], onReceive: (account: string, envelope: any) => void) {
    this.cmd = cmd;
    this.onReceive = onReceive;
  }

  start() {
    const [bin, ...args] = this.cmd;
    this.proc = spawn(bin, args, { stdio: ["pipe", "pipe", "pipe"] });
    createInterface({ input: this.proc.stdout! }).on("line", (l) => this.line(l));
    // signal-cli logs (WARN/ERROR) do not contain message bodies; pass them through.
    createInterface({ input: this.proc.stderr! }).on("line", (l) => {
      if (!/^INFO /.test(l)) console.error("[signal-cli]", l.slice(0, 300));
    });
    this.proc.on("exit", (code) => {
      for (const p of this.pending.values()) p.reject(new Error("signal-cli je izašao"));
      this.pending.clear();
      this.onExit(code);
    });
  }

  stop() {
    this.proc?.kill("SIGTERM");
  }

  private line(l: string) {
    let msg: any;
    try {
      msg = JSON.parse(l);
    } catch {
      return;
    }
    if (msg.id !== undefined && msg.id !== null && this.pending.has(String(msg.id))) {
      const p = this.pending.get(String(msg.id))!;
      this.pending.delete(String(msg.id));
      clearTimeout(p.timer);
      if (msg.error) p.reject(new SignalError(msg.error));
      else p.resolve(msg.result);
    } else if (msg.method === "receive") {
      // manual mode: {subscription, result: {envelope, account}}; on-start mode: {envelope, account}
      const r = msg.params?.result ?? msg.params;
      if (r?.envelope) this.onReceive(r.account, r.envelope);
    }
  }

  request(method: string, params?: any, timeoutMs = 60000): Promise<any> {
    const id = String(this.nextId++);
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pending.delete(id);
        reject(new Error(`signal-cli: istek vremena za ${method}`));
      }, timeoutMs);
      this.pending.set(id, { resolve, reject, timer });
      this.proc.stdin!.write(JSON.stringify({ jsonrpc: "2.0", id, method, ...(params ? { params } : {}) }) + "\n");
    });
  }

  subscribe() {
    return this.request("subscribeReceive");
  }
  listAccounts(): Promise<{ number: string | null; aci?: string }[]> {
    return this.request("listAccounts");
  }
  startLink(): Promise<{ deviceLinkUri: string }> {
    return this.request("startLink");
  }
  finishLink(deviceLinkUri: string, deviceName: string, timeoutMs: number): Promise<{ number: string | null; aci?: string }> {
    return this.request("finishLink", { deviceLinkUri, deviceName }, timeoutMs);
  }
  send(account: string, recipient: string, message: string, attachments: string[] = []): Promise<{ timestamp: number }> {
    const params: any = { account, recipient: [recipient], message };
    if (attachments.length) params.attachments = attachments;
    return this.request("send", params, 120000);
  }
  sendSyncRequest(account: string) {
    return this.request("sendSyncRequest", { account });
  }
  async unlinkLocal(account: string) {
    // A linked device cannot remove itself from the account; stop receiving and delete local data.
    try {
      await this.request("unregister", { account });
    } catch (e) {
      console.error("signal-cli unregister:", (e as Error).message);
    }
    await this.request("deleteLocalAccountData", { account, ignoreRegistered: true });
  }
}

export class SignalError extends Error {
  code: number;
  constructor(err: any) {
    super(`signal-cli greška ${err?.code}: ${String(err?.message || "").slice(0, 200)}`);
    this.code = err?.code;
  }
}
