// End-to-end test over the real Shapat relays, with signal-cli replaced by test/mock-signal.ts.
// A second simplex-chat CLI plays the friend who uses the Shapat app.
//
//   SIMPLEX_BIN=/path/to/simplex-chat node --disable-warning=ExperimentalWarning test/e2e.ts
//
// Uses ports 5235 (bridge core) and 5236 (friend) on 127.0.0.1 and a fresh folder under $TEST_DIR.
import { spawn, type ChildProcess } from "node:child_process";
import { createHash } from "node:crypto";
import { appendFileSync, existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { homedir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import QRCode from "qrcode";
import { SimplexClient, quoteName, type ChatEvent } from "../src/simplex.ts";

const app = dirname(dirname(fileURLToPath(import.meta.url)));
const base = process.env.TEST_DIR || join(homedir(), "shapat-bridge-runtime", "test-e2e");
const simplexBin = process.env.SIMPLEX_BIN || join(homedir(), "shapat-bridge-runtime", "bin", "simplex-chat");
const SMP =
  "smp://6_z0AN7yeIfoZtFI1mCwiVYPOwHHcmpbTw9SdFrjrKc=@smp1.shapat.app,148.251.84.251:5223 smp://1xRX9ZAtiZcXBMrhXijZDtiYiZYNLVjBkyBHhe3KGwQ=@smp2.shapat.app:5223";
const XFTP = "xftp://U885yAKYAIRH12GRRKM1oH4Zu7ruvEAY6GAaYaZ0R5s=@148.251.84.251:5443";

rmSync(base, { recursive: true, force: true });
const bridgeDir = join(base, "bridge"), friendDir = join(base, "friend"), mockDir = join(base, "mock");
for (const d of [bridgeDir, join(friendDir, "files"), mockDir, join(bridgeDir, "signal", "attachments")]) mkdirSync(d, { recursive: true, mode: 0o700 });

const procs: ChildProcess[] = [];
let failed = 0, passed = 0;
function check(name: string, cond: boolean, extra = "") {
  if (cond) passed++;
  else failed++;
  console.log(`${cond ? "OK  " : "FAIL"} ${name}${extra && !cond ? " — " + extra : ""}`);
}
function cleanup(code: number) {
  for (const p of procs) p.kill("SIGTERM");
  setTimeout(() => process.exit(code), 1000);
}
process.on("unhandledRejection", (e) => {
  console.error("FAIL (izuzetak):", (e as Error).message);
  cleanup(1);
});

// friend CLI
procs.push(
  spawn(simplexBin, ["-d", join(friendDir, "friend"), "-p", "5236", "-s", SMP, "--xftp-server", XFTP, "--files-folder", join(friendDir, "files"), "--temp-folder", friendDir, "-y", "--create-bot-display-name", "Nikola"], { stdio: "ignore" }),
);
// bridge with mocked signal-cli
const bridge = spawn(process.execPath, ["--disable-warning=ExperimentalWarning", join(app, "src", "main.ts")], {
  env: { ...process.env, BRIDGE_DIR: bridgeDir, CORE_PORT: "5235", SIMPLEX_BIN: simplexBin, MOCK_DIR: mockDir, SIGNAL_CMD: `${process.execPath} --disable-warning=ExperimentalWarning ${join(app, "test", "mock-signal.ts")}` },
  stdio: ["ignore", "pipe", "pipe"],
});
procs.push(bridge);
const bridgeLog: string[] = [];
bridge.stdout!.on("data", (d) => bridgeLog.push(String(d)));
bridge.stderr!.on("data", (d) => bridgeLog.push(String(d)));

const friend = new SimplexClient("ws://127.0.0.1:5236");
await friend.connect(60);
const events: ChatEvent[] = [];
const waiters: { pred: (e: ChatEvent) => any; resolve: (v: any) => void }[] = [];
friend.onEvent((e) => {
  for (const w of [...waiters]) {
    const v = w.pred(e);
    if (v) {
      waiters.splice(waiters.indexOf(w), 1);
      w.resolve(v);
      return;
    }
  }
  events.push(e);
});
function waitFor<T>(what: string, pred: (e: ChatEvent) => T | undefined | null | false, ms = 60000): Promise<T> {
  for (const e of events) {
    const v = pred(e);
    if (v) {
      events.splice(events.indexOf(e), 1);
      return Promise.resolve(v as T);
    }
  }
  return new Promise((resolve, reject) => {
    const t = setTimeout(() => reject(new Error(`čekanje isteklo: ${what}`)), ms);
    waiters.push({ pred, resolve: (v) => (clearTimeout(t), resolve(v)) });
  });
}
const rcvText = (fromName: string, pred: (t: string) => boolean) => (e: ChatEvent) =>
  e.type === "newChatItems" &&
  e.chatItems.find((c: any) => c.chatItem.chatDir.type === "directRcv" && c.chatInfo.contact?.localDisplayName?.startsWith(fromName) && c.chatItem.content.msgContent && pred(c.chatItem.content.msgContent.text || ""));
const rcvImage = (fromName: string) => (e: ChatEvent) =>
  e.type === "newChatItems" &&
  e.chatItems.find((c: any) => c.chatItem.chatDir.type === "directRcv" && c.chatInfo.contact?.localDisplayName?.startsWith(fromName) && c.chatItem.content.msgContent?.type === "image");
const linkIn = (t: string) => (t.match(/(https:\/\/\S+|simplex:\/\S+)/) || [])[1];
const sha = (f: string) => createHash("sha256").update(readFileSync(f)).digest("hex");
const sentLines = () => (existsSync(join(mockDir, "sent.jsonl")) ? readFileSync(join(mockDir, "sent.jsonl"), "utf8").split("\n").filter(Boolean).map((l) => JSON.parse(l)) : []);
async function waitSent(n: number, ms = 30000) {
  const t0 = Date.now();
  while (Date.now() - t0 < ms) {
    const s = sentLines();
    if (s.length >= n) return s[n - 1];
    await new Promise((r) => setTimeout(r, 300));
  }
  throw new Error("čekanje isteklo: slanje na Signal");
}
let tsN = 1700000000000;
function inject(envelope: any) {
  appendFileSync(join(mockDir, "inject.jsonl"), JSON.stringify({ account: "+381600000001", envelope: { timestamp: ++tsN, ...envelope } }) + "\n");
}
async function receiveFile(item: any): Promise<string> {
  const fileId = item.chatItem.file.fileId;
  await friend.cmd(`/freceive ${fileId} approved_relays=on encrypt=off`);
  const done: any = await waitFor("prijem fajla", (e) => e.type === "rcvFileComplete" && e.chatItem.chatItem.file.fileId === fileId && e.chatItem, 90000);
  const fp = done.chatItem.file.fileSource.filePath;
  return fp.startsWith("/") ? fp : join(friendDir, "files", fp);
}

try {
  // 1. admin invitation printed by the bridge
  const inviteFile = join(bridgeDir, "admin-invite.txt");
  for (let i = 0; i < 120 && !existsSync(inviteFile); i++) await new Promise((r) => setTimeout(r, 500));
  check("most štampa pozivnicu za administratora", existsSync(inviteFile));
  const adminLink = readFileSync(inviteFile, "utf8").trim();
  const fu = await friend.activeUser();
  const c = await friend.cmd(`/connect ${adminLink}`);
  check("prijatelj otvara pozivnicu", c.type === "sentConfirmation" || c.type === "sentInvitation", c.type);
  const welcome: any = await waitFor("dobrodošlica", rcvText("Signal most", (t) => t.includes("/povezi")));
  check("bot šalje dobrodošlicu", !!welcome);
  const botContactId = welcome.chatInfo.contact.contactId;
  check("bot profil je označen kao bot", welcome.chatInfo.contact.profile.peerType === "bot");

  // 2. /povezi -> QR image + sgnl:// link, then (mock) linking finishes
  await friend.sendText(fu.userId, botContactId, "/povezi");
  await waitFor("uputstvo", rcvText("Signal most", (t) => t.includes("Povezani uređaji")));
  const img: any = await waitFor("QR slika", rcvImage("Signal most"), 60000);
  check("bot šalje QR sliku sa pregledom", !!img && img.chatItem.content.msgContent.image.startsWith("data:image"));
  const qrPath = await receiveFile(img);
  const png = readFileSync(qrPath);
  check("QR slika je PNG i stigla je ceo fajl", png.subarray(1, 4).toString() === "PNG" && png.length > 1000, String(png.length));
  const uriMsg: any = await waitFor("sgnl link", rcvText("Signal most", (t) => t.includes("sgnl://linkdevice")));
  const uri = uriMsg.chatItem.content.msgContent.text.match(/sgnl:\/\/\S+/)[0];
  const expected = join(base, "expected-qr.png");
  await QRCode.toFile(expected, uri, { width: 720, margin: 3, errorCorrectionLevel: "M" });
  check("QR slika kodira isti sgnl:// link", sha(expected) === sha(qrPath));
  await waitFor("povezano", rcvText("Signal most", (t) => t.includes("Signal je povezan")), 30000);
  check("most javlja da je Signal povezan", true);

  // 3. incoming Signal message from a new contact -> invitation -> separate chat
  inject({ source: "+381641112233", sourceNumber: "+381641112233", sourceUuid: "11111111-1111-4111-8111-111111111111", sourceName: "Marko Marković", sourceDevice: 1, dataMessage: { message: "Zdravo iz Signala!", attachments: [] } });
  const invMsg: any = await waitFor("pozivnica za Marka", rcvText("Signal most", (t) => t.includes("Marko Marković") && !!linkIn(t)));
  check("bot šalje pozivnicu za novi Signal kontakt", !!invMsg);
  inject({ sourceNumber: "+381641112233", sourceUuid: "11111111-1111-4111-8111-111111111111", sourceName: "Marko Marković", dataMessage: { message: "Druga poruka dok čekam", attachments: [] } });
  await new Promise((r) => setTimeout(r, 2000));
  await friend.cmd(`/connect ${linkIn(invMsg.chatItem.content.msgContent.text)}`);
  const m1: any = await waitFor("prva poruka od Marka", rcvText("Marko Marković", (t) => t === "Zdravo iz Signala!"), 90000);
  check("poruka sa Signala stiže u poseban razgovor „Marko Marković · Signal”", m1.chatInfo.contact.localDisplayName.includes("Signal"), m1.chatInfo.contact.localDisplayName);
  await waitFor("druga poruka", rcvText("Marko Marković", (t) => t === "Druga poruka dok čekam"));
  check("poruke koje su čekale stižu redom", true);
  const markoId = m1.chatInfo.contact.contactId;
  const markoName = m1.chatInfo.contact.localDisplayName;
  check("bez druge pozivnice za istog kontakta", !events.some((e) => rcvText("Signal most", (t) => t.includes("Marko") && !!linkIn(t))(e)));

  // 4. reply from Shapat -> Signal
  await friend.sendText(fu.userId, markoId, "Ćao Marko, pišem iz Shapat-a");
  const s1 = await waitSent(1);
  check("odgovor ide na Signal sa naloga prijatelja, ka Marku", s1.account === "+381600000001" && s1.recipient[0] === "11111111-1111-4111-8111-111111111111" && s1.message === "Ćao Marko, pišem iz Shapat-a", JSON.stringify(s1));

  // 5. image Signal -> Shapat
  const attId = "AttTest123";
  const srcImg = join(base, "slika.png");
  await QRCode.toFile(srcImg, "test slika", { width: 300 });
  writeFileSync(join(bridgeDir, "signal", "attachments", attId), readFileSync(srcImg));
  inject({ sourceNumber: "+381641112233", sourceUuid: "11111111-1111-4111-8111-111111111111", sourceName: "Marko Marković", dataMessage: { message: "Evo slike", attachments: [{ contentType: "image/png", filename: "slika.png", id: attId, size: 1 }] } });
  await waitFor("tekst uz sliku", rcvText("Marko Marković", (t) => t === "Evo slike"));
  const mimg: any = await waitFor("slika od Marka", rcvImage("Marko Marković"), 60000);
  const gotImg = await receiveFile(mimg);
  check("slika sa Signala stiže u Shapat (isti bajtovi)", sha(gotImg) === sha(srcImg));
  check("most briše prilog iz signal-cli foldera", !existsSync(join(bridgeDir, "signal", "attachments", attId)));

  // 6. image Shapat -> Signal
  await friend.cmd(`/img @${quoteName(markoName)} ${srcImg}`);
  const s2 = await waitSent(2, 90000);
  check("slika iz Shapat-a ide na Signal kao prilog", s2.attachments?.[0]?.sha === sha(srcImg), JSON.stringify(s2));
  await new Promise((r) => setTimeout(r, 1000));
  check("most briše primljenu sliku posle slanja", !existsSync(s2.attachments[0].path));

  // 7. quote and sync (sent from own phone)
  inject({ sourceNumber: "+381641112233", sourceUuid: "11111111-1111-4111-8111-111111111111", sourceName: "Marko Marković", dataMessage: { message: "Slažem se", quote: { id: 1, authorUuid: "00000000-0000-4000-8000-000000000001", text: "Vidimo se sutra?" }, attachments: [] } });
  await waitFor("citat", rcvText("Marko Marković", (t) => t.startsWith("↪ ti: „Vidimo se sutra?”") && t.endsWith("Slažem se")));
  check("citat sa Signala se prikazuje kao tekst", true);
  inject({ source: "+381600000001", sourceUuid: "00000000-0000-4000-8000-000000000001", syncMessage: { sentMessage: { destinationNumber: "+381641112233", destinationUuid: "11111111-1111-4111-8111-111111111111", message: "Ovo sam poslao sa telefona", attachments: [] } } });
  await waitFor("sync", rcvText("Marko Marković", (t) => t.startsWith("📱 Ti (sa telefona):") && t.includes("Ovo sam poslao sa telefona")));
  check("poruka poslata sa telefona se vidi u razgovoru, označena", true);
  inject({ sourceNumber: "+381641112233", sourceUuid: "11111111-1111-4111-8111-111111111111", dataMessage: { message: "poruka u grupi", groupInfo: { groupId: "abc" }, attachments: [] } });

  // 8. /status, /pozovi, /odvezi
  await friend.sendText(fu.userId, botContactId, "/status");
  await waitFor("status", rcvText("Signal most", (t) => t.includes("+381600000001") && t.includes("Razgovora preko mosta: 1")));
  check("/status", true);
  check("poruka iz Signal grupe je ignorisana", !events.some((e) => rcvText("", (t) => t.includes("poruka u grupi"))(e)));
  await friend.sendText(fu.userId, botContactId, "/pozovi Ana");
  const invAna: any = await waitFor("pozivnica Ana", rcvText("Signal most", (t) => t.startsWith("Pozivnica za Ana")));
  check("/pozovi pravi pozivnicu", !!linkIn(invAna.chatItem.content.msgContent.text));
  await friend.sendText(fu.userId, botContactId, "/odvezi");
  await waitFor("odvezano", rcvText("Signal most", (t) => t.startsWith("Veza sa Signal-om je prekinuta")));
  check("/odvezi", true);
  const db = JSON.stringify(readFileSync(join(bridgeDir, "bridge.db")).toString("latin1"));
  check("baza mosta ne sadrži tekst poruka", !db.includes("Zdravo iz Signala") && !db.includes("Ćao Marko"));
  const logs = bridgeLog.join("");
  check("log mosta ne sadrži tekst poruka", !logs.includes("Zdravo iz Signala") && !logs.includes("pišem iz Shapat-a"), logs.slice(-500));
} catch (e) {
  check("tok testa", false, (e as Error).message);
  console.log("--- log mosta ---\n" + bridgeLog.join("").slice(-3000));
}
console.log(`\n${passed} prošlo, ${failed} palo`);
cleanup(failed ? 1 : 0);
