import { copyFileSync, existsSync, mkdirSync, readFileSync, renameSync, unlinkSync, writeFileSync } from "node:fs";
import { basename, extname, isAbsolute, join } from "node:path";
import QRCode from "qrcode";
import { config } from "./config.ts";
import { Store, type BridgeRow, type Friend } from "./db.ts";
import { SignalRpc } from "./signal.ts";
import { ChatError, SimplexClient, type ChatEvent } from "./simplex.ts";
import { T } from "./texts.ts";

const BOT_COMMANDS = [
  { type: "command", keyword: "povezi", label: "Poveži Signal" },
  { type: "command", keyword: "status", label: "Stanje veze" },
  { type: "command", keyword: "odvezi", label: "Prekini vezu sa Signal-om" },
];

const IMAGE_EXT = new Set([".jpg", ".jpeg", ".png", ".gif"]);
const MIME_EXT: Record<string, string> = {
  "image/jpeg": ".jpg",
  "image/png": ".png",
  "image/gif": ".gif",
  "image/webp": ".webp",
  "video/mp4": ".mp4",
  "audio/aac": ".aac",
  "audio/mpeg": ".mp3",
  "audio/ogg": ".ogg",
  "application/pdf": ".pdf",
};
const MAX_QUEUE = 100;

type OutFile = { path: string; name: string };
type Outgoing = { text: string; files: OutFile[] };

const log = (...a: any[]) => console.log(new Date().toISOString(), ...a);
const debug = (...a: any[]) => config.debug && log(...a);

export class Bridge {
  chat: SimplexClient;
  signal: SignalRpc;
  store: Store;
  controlUserId!: number;
  private linking = new Map<number, number>(); // friend id -> start time of the latest /povezi
  private queues = new Map<number, Outgoing[]>(); // bridge id -> messages waiting for the friend to connect
  private pendingFiles = new Map<number, { bridgeId: number; text: string }>(); // Shapat fileId -> Signal send
  private locks = new Map<string, Promise<unknown>>();

  constructor(chat: SimplexClient, signal: SignalRpc, store: Store) {
    this.chat = chat;
    this.signal = signal;
    this.store = store;
  }

  // ---------- startup ----------

  async init() {
    for (const d of [config.filesDir, config.tmpDir]) mkdirSync(d, { recursive: true, mode: 0o700 });
    const saved = this.store.getMeta("control_user_id");
    if (saved) {
      this.controlUserId = Number(saved);
    } else {
      const users = await this.chat.listUsers();
      const u = users.find((u) => u.localDisplayName === config.botName) || (await this.chat.createUser(config.botName, { bot: true }));
      this.controlUserId = u.userId;
      this.store.setMeta("control_user_id", String(u.userId));
      await this.chat.updateProfile(u.userId, {
        displayName: u.profile.displayName,
        fullName: "",
        shortDescr: "Dopisivanje sa Signal-om iz Shapat-a",
        peerType: "bot",
        preferences: { ...(u.profile.preferences || {}), commands: BOT_COMMANDS },
      });
      await this.chat.setChatItemTTL(u.userId, config.chatItemTTL);
    }
    // keep message copies on the server only briefly, for every profile (also ones made before a TTL change)
    for (const u of await this.chat.listUsers()) {
      const id = u.user?.userId ?? u.userId;
      if (id) await this.chat.setChatItemTTL(id, config.chatItemTTL).catch((e) => log(`TTL za profil ${id}: ${e.message}`));
    }
    this.chat.onEvent((ev) => this.onChatEvent(ev).catch((e) => log("greška (Shapat događaj):", e.message)));
    if (this.store.friendCount() === 0) {
      let inv = this.store.inviteOfKind("admin");
      if (!inv) {
        const r = await this.chat.createInvitation(this.controlUserId);
        this.store.addInvite(r.connId, "admin", null, r.link);
        inv = this.store.inviteOfKind("admin")!;
      }
      const f = join(config.dir, "admin-invite.txt");
      writeFileSync(f, inv.link + "\n", { mode: 0o600 });
      log(`Još niko nije povezan. Pozivnica za administratora (otvori je u Shapat-u): ${inv.link}`);
      log(`Pozivnica je upisana i u ${f}`);
    }
    const accounts = await this.signal.listAccounts();
    log(`Signal nalozi u signal-cli: ${accounts.length}`);
    await this.signal.subscribe();
    this.watchLinkRequests();
    log("Most radi.");
  }

