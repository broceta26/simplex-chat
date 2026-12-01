// Fake signal-cli for tests: speaks the same JSON-RPC (stdin/stdout) subset the bridge uses.
// - incoming Signal messages are injected by appending {account, envelope} lines to $MOCK_DIR/inject.jsonl
// - everything the bridge "sends to Signal" is appended to $MOCK_DIR/sent.jsonl (with attachment sizes)
import { appendFileSync, existsSync, readFileSync, statSync, writeFileSync } from "node:fs";
import { createHash } from "node:crypto";
import { join } from "node:path";
import { createInterface } from "node:readline";

const dir = process.env.MOCK_DIR!;
const injectFile = join(dir, "inject.jsonl");
const sentFile = join(dir, "sent.jsonl");
const LINKED = { number: "+381600000001", aci: "00000000-0000-4000-8000-000000000001" };
let accounts: any[] = [];
let subscribed = false;
let injected = 0;
if (!existsSync(injectFile)) writeFileSync(injectFile, "");

const out = (o: any) => process.stdout.write(JSON.stringify(o) + "\n");

createInterface({ input: process.stdin }).on("line", async (l) => {
  const req = JSON.parse(l);
  const ok = (result: any) => out({ jsonrpc: "2.0", id: req.id, result });
  const p = req.params || {};
  switch (req.method) {
    case "listAccounts":
      return ok(accounts);
    case "subscribeReceive":
      subscribed = true;
      return ok(0);
    case "startLink":
      return ok({ deviceLinkUri: "sgnl://linkdevice?uuid=TESTTESTTESTTESTTESTTE%3D%3D&pub_key=BTESTKEY&capabilities=nopni,nopni2" });
    case "finishLink":
      await new Promise((r) => setTimeout(r, Number(process.env.MOCK_LINK_DELAY || 3000)));
      accounts.push(LINKED);
      return ok(LINKED);
    case "send": {
      const atts = (p.attachments || []).map((a: string) =>
        existsSync(a) ? { path: a, size: statSync(a).size, sha: createHash("sha256").update(readFileSync(a)).digest("hex") } : { path: a, missing: true },
      );
      appendFileSync(sentFile, JSON.stringify({ account: p.account, recipient: p.recipient, message: p.message, attachments: atts }) + "\n");
      return ok({ timestamp: Date.now() });
    }
    case "listContacts":
      return ok([]);
    case "unregister":
    case "deleteLocalAccountData":
      accounts = accounts.filter((a) => a.number !== p.account && a.aci !== p.account);
      return ok({});
    case "sendSyncRequest":
      return ok({});
    default:
      return out({ jsonrpc: "2.0", id: req.id, error: { code: -32601, message: "Method not implemented" } });
  }
});

setInterval(() => {
  if (!subscribed) return;
  const lines = readFileSync(injectFile, "utf8").split("\n").filter(Boolean);
  for (; injected < lines.length; injected++) {
    const r = JSON.parse(lines[injected]);
    out({ jsonrpc: "2.0", method: "receive", params: { subscription: 0, result: r } });
  }
}, 300);
