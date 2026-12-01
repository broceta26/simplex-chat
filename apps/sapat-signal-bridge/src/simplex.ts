// Minimal client for the SimpleX Chat CLI WebSocket API (`simplex-chat -p PORT`).
// Commands are serialized: the CLI keeps one "active user", and several commands
// (sending, /img) act on the active user, so switching user + command must not interleave.

export type ChatEvent = { type: string; [k: string]: any };

type Pending = { resolve: (r: ChatEvent) => void; reject: (e: Error) => void; timer: NodeJS.Timeout };

export class SimplexClient {
  private ws!: WebSocket;
  private nextId = 1;
  private pending = new Map<string, Pending>();
  private chain: Promise<unknown> = Promise.resolve();
  private activeUserId: number | null = null;
  private listeners: ((ev: ChatEvent) => void)[] = [];
  private url: string;

  constructor(url: string) {
    this.url = url;
  }

  onEvent(fn: (ev: ChatEvent) => void) {
    this.listeners.push(fn);
  }

  async connect(retries = 30): Promise<void> {
    for (let i = 0; ; i++) {
      try {
        await this.open();
        return;
      } catch (e) {
        if (i >= retries) throw e;
        await new Promise((r) => setTimeout(r, 1000));
      }
    }
  }

  private open(): Promise<void> {
    return new Promise((resolve, reject) => {
      const ws = new WebSocket(this.url);
      ws.onopen = () => {
        this.ws = ws;
        resolve();
      };
      ws.onerror = () => reject(new Error(`WebSocket ${this.url} nije dostupan`));
      ws.onclose = () => {
        for (const p of this.pending.values()) p.reject(new Error("WebSocket zatvoren"));
        this.pending.clear();
        if (this.ws === ws) this.listeners.forEach((l) => l({ type: "_wsClosed" }));
      };
      ws.onmessage = (m) => {
        let msg: any;
        try {
          msg = JSON.parse(String(m.data));
        } catch {
          return;
        }
        const resp: ChatEvent = msg.resp;
        if (msg.corrId && this.pending.has(msg.corrId)) {
          const p = this.pending.get(msg.corrId)!;
          this.pending.delete(msg.corrId);
          clearTimeout(p.timer);
          p.resolve(resp);
        } else if (resp) {
          for (const l of this.listeners) {
            try {
              l(resp);
            } catch (e) {
              console.error("greska u obradi dogadjaja:", (e as Error).message);
            }
          }
        }
      };
    });
  }

  close() {
    this.ws?.close();
  }