  // The operator can start linking from the server (no round trip through the relays):
  // write a friend id to <dir>/povezi-zahtev; the link URI is written to <dir>/povezi-link.txt.
  private watchLinkRequests() {
    const req = join(config.dir, "povezi-zahtev");
    setInterval(() => {
      if (!existsSync(req)) return;
      let id = NaN;
      try { id = Number(readFileSync(req, "utf8").trim()); unlinkSync(req); } catch {}
      const f = this.store.friendById(id);
      if (!f) return log(`Zahtev za povezivanje: nepoznat korisnik ${id}`);
      this.linking.delete(f.id);
      this.cmdLink(f).catch((e) => log("greška (povezivanje sa servera):", e.message));
    }, 500);
  }

  // serialize work per key (e.g. one Signal contact of one friend)
  private withLock<T>(key: string, fn: () => Promise<T>): Promise<T> {
    const prev = this.locks.get(key) || Promise.resolve();
    const r = prev.then(fn, fn);
    const tail = r.catch(() => {});
    this.locks.set(key, tail);
    tail.then(() => this.locks.get(key) === tail && this.locks.delete(key));
    return r;
  }

  private async toFriend(f: Friend, text: string) {
    await this.chat.sendText(this.controlUserId, f.contact_id, appLinks(text));
  }

  // ---------- Shapat side ----------

  async onChatEvent(ev: ChatEvent) {
    switch (ev.type) {
      case "contactConnected":
        return this.onContactConnected(ev.user.userId, ev.contact);
      case "newChatItems":
        for (const ci of ev.chatItems) await this.onChatItem(ev.user.userId, ci);
        return;
      case "rcvFileComplete":
        return this.onFileReceived(ev.user.userId, ev.chatItem);
      case "rcvFileError":
      case "rcvFileSndCancelled":
        return this.onFileFailed(ev.user?.userId, ev.chatItem);
      case "sndFileCompleteXFTP":
      case "sndFileError":
        // the file was uploaded (encrypted) to the XFTP relay; remove our plaintext copy
        return this.removeLocalFile(ev.chatItem?.chatItem?.file);
      case "contactDeletedByContact":
        return this.onContactDeleted(ev.user.userId, ev.contact);
      case "contactUpdated":
        if (ev.toContact) this.onContactUpdated(ev.user.userId, ev.toContact);
        return;
      case "_wsClosed":
        log("Veza sa simplex-chat jezgrom je prekinuta, gasim most.");
        process.exitCode = 1;
        process.kill(process.pid, "SIGTERM");
        return;
    }
  }

  private async onContactConnected(userId: number, contact: any) {
    const connId = contact.activeConn?.connId;
    const inv = connId !== undefined ? this.store.invite(connId) : undefined;
    if (userId === this.controlUserId) {
      if (!inv || (inv.kind !== "friend" && inv.kind !== "admin")) {
        log(`Nepoznat kontakt se povezao sa botom (kontakt ${contact.contactId}), ignorišem.`);
        return;
      }
      this.store.deleteInvite(connId);
      const isAdmin = inv.kind === "admin";
      const f = this.store.addFriend(contact.contactId, contact.localDisplayName, isAdmin);
      log(`Novi korisnik mosta: kontakt ${f.contact_id}${isAdmin ? " (administrator)" : ""}`);
      await this.toFriend(f, isAdmin ? T.welcomeAdmin : T.welcome);
      if (!isAdmin) {
        for (const a of this.adminFriends()) await this.toFriend(a, T.friendJoined(contact.localDisplayName)).catch(() => {});
      }
      return;
    }
    const b = this.store.bridgeByUser(userId);
    if (!b || !inv || inv.bridge_id !== b.id) {
      log(`Neočekivano povezivanje u profilu ${userId}, ignorišem.`);
      return;
    }
    this.store.deleteInvite(connId);
    this.store.setBridgeContact(b.id, contact.contactId);
    this.contactNames.set(b.id, contact.localDisplayName);
    debug(`Most ${b.id} povezan (kontakt ${contact.contactId})`);
    await this.flushQueue(this.store.bridgeById(b.id)!);
  }

  private contactNames = new Map<number, string>(); // bridge id -> local display name of friend in that profile

