// Bridge state: who is a friend, which Signal account belongs to whom, which Shapat
// profile stands for which Signal contact. No message bodies are stored here.
import { DatabaseSync } from "node:sqlite";
import { chmodSync, existsSync, writeFileSync } from "node:fs";

export type Friend = {
  id: number;
  contact_id: number; // contact of the friend in the control bot profile
  name: string; // local display name of that contact
  is_admin: number;
  signal_account: string | null; // number (+381...) or ACI if the account has no number
  signal_aci: string | null;
};

export type BridgeRow = {
  id: number;
  friend_id: number;
  peer_id: string; // Signal ACI (uuid) or number
  peer_name: string;
  user_id: number; // SimpleX user (profile) that represents this Signal contact
  contact_id: number | null; // contact of the friend inside that profile, once connected
};

export type Invite = { conn_id: number; kind: "friend" | "admin" | "bridge"; bridge_id: number | null; link: string };

export class Store {
  db: DatabaseSync;

  constructor(file: string) {
    if (!existsSync(file)) writeFileSync(file, "", { mode: 0o600 });
    chmodSync(file, 0o600);
    this.db = new DatabaseSync(file);
    this.db.exec(`
      PRAGMA journal_mode = DELETE;
      CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
      CREATE TABLE IF NOT EXISTS friends (
        id INTEGER PRIMARY KEY,
        contact_id INTEGER NOT NULL UNIQUE,
        name TEXT NOT NULL,
        is_admin INTEGER NOT NULL DEFAULT 0,
        signal_account TEXT UNIQUE,
        signal_aci TEXT,
        created_at TEXT NOT NULL DEFAULT (datetime('now'))
      );
      CREATE TABLE IF NOT EXISTS bridges (
        id INTEGER PRIMARY KEY,
        friend_id INTEGER NOT NULL REFERENCES friends(id),
        peer_id TEXT NOT NULL,
        peer_name TEXT NOT NULL,
        user_id INTEGER NOT NULL UNIQUE,
        contact_id INTEGER,
        created_at TEXT NOT NULL DEFAULT (datetime('now')),
        UNIQUE (friend_id, peer_id)
      );
      CREATE TABLE IF NOT EXISTS invites (
        conn_id INTEGER PRIMARY KEY,
        kind TEXT NOT NULL,
        bridge_id INTEGER,
        link TEXT NOT NULL,
        created_at TEXT NOT NULL DEFAULT (datetime('now'))
      );
    `);
  }

  getMeta(key: string): string | null {
    const r = this.db.prepare("SELECT value FROM meta WHERE key = ?").get(key) as any;
    return r ? r.value : null;
  }
  setMeta(key: string, value: string) {
    this.db.prepare("INSERT INTO meta (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value").run(key, value);
  }

  friendCount(): number {
    return (this.db.prepare("SELECT count(*) AS n FROM friends").get() as any).n;
  }
  friendByContact(contactId: number): Friend | undefined {
    return this.db.prepare("SELECT * FROM friends WHERE contact_id = ?").get(contactId) as any;
  }
  friendById(id: number): Friend | undefined {
    return this.db.prepare("SELECT * FROM friends WHERE id = ?").get(id) as any;
  }
  friendByAccount(account: string): Friend | undefined {
    return this.db.prepare("SELECT * FROM friends WHERE signal_account = ?").get(account) as any;
  }
  addFriend(contactId: number, name: string, isAdmin: boolean): Friend {
    this.db.prepare("INSERT INTO friends (contact_id, name, is_admin) VALUES (?, ?, ?)").run(contactId, name, isAdmin ? 1 : 0);
    return this.friendByContact(contactId)!;
  }
  setFriendAccount(friendId: number, account: string | null, aci: string | null) {
    this.db.prepare("UPDATE friends SET signal_account = ?, signal_aci = ? WHERE id = ?").run(account, aci, friendId);
  }

  bridge(friendId: number, peerId: string): BridgeRow | undefined {
    return this.db.prepare("SELECT * FROM bridges WHERE friend_id = ? AND peer_id = ?").get(friendId, peerId) as any;
  }
  bridgeByUser(userId: number): BridgeRow | undefined {
    return this.db.prepare("SELECT * FROM bridges WHERE user_id = ?").get(userId) as any;
  }
  bridgeById(id: number): BridgeRow | undefined {
    return this.db.prepare("SELECT * FROM bridges WHERE id = ?").get(id) as any;
  }
  bridgesOf(friendId: number): BridgeRow[] {
    return this.db.prepare("SELECT * FROM bridges WHERE friend_id = ?").all(friendId) as any;
  }
  addBridge(friendId: number, peerId: string, peerName: string, userId: number): BridgeRow {
    this.db.prepare("INSERT INTO bridges (friend_id, peer_id, peer_name, user_id) VALUES (?, ?, ?, ?)").run(friendId, peerId, peerName, userId);
    return this.bridge(friendId, peerId)!;
  }
  setBridgeContact(bridgeId: number, contactId: number | null) {
    this.db.prepare("UPDATE bridges SET contact_id = ? WHERE id = ?").run(contactId, bridgeId);
  }
  deleteBridge(bridgeId: number) {
    this.db.prepare("DELETE FROM invites WHERE bridge_id = ?").run(bridgeId);
    this.db.prepare("DELETE FROM bridges WHERE id = ?").run(bridgeId);
  }

  addInvite(connId: number, kind: Invite["kind"], bridgeId: number | null, link: string) {
    this.db.prepare("INSERT OR REPLACE INTO invites (conn_id, kind, bridge_id, link) VALUES (?, ?, ?, ?)").run(connId, kind, bridgeId, link);
  }
  invite(connId: number): Invite | undefined {
    return this.db.prepare("SELECT * FROM invites WHERE conn_id = ?").get(connId) as any;
  }
  inviteOfKind(kind: Invite["kind"]): Invite | undefined {
    return this.db.prepare("SELECT * FROM invites WHERE kind = ? ORDER BY created_at DESC LIMIT 1").get(kind) as any;
  }
  inviteForBridge(bridgeId: number): Invite | undefined {
    return this.db.prepare("SELECT * FROM invites WHERE bridge_id = ?").get(bridgeId) as any;
  }
  deleteInvite(connId: number) {
    this.db.prepare("DELETE FROM invites WHERE conn_id = ?").run(connId);
  }
}