  // Raw command, not serialized. Use cmd() / asUser() instead.
  private send(cmd: string, timeoutMs = 60000): Promise<ChatEvent> {
    const corrId = String(this.nextId++);
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => {
        this.pending.delete(corrId);
        reject(new Error(`istek vremena za komandu ${cmd.split(" ")[0]}`));
      }, timeoutMs);
      this.pending.set(corrId, { resolve, reject, timer });
      this.ws.send(JSON.stringify({ corrId, cmd }));
    });
  }

  private serialize<T>(fn: () => Promise<T>): Promise<T> {
    const r = this.chain.then(fn, fn);
    this.chain = r.catch(() => {});
    return r;
  }

  /** Run a command that does not depend on the active user. */
  cmd(cmd: string, timeoutMs?: number): Promise<ChatEvent> {
    return this.serialize(() => this.send(cmd, timeoutMs));
  }

  /** Run a command as a given user (switches the active user first if needed). */
  asUser(userId: number, cmd: string, timeoutMs?: number): Promise<ChatEvent> {
    return this.serialize(async () => {
      if (this.activeUserId !== userId) {
        const r = await this.send(`/_user ${userId}`);
        if (r.type !== "activeUser") throw new ChatError(`/_user ${userId}`, r);
        this.activeUserId = userId;
      }
      return this.send(cmd, timeoutMs);
    });
  }

  /** Same as cmd/asUser, but throws on chatCmdError and on an unexpected response type. */
  async expect(userId: number | null, cmd: string, okTypes: string[], timeoutMs?: number): Promise<ChatEvent> {
    const r = userId === null ? await this.cmd(cmd, timeoutMs) : await this.asUser(userId, cmd, timeoutMs);
    if (!okTypes.includes(r.type)) throw new ChatError(cmd.split(" ")[0], r);
    if (r.type === "activeUser" && r.user?.userId) this.activeUserId = r.user.userId;
    return r;
  }

  // --- convenience wrappers ---

  async activeUser(): Promise<any | null> {
    const r = await this.cmd("/user");
    if (r.type === "activeUser") {
      this.activeUserId = r.user.userId;
      return r.user;
    }
    return null;
  }

  async listUsers(): Promise<any[]> {
    const r = await this.expect(null, "/users", ["usersList"]);
    return r.users.map((u: any) => u.user);
  }

  async createUser(displayName: string, opts: { bot?: boolean; commands?: any[] } = {}): Promise<any> {
    const profile: any = { displayName, fullName: "" };
    if (opts.bot) profile.peerType = "bot";
    if (opts.commands) profile.preferences = { commands: opts.commands };
    const r = await this.serialize(async () => {
      const r = await this.send(`/_create user ${JSON.stringify({ profile, pastTimestamp: false })}`);
      if (r.type === "activeUser") this.activeUserId = r.user.userId;
      return r;
    });
    if (r.type !== "activeUser") throw new ChatError("/_create user", r);
    return r.user;
  }

  async updateProfile(userId: number, profile: any): Promise<void> {
    await this.expect(userId, `/_profile ${userId} ${JSON.stringify(profile)}`, ["userProfileUpdated", "userProfileNoChange"]);
  }

  async deleteUser(userId: number): Promise<void> {
    await this.serialize(async () => {
      // the active user cannot be deleted while active in some versions; switch away first if needed
      const r = await this.send(`/_delete user ${userId} del_smp=on`);
      if (r.type !== "cmdOk") throw new ChatError("/_delete user", r);
      if (this.activeUserId === userId) this.activeUserId = null;
    });
  }

  /** Create a one-time invitation link for user. Returns link (short if available) and pending connection id. */
  async createInvitation(userId: number): Promise<{ link: string; fullLink: string; connId: number }> {
    const r = await this.expect(null, `/_connect ${userId}`, ["invitation"]);
    const l = r.connLinkInvitation;
    return { link: l.connShortLink || l.connFullLink, fullLink: l.connFullLink, connId: r.connection.pccConnId };
  }

  async setChatItemTTL(userId: number, seconds: number): Promise<void> {
    await this.expect(userId, `/_ttl ${userId} ${seconds}`, ["cmdOk"]);
  }

  async sendText(userId: number, contactId: number, text: string): Promise<void> {
    const msgs = [{ msgContent: { type: "text", text } }];
    await this.expect(userId, `/_send @${contactId} json ${JSON.stringify(msgs)}`, ["newChatItems"]);
  }

  /** Send image file; the CLI builds the preview itself (/img). contactName must be the local display name. */
  async sendImage(userId: number, contactName: string, path: string): Promise<void> {
    await this.expect(userId, `/img @${quoteName(contactName)} ${path}`, ["newChatItems"]);
  }

  async sendFile(userId: number, contactId: number, path: string, text = ""): Promise<void> {
    const msgs = [{ filePath: path, msgContent: { type: "file", text } }];
    await this.expect(userId, `/_send @${contactId} json ${JSON.stringify(msgs)}`, ["newChatItems"]);
  }

  async receiveFile(userId: number, fileId: number, path?: string): Promise<void> {
    await this.expect(userId, `/freceive ${fileId} approved_relays=on encrypt=off${path ? " " + path : ""}`, [
      "rcvFileAccepted",
      "rcvFileAcceptedSndCancelled",
    ]);
  }
}

export class ChatError extends Error {
  resp: ChatEvent;
  constructor(cmd: string, resp: ChatEvent) {
    super(`${cmd}: ${resp?.type}${resp?.chatError ? " " + JSON.stringify(resp.chatError).slice(0, 300) : ""}`);
    this.resp = resp;
  }
}

export function quoteName(n: string): string {
  return /^[^\s'@#]+$/.test(n) ? n : `'${n.replace(/'/g, "")}'`;
}

// Helpers for events
export function directContact(chatInfo: any): any | null {
  return chatInfo?.type === "direct" ? chatInfo.contact : null;
}