  private onContactUpdated(userId: number, contact: any) {
    if (userId === this.controlUserId) return;
    const b = this.store.bridgeByUser(userId);
    if (b && b.contact_id === contact.contactId) this.contactNames.set(b.id, contact.localDisplayName);
  }

  private onContactDeleted(userId: number, contact: any) {
    if (userId === this.controlUserId) {
      log(`Korisnik mosta (kontakt ${contact.contactId}) je obrisao razgovor sa botom.`);
      return;
    }
    const b = this.store.bridgeByUser(userId);
    if (b && b.contact_id === contact.contactId) {
      this.store.setBridgeContact(b.id, null);
      this.contactNames.delete(b.id);
      log(`Razgovor mosta ${b.id} je obrisan na telefonu; nova pozivnica ide pri sledećoj poruci.`);
    }
  }

  private adminFriends(): Friend[] {
    return this.store.db.prepare("SELECT * FROM friends WHERE is_admin = 1").all() as any;
  }

  private async onChatItem(userId: number, aci: any) {
    const ci = aci.chatItem;
    const contact = aci.chatInfo?.type === "direct" ? aci.chatInfo.contact : null;
    if (!contact || ci.chatDir?.type !== "directRcv") return;
    const content = ci.content;
    if (content?.type !== "rcvMsgContent") return;
    const mc = content.msgContent;

    if (userId === this.controlUserId) {
      const f = this.store.friendByContact(contact.contactId);
      if (!f) return;
      if (f.name !== contact.localDisplayName) {
        this.store.db.prepare("UPDATE friends SET name = ? WHERE id = ?").run(contact.localDisplayName, f.id);
        f.name = contact.localDisplayName;
      }
      return this.onCommand(f, (mc.text || "").trim());
    }

    const b = this.store.bridgeByUser(userId);
    if (!b || b.contact_id !== contact.contactId) return;
    this.contactNames.set(b.id, contact.localDisplayName);
    const f = this.store.friendById(b.friend_id)!;
    if (!f.signal_account) {
      await this.chat.sendText(b.user_id, contact.contactId, T.notConnectedYet).catch(() => {});
      return;
    }
    let text: string = mc.text || "";
    const q = ci.quotedItem;
    if (q?.content?.text) text = `> ${short(q.content.text, 120)}\n${text}`;
    if (ci.file && ["image", "file", "video", "voice"].includes(mc.type)) {
      this.pendingFiles.set(ci.file.fileId, { bridgeId: b.id, text });
      await this.chat.receiveFile(b.user_id, ci.file.fileId);
      return;
    }
    if (!text) return;
    await this.sendToSignal(b, f, text, []);
  }

  private async onFileReceived(userId: number, aci: any) {
    const file = aci?.chatItem?.file;
    if (!file) return;
    const p = this.pendingFiles.get(file.fileId);
    if (!p) return;
    this.pendingFiles.delete(file.fileId);
    const b = this.store.bridgeById(p.bridgeId);
    const path = this.localPath(file);
    try {
      if (!b) return;
      const f = this.store.friendById(b.friend_id)!;
      if (path) await this.sendToSignal(b, f, p.text, [path]);
    } finally {
      if (path && existsSync(path)) unlinkSync(path);
    }
  }

  private async onFileFailed(userId: number | undefined, aci: any) {
    const file = aci?.chatItem?.file;
    if (!file || !this.pendingFiles.has(file.fileId)) return;
    const p = this.pendingFiles.get(file.fileId)!;
    this.pendingFiles.delete(file.fileId);
    const b = this.store.bridgeById(p.bridgeId);
    if (b?.contact_id) await this.chat.sendText(b.user_id, b.contact_id, T.sendFailed("prijem fajla nije uspeo")).catch(() => {});
  }

  private localPath(file: any): string | null {
    const fp = file?.fileSource?.filePath;
    if (!fp) return null;
    return isAbsolute(fp) ? fp : join(config.filesDir, fp);
  }

  private removeLocalFile(file: any) {
    const p = this.localPath(file);
    if (p && p.startsWith(config.dir) && existsSync(p)) unlinkSync(p);
  }

