// Shapat <-> Signal bridge. Starts the simplex-chat CLI (WebSocket API on 127.0.0.1) and
// signal-cli (JSON-RPC over stdin/stdout) as child processes and connects them.
import { spawn, type ChildProcess } from "node:child_process";
import { chmodSync, mkdirSync } from "node:fs";
import { dirname } from "node:path";
import { createInterface } from "node:readline";
import { Bridge } from "./bridge.ts";
import { config } from "./config.ts";
import { Store } from "./db.ts";
import { SignalRpc } from "./signal.ts";
import { SimplexClient } from "./simplex.ts";

process.umask(0o077);
mkdirSync(config.dir, { recursive: true, mode: 0o700 });
chmodSync(config.dir, 0o700);
for (const d of [config.filesDir, config.tmpDir, config.signalDir, dirname(config.coreDbPrefix)]) mkdirSync(d, { recursive: true, mode: 0o700 });

let core: ChildProcess | null = null;
let signal: SignalRpc | null = null;
let stopping = false;

function stop(code = 0) {
  if (stopping) return;
  stopping = true;
  signal?.stop();
  core?.kill("SIGTERM");
  setTimeout(() => process.exit(process.exitCode || code), 1500);
}
process.on("SIGINT", () => stop(0));
process.on("SIGTERM", () => stop(0));

if (config.spawnCore) {
  const args = [
    "-d", config.coreDbPrefix,
    "-p", String(config.corePort),
    "-s", config.smpServers,
    "--xftp-server", config.xftpServers,
    "--files-folder", config.filesDir,
    "--temp-folder", config.tmpDir,
    "--create-bot-display-name", config.botName,
    "-y",
  ];
  core = spawn(config.simplexBin, args, { stdio: ["ignore", "pipe", "pipe"] });
  // The CLI prints a line per event in terminal format, which can include message text.
  // Only show error-looking lines, never full output.
  for (const s of [core.stdout!, core.stderr!]) {
    createInterface({ input: s }).on("line", (l) => {
      if (/error|exception|fatal/i.test(l) && !/^\d\d:\d\d/.test(l)) console.error("[simplex-chat]", l.slice(0, 200));
    });
  }
  core.on("exit", (c) => {
    console.error(`simplex-chat je izašao (kod ${c})`);
    stop(1);
  });
}

const chat = new SimplexClient(`ws://127.0.0.1:${config.corePort}`);
await chat.connect(60);

const store = new Store(config.dbFile);
let bridge: Bridge;
signal = new SignalRpc(config.signalCmd, (account, env) => bridge?.onSignal(account, env));
signal.onExit = (c) => {
  console.error(`signal-cli je izašao (kod ${c})`);
  stop(1);
};
signal.start();
bridge = new Bridge(chat, signal, store);
try {
  await bridge.init();
} catch (e) {
  console.error("Pokretanje nije uspelo:", (e as Error).message);
  stop(1);
}
