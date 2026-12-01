import { homedir } from "node:os";
import { join, resolve } from "node:path";

// Shapat relays (same as src/Simplex/Chat/Operators/Presets.hs).
const SHAPAT_SMP =
  "smp://6_z0AN7yeIfoZtFI1mCwiVYPOwHHcmpbTw9SdFrjrKc=@smp1.shapat.app,148.251.84.251:5223 " +
  "smp://1xRX9ZAtiZcXBMrhXijZDtiYiZYNLVjBkyBHhe3KGwQ=@smp2.shapat.app:5223";
const SHAPAT_XFTP = "xftp://U885yAKYAIRH12GRRKM1oH4Zu7ruvEAY6GAaYaZ0R5s=@148.251.84.251:5443";

const env = process.env;
const dir = resolve(env.BRIDGE_DIR || join(homedir(), "shapat-bridge-runtime"));

export const config = {
  dir,
  dbFile: join(dir, "bridge.db"),
  filesDir: join(dir, "files"),
  tmpDir: join(dir, "tmp"),
  coreDbPrefix: join(dir, "core", "bridge"),
  signalDir: join(dir, "signal"),
  simplexBin: env.SIMPLEX_BIN || join(dir, "bin", "simplex-chat"),
  // Command used to start signal-cli in JSON-RPC mode (stdin/stdout). Tests replace it with a mock.
  signalCmd: env.SIGNAL_CMD
    ? env.SIGNAL_CMD.split(" ")
    : [env.SIGNAL_BIN || join(dir, "bin", "signal-cli"), "--config", join(dir, "signal"), "jsonRpc", "--receive-mode", "manual"],
  corePort: Number(env.CORE_PORT || 5225),
  // Set SPAWN_CORE=0 to use a simplex-chat CLI that is already running on CORE_PORT.
  spawnCore: env.SPAWN_CORE !== "0",
  smpServers: env.SMP_SERVERS || SHAPAT_SMP,
  xftpServers: env.XFTP_SERVERS || SHAPAT_XFTP,
  botName: env.BOT_NAME || "Signal most",
  signalDeviceName: env.SIGNAL_DEVICE_NAME || "Shapat most",
  // Messages are deleted from the bridge's own chat database after this many seconds.
  chatItemTTL: Number(env.CHAT_ITEM_TTL || 300), // seconds; the core deletes expired items on its own schedule
  // after this time a new /povezi is allowed (signal-cli itself gives up after ~120 s)
  linkTimeoutMs: Number(env.LINK_TIMEOUT_MS || 3 * 60 * 1000),
  debug: env.BRIDGE_DEBUG === "1",
};