  private async sendToSignal(b: BridgeRow, f: Friend, text: string, attachments: string[]) {
    try {
      await this.signal.send(f.signal_account!, b.peer_id, text, attachments);
    } catch (e) {
      log(`Slanje na Signal nije uspelo (most ${b.id}): ${(e as Error).message}`);
      if (b.contact_id) await this.chat.sendText(b.user_id, b.contact_id, T.sendFailed((e as Error).message)).catch(() => {});
    }
  }

  // ---------- control bot commands ----------

  private async onCommand(f: Friend, text: string) {
    const [cmd0, ...rest] = text.split(/\s+/);
    const cmd = cmd0.toLowerCase().replace(/^\//, "").replace("ž", "z").replace("š", "s");
    try {
      switch (cmd) {
        case "povezi":
          return await this.cmdLink(f);
        case "status":
          return await this.cmdStatus(f);
        case "odvezi":
          return await this.cmdUnlink(f);
        case "pozovi":
          return await this.cmdInvite(f, rest.join(" ").trim());
        case "pisi":
          return await this.cmdWrite(f, rest.join(" ").trim());
        default:
          return await this.toFriend(f, T.help);
      }
    } catch (e) {
      log(`Greška u komandi ${cmd}: ${(e as Error).message}`);
      await this.toFriend(f, T.error).catch(() => {});
    }
  }

  private async cmdLink(f: Friend) {
    if (f.signal_account) return this.toFriend(f, T.alreadyLinked(f.signal_account));
    const started = this.linking.get(f.id);
    if (started && Date.now() - started < config.linkTimeoutMs) return this.toFriend(f, T.linkInProgress);
    const attempt = Date.now();
    this.linking.set(f.id, attempt);
    let deviceLinkUri: string;
    try {
      deviceLinkUri = (await this.signal.startLink()).deviceLinkUri;
      writeFileSync(join(config.dir, "povezi-link.txt"), deviceLinkUri + "\n", { mode: 0o600 });
      const png = join(config.filesDir, `povezi-signal-${f.id}-${attempt}.png`);
      await QRCode.toFile(png, deviceLinkUri, { width: 720, margin: 3, errorCorrectionLevel: "M" });
      await this.toFriend(f, T.linkSteps);
      await this.chat.sendImage(this.controlUserId, f.name, png);
      await this.toFriend(f, T.linkUri(deviceLinkUri));
    } catch (e) {
      if (this.linking.get(f.id) === attempt) this.linking.delete(f.id);
      throw e;
    }
    log(`Povezivanje Signal-a pokrenuto za korisnika ${f.id}`);
    // signal-cli waits until the QR code is scanned or the Signal server drops the request.
    // Do not block command handling, and accept a late scan even after a newer /povezi.
    this.signal
      .finishLink(deviceLinkUri, config.signalDeviceName, 2 * 60 * 60 * 1000)
      .then(async (res) => {
        const account = res.number || res.aci!;
        const cur = this.store.friendById(f.id)!;
        const other = this.store.friendByAccount(account);
        if (other && other.id !== f.id) return this.toFriend(f, T.linkTaken);
        if (cur.signal_account && cur.signal_account !== account) {
          log(`Kasno povezivanje za korisnika ${f.id} ignorisano (već povezan drugi nalog)`);
          return;
        }
        this.store.setFriendAccount(f.id, account, res.aci || null);
        log(`Signal povezan za korisnika ${f.id}`);
        await this.toFriend(f, T.linked(account));
        this.signal.sendSyncRequest(account).catch(() => {});
      })
      .catch(async (e) => {
        log(`Povezivanje nije završeno za korisnika ${f.id}: ${(e as Error).message}`);
        if (this.linking.get(f.id) === attempt) await this.toFriend(f, T.linkFailed).catch(() => {});
      })
      .finally(() => {
        if (this.linking.get(f.id) === attempt) this.linking.delete(f.id);
      });
  }

  private async cmdStatus(f: Friend) {
    if (!f.signal_account) return this.toFriend(f, T.notLinked);
    const bs = this.store.bridgesOf(f.id);
    const waiting = bs.filter((b) => !b.contact_id).length;
    await this.toFriend(f, T.status(f.signal_account, bs.length - waiting, waiting));
  }

  private async cmdUnlink(f: Friend) {
    if (!f.signal_account) return this.toFriend(f, T.notLinked);
    try {
      await this.signal.unlinkLocal(f.signal_account);
    } catch (e) {
      return this.toFriend(f, T.unlinkFailed((e as Error).message));
    }
    for (const b of this.store.bridgesOf(f.id)) {
      await this.chat
        .asUser(this.controlUserId, `/_delete user ${b.user_id} del_smp=on`)
        .catch((e) => log(`Brisanje profila ${b.user_id}: ${e.message}`));
      this.store.deleteBridge(b.id);
      this.queues.delete(b.id);
      this.contactNames.delete(b.id);
    }
    this.store.setFriendAccount(f.id, null, null);
    log(`Signal odvezan za korisnika ${f.id}`);
    await this.toFriend(f, T.unlinked);
  }

  private async cmdInvite(f: Friend, name: string) {
    if (!f.is_admin) return this.toFriend(f, T.inviteOnlyAdmin);
    if (!name) return this.toFriend(f, T.inviteUsage);
    const r = await this.chat.createInvitation(this.controlUserId);
    this.store.addInvite(r.connId, "friend", null, r.link);
    await this.toFriend(f, T.inviteCreated(name, r.link));
  }

  /** /pisi +381... or /pisi Ime: open a conversation with a Signal contact before they write first. */
  private async cmdWrite(f: Friend, q: string) {
    if (!f.signal_account) return this.toFriend(f, T.notLinked);
    if (!q) return this.toFriend(f, T.writeUsage);
    let peerId: string;
    let peerName: string;
    const digits = q.replace(/[\s\-\/().]/g, "");
    if (/^(\+|00|0)\d{6,}$/.test(digits)) {
      const number = digits.startsWith("+") ? digits : digits.startsWith("00") ? `+${digits.slice(2)}` : `+381${digits.slice(1)}`;
      const r = await this.signal.request("getUserStatus", { account: f.signal_account, recipient: [number] });
      const st = Array.isArray(r) ? r[0] : null;
      if (!st?.isRegistered || !st.uuid) return this.toFriend(f, T.writeNotOnSignal(number));
      peerId = st.uuid;
      peerName = (await this.lookupName(f.signal_account, peerId)) || number;
    } else {
      const fold = (x: string) => x.normalize("NFD").replace(/[\u0300-\u036f]/g, "").replace(/đ/gi, "dj").toLowerCase();
      const needle = fold(q);
      // people already bridged (their Signal name may be known only from their messages)
      const known = this.store.bridgesOf(f.id).filter((b) => fold(b.peer_name).includes(needle) || needle.includes(fold(b.peer_name)));
      if (known.length === 1) {
        peerId = known[0].peer_id;
        peerName = known[0].peer_name;
        return this.openBridge(f, peerId, peerName);
      }
      const all: any[] = (await this.signal.request("listContacts", { account: f.signal_account })) || [];
      const named = all
        .filter((c) => c.uuid && c.uuid !== f.signal_aci && !c.isBlocked)
        .map((c) => ({ c, name: contactLabel(c) }))
        .filter((x) => x.name);
      const exact = named.filter((x) => fold(x.name) === needle);
      const hits = exact.length ? exact : named.filter((x) => fold(x.name).includes(needle));
      if (!hits.length) return this.toFriend(f, T.writeNoMatch(q));
      if (hits.length > 1)
        return this.toFriend(f, T.writeMany(hits.slice(0, 10).map((x) => `${x.name}${x.c.number ? ` (${x.c.number})` : ""}`), hits.length));
      peerId = hits[0].c.uuid;
      peerName = hits[0].name;
    }
    if (peerId === f.signal_aci) return this.toFriend(f, T.writeNoMatch(q));
    return this.openBridge(f, peerId, peerName);
  }

  private async openBridge(f: Friend, peerId: string, peerName: string) {
    await this.withLock(`${f.id}:${peerId}`, async () => {
      const b = this.store.bridge(f.id, peerId);
      if (!b) {
        await this.createBridge(f, peerId, peerName, "outgoing");
      } else if (b.contact_id) {
        await this.toFriend(f, T.writeExists(b.peer_name));
      } else {
        const inv = this.store.inviteForBridge(b.id);
        if (inv) await this.toFriend(f, T.writeOpen(b.peer_name, inv.link));
        else await this.inviteFriend(f, b, "outgoing");
      }
    });
  }

  // ---------- Signal side ----------

  onSignal(account: string, env: any) {
    const f = this.store.friendByAccount(account);
    if (!f) {
      debug("poruka za nepoznat Signal nalog, ignorišem");
      return;
    }
    const sent = env.syncMessage?.sentMessage;
    if (sent) {
      // a message the friend sent from his own phone
      if (sent.groupInfo || sent.groupV2) return;
      const peer = sent.destinationUuid || sent.destinationNumber || sent.destination;
      if (!peer || peer === account || peer === f.signal_aci) return; // note to self
      const body = this.renderData(f, sent, peer);
      if (!body) return;
      body.text = body.text ? `${T.fromPhone}\n${body.text}` : T.fromPhone;
      this.toShapat(f, peer, sent.destinationNumber || null, body).catch((e) => log("greška (Signal sinhronizacija):", e.message));
      return;
    }
    const dm = env.dataMessage || env.editMessage?.dataMessage;
    if (!dm) return; // receipts, typing, calls, other sync messages
    if (dm.groupInfo || dm.groupV2) {
      debug("Signal grupe još nisu podržane, ignorišem poruku iz grupe");
      return;
    }
    const peer = env.sourceUuid || env.sourceNumber || env.source;
    if (!peer || peer === account || peer === f.signal_aci) return;
    const body = this.renderData(f, dm, peer, env.sourceName);
    if (!body) return;
    if (env.editMessage) body.text = `${T.edited} ${body.text}`;
    const name = env.sourceName || env.sourceNumber || "";
    this.toShapat(f, peer, name, body).catch((e) => log("greška (Signal poruka):", e.message));
  }

  /** Signal message -> text + files for Shapat. */
  private renderData(f: Friend, dm: any, peerId: string, peerName?: string): Outgoing | null {
    const lines: string[] = [];
    const files: OutFile[] = [];
    if (dm.remoteDelete) return { text: T.deleted, files };
    if (dm.reaction) return dm.reaction.isRemove ? null : { text: T.reaction(dm.reaction.emoji), files };
    if (dm.quote) {
      const q = dm.quote;
      const who = [q.authorUuid, q.authorNumber, q.author].filter(Boolean);
      const mine = who.some((w) => w === f.signal_account || w === f.signal_aci);
      const theirs = who.includes(peerId);
      const qa = mine ? "ti" : theirs ? peerName || this.store.bridge(f.id, peerId)?.peer_name || "on/ona" : q.authorNumber || q.author || "?";
      const qt = dm.quote.text || (dm.quote.attachments?.length ? "[prilog]" : "");
      lines.push(T.quote(qa, short(qt, 120)));
    }
    if (dm.message) lines.push(dm.message);
    if (dm.sticker) lines.push(T.sticker);
    if (dm.viewOnce) {
      lines.push(T.viewOnce);
    } else {
      for (const a of dm.attachments || []) {
        const src = join(config.signalDir, "attachments", a.id || "");
        if (!a.id || !existsSync(src)) {
          lines.push(T.attachment(a.filename || a.contentType || "?"));
          continue;
        }
        const ext = (a.filename && extname(a.filename)) || MIME_EXT[a.contentType] || "";
        const name = `sig-${Date.now()}-${Math.random().toString(36).slice(2, 8)}${ext.toLowerCase()}`;
        const dst = join(config.filesDir, name);
        try {
          renameSync(src, dst);
        } catch {
          copyFileSync(src, dst);
          unlinkSync(src);
        }
        files.push({ path: dst, name: a.filename ? basename(a.filename) : name });
      }
    }
    if (!lines.length && !files.length) return null;
    return { text: lines.join("\n"), files };
  }

  private toShapat(f: Friend, peerId: string, peerName: string | null, msg: Outgoing) {
    return this.withLock(`${f.id}:${peerId}`, async () => {
      let b = this.store.bridge(f.id, peerId);
      if (!b) {
        const name = peerName || (await this.lookupName(f.signal_account!, peerId)) || "Signal kontakt";
        b = await this.createBridge(f, peerId, name);
      }
      if (b.contact_id) {
        await this.deliver(b, msg);
      } else {
        const q = this.queues.get(b.id) || [];
        if (q.length < MAX_QUEUE) q.push(msg);
        this.queues.set(b.id, q);
        if (!this.store.inviteForBridge(b.id)) await this.inviteFriend(f, b, "reopen");
      }
    });
  }

  private async lookupName(account: string, peerId: string): Promise<string | null> {
    try {
      const r = await this.signal.request("listContacts", { account, recipient: [peerId] });
      const c = Array.isArray(r) ? r[0] : null;
      return c?.name || c?.profile?.givenName || c?.number || null;
    } catch {
      return null;
    }
  }

  private async createBridge(f: Friend, peerId: string, peerName: string, why: InviteWhy = "new"): Promise<BridgeRow> {
    const base = `${peerName.slice(0, 40).trim()} · Signal`;
    let user: any = null;
    for (let i = 1; i < 20 && !user; i++) {
      let name = i === 1 ? base : `${base} ${i}`;
      try {
        user = await this.chat.createUser(name);
      } catch (e) {
        const err = e instanceof ChatError ? e.resp.chatError?.errorType : null;
        if (err?.type === "invalidDisplayName" && err.validName) {
          try {
            user = await this.chat.createUser(i === 1 ? err.validName : `${err.validName} ${i}`);
          } catch (e2) {
            if (!(e2 instanceof ChatError && e2.resp.chatError?.errorType?.type === "userExists")) throw e2;
          }
        } else if (err?.type !== "userExists") throw e;
      }
    }
    if (!user) throw new Error("ne mogu da napravim profil za Signal kontakt");
    await this.chat.setChatItemTTL(user.userId, config.chatItemTTL);
    const b = this.store.addBridge(f.id, peerId, peerName, user.userId);
    log(`Novi Signal kontakt za korisnika ${f.id}: profil ${user.userId}`);
    await this.inviteFriend(f, b, why);
    return b;
  }

  private async inviteFriend(f: Friend, b: BridgeRow, why: InviteWhy) {
    const r = await this.chat.createInvitation(b.user_id);
    this.store.addInvite(r.connId, "bridge", b.id, r.link);
    const text = why === "reopen" ? T.reopenContact : why === "outgoing" ? T.writeOpen : T.newContact;
    await this.toFriend(f, text(b.peer_name, r.link));
  }

  private async flushQueue(b: BridgeRow) {
    const q = this.queues.get(b.id) || [];
    this.queues.delete(b.id);
    for (const m of q) await this.deliver(b, m);
  }

  private async deliver(b: BridgeRow, m: Outgoing) {
    const cid = b.contact_id!;
    if (m.text) await this.chat.sendText(b.user_id, cid, m.text);
    for (const file of m.files) {
      try {
        const ext = extname(file.path).toLowerCase();
        const name = this.contactNames.get(b.id) || (await this.contactName(b));
        if (IMAGE_EXT.has(ext) && name) await this.chat.sendImage(b.user_id, name, file.path);
        else await this.chat.sendFile(b.user_id, cid, file.path, "");
      } catch (e) {
        log(`Slanje fajla u Shapat nije uspelo (most ${b.id}): ${(e as Error).message}`);
        if (existsSync(file.path)) unlinkSync(file.path);
      }
    }
  }

  private async contactName(b: BridgeRow): Promise<string | null> {
    const r = await this.chat.asUser(b.user_id, `/_info @${b.contact_id}`);
    const n = r.contact?.localDisplayName || null;
    if (n) this.contactNames.set(b.id, n);
    return n;
  }
}

function short(s: string, n: number) {
  s = String(s).replace(/\s+/g, " ");
  return s.length > n ? s.slice(0, n - 1) + "…" : s;
}

type InviteWhy = "new" | "reopen" | "outgoing";

function contactLabel(c: any): string {
  const profile = [c.profile?.givenName, c.profile?.familyName].filter(Boolean).join(" ");
  const given = [c.givenName, c.familyName].filter(Boolean).join(" ");
  return (c.name || c.nickName || given || profile || "").trim();
}

/** https://smp1.host/i#KEY?h=IP&... -> simplex:/i#KEY?h=smp1.host,IP&... (the form the Shapat app opens). */
export function appLinks(text: string): string {
  return text.replace(/https:\/\/([a-z0-9.-]+)\/([iacg])#([^\s?]+)(\?[^\s]*)?/gi, (_m, host, kind, key, q) => {
    const query = q ? (/[?&]h=/.test(q) ? q.replace(/([?&]h=)/, `$1${host},`) : `${q}&h=${host}`) : `?h=${host}`;
    return `simplex:/${kind}#${key}${query}`;
  });
}
