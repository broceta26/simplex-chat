# Shapat ↔ Signal most (prototip)

Most za malu privatnu grupu (3–4 prijatelja). Svako u Shapat-u poveže **svoj** Signal nalog
i onda iz Shapat-a piše ljudima koji su ostali na Signal-u. Svaki Signal kontakt je poseban
razgovor u Shapat-u (npr. „Marko Marković · Signal”).

> **Rizici (prihvaćeni):** server mosta vidi poruke kao čist tekst dok ih prenosi. signal-cli je
> nezvanični Signal klijent: može da prestane da radi posle izmena na Signal-u, a Signal u teoriji
> može da blokira nalog. Ovo nije za javne korisnike.

## Kako radi

```
Shapat aplikacija ──(Shapat releji smp1/smp2, E2E)──► simplex-chat CLI ◄─WebSocket 127.0.0.1─► most (Node)
                                                                                                │ stdin/stdout JSON-RPC
Signal telefon prijatelja ◄──(Signal serveri)──► signal-cli (povezan uređaj „Shapat most”) ◄─────┘
```

- **simplex-chat CLI** (jedno jezgro, više profila):
  - profil **„Signal most”** (bot): sa njim se prijatelj dopisuje komandama;
  - za svaki par (prijatelj, Signal kontakt) poseban profil sa imenom kontakta, povezan samo sa tim prijateljem.
- **signal-cli** u režimu više naloga; svaki prijatelj poveže svoj nalog kao *povezani uređaj*
  (kao Signal Desktop). Pokreće se sa `--receive-mode manual`: poruke se preuzimaju sa Signal-a
  samo dok most radi, pa se ništa ne gubi dok je most ugašen.
- **most** (`src/`): TypeScript koji Node 22 pokreće direktno, bez prevođenja. Jedina zavisnost: `qrcode`.
- **stanje** (`bridge.db`, SQLite): ko je prijatelj, koji je njegov Signal nalog, koji profil
  predstavlja kog Signal kontakta. **Tekst poruka se ne čuva.**

### Tok

1. Pri prvom pokretanju most napravi jednokratnu pozivnicu za administratora (ispiše je i upiše u
   `admin-invite.txt`). Ko je prvi otvori u Shapat-u, postaje administrator.
2. Administrator u razgovoru sa botom šalje `/pozovi Ime` i dobija jednokratni link za prijatelja.
   Bot nema javnu adresu: povezati se može samo preko ovih pozivnica.
3. `/povezi` → bot pošalje QR sliku i isti `sgnl://` link kao tekst. Prijatelj ga skenira u Signal-u
   (Podešavanja → Povezani uređaji). Bot javi kad je povezano.
4. Kad nekome stigne poruka sa Signal-a od nove osobe, bot pošalje: „Nova poruka sa Signal-a od: Marko…
   dodirni link”. Link je jednokratna pozivnica od profila „Marko · Signal”. Kad je prijatelj otvori,
   pojavi se poseban razgovor i stignu poruke koje su čekale (čuvaju se samo u memoriji, najviše 100).
5. Odgovor iz tog razgovora ide na Signal sa prijateljevog naloga.

Zašto pozivnica preko bota, a ne automatski? Aplikacija (kao SimpleX) ne dozvoljava da neko sam otvori
razgovor kod drugoga bez linka ili adrese. Druga mogućnost: prijatelj botu da svoju Shapat adresu, a
most iz svakog novog profila šalje zahtev za kontakt na nju (prijatelj samo prihvati). To je jedan dodir
manje, ali traži deljenje adrese i prihvatanje zahteva; za prototip je ostala pozivnica.

### Šta se prenosi

| Signal → Shapat | Shapat → Signal |
|---|---|
| tekst | tekst |
| slike (jpg/png/gif kao slika, ostalo kao fajl) | slike, fajlovi, video, glasovne (kao prilog) |
| citat → red „↪ Marko: „…”” iznad teksta | citat → red „> …” iznad teksta |
| izmena → „✏️ (izmenjeno) …”; brisanje i reakcije kao kratka napomena | — |
| poruka poslata sa sopstvenog telefona → „📱 Ti (sa telefona): …” | — |

**Poruke poslate sa sopstvenog telefona** (Signal sync) se prikazuju, označene. Razlog: inače bi
razgovor u Shapat-u imao rupe i prijatelj ne bi znao šta je već odgovorio sa telefona. Pošto ih
„šalje” profil Signal kontakta, oznaka „📱 Ti (sa telefona)” je obavezna da se ne pomeša ko je šta rekao.

**Signal grupe** nisu u prototipu (poruke iz grupa se preskaču). Predlog: za svaku Signal grupu jedna
Shapat grupa u kojoj su prijatelj i jedan profil mosta „Ime grupe · Signal”; most piše „Marko: tekst”,
a prijateljev odgovor šalje u Signal grupu (`send` sa `groupId`). Imena grupa i članova daje
`listGroups`.

## Instalacija

Potrebno: Linux x86_64, Node.js ≥ 22.18 (pokreće `.ts` direktno). Java i Docker nisu potrebni.

```sh
cd apps/sapat-signal-bridge
npm ci                       # instalira qrcode
./install-binaries.sh        # skida simplex-chat v7.1.4 i signal-cli 0.14.10 u ~/shapat-bridge-runtime/bin i proverava SHA-256
```

Verzije:

| Program | Verzija | Izvor | SHA-256 |
|---|---|---|---|
| simplex-chat CLI | v7.1.4 (zvanično izdanje) | github.com/simplex-chat/simplex-chat/releases, `simplex-chat-ubuntu-24_04-x86_64` | `15a64d3f…a50189ca` |
| signal-cli | 0.14.10 (native, GraalVM) | github.com/AsamK/signal-cli/releases, `signal-cli-0.14.10-Linux-native.tar.gz` | `db929778…e1cd93916` |

Zašto zvanični CLI, a ne iz našeg forka: na fx-prod-1 nema GHC-a, a `build` posao u CI ne otprema CLI
osim za tag `v*` (korak „Copy CLI from container” radi samo za tagove). Fork je zasnovan na upstream
kodu posle v7.1.4 (verzija u `simplex-chat.cabal` je 7.1.4.0); verzija chat protokola je ista (22),
a razlike u `simplexmq` su funkcije za imena, koje mostu ne trebaju. Most koristi samo Shapat releje
(`-s` i `--xftp-server`, preset serveri SimpleX-a su tada isključeni). CLI iz forka može da se ubaci
kasnije preko promenljive `SIMPLEX_BIN`.

## Pokretanje

```sh
cd apps/sapat-signal-bridge
npm start                    # isto što i: node --disable-warning=ExperimentalWarning src/main.ts
```

Most sam pokreće `simplex-chat` (WebSocket samo na 127.0.0.1:5225) i `signal-cli` kao procese-decu.
Sve je u `~/shapat-bridge-runtime` (prava 700, fajlovi 600):

```
bin/         simplex-chat, signal-cli
core/        baza simplex-chat jezgra (profili, ključevi, poruke najviše 1 dan)
signal/      podaci signal-cli (ključevi povezanih naloga!)
files/, tmp/ slike u prolazu, brišu se posle slanja
bridge.db    mapiranja, bez poruka
admin-invite.txt
```

Podešavanja (promenljive okruženja): `BRIDGE_DIR`, `CORE_PORT` (5225), `SIMPLEX_BIN`, `SIGNAL_BIN`,
`BOT_NAME` („Signal most”), `SIGNAL_DEVICE_NAME` („Shapat most”), `CHAT_ITEM_TTL` (86400 s),
`LINK_TIMEOUT_MS` (posle koliko je dozvoljen novi `/povezi`, 3 min), `BRIDGE_DEBUG=1`.

**Stalni servis** nije instaliran. Primer jedinice je u `deploy/shapat-signal-bridge.service`
(korisnički systemd servis; da radi bez prijavljenog korisnika treba jednom `sudo loginctl enable-linger agent`).
Postavljanje odobrava vlasnik.

## Za vlasnika: kako da povežeš svoj Signal (korak po korak)

Potrebno: telefon sa Shapat-om, telefon sa Signal-om (može isti), i **drugi ekran** (računar, tablet ili
tuđi telefon) na kome ćeš otvoriti QR kod, jer ga Signal skenira kamerom.

1. Kad most prvi put proradi, dobićeš link (od Bube/administratora mosta). Otvori ga na telefonu:
   dodirni link → otvoriće se Shapat → potvrdi povezivanje.
2. U Shapat-u se pojavi razgovor **„Signal most”** sa porukom dobrodošlice.
3. Pošalji mu poruku `/povezi` (ili izaberi „Poveži Signal” iz menija komandi).
4. Bot pošalje uputstvo i sliku sa QR kodom. Otvori tu sliku na **drugom ekranu** — npr. pošalji je sebi
   na računar, ili otvori Shapat na računaru.
5. Na telefonu otvori **Signal → Podešavanja (tvoja slika gore levo) → Povezani uređaji → „+”**
   (Poveži novi uređaj) i kamerom skeniraj QR kod sa drugog ekrana. Potvrdi.
6. Kod važi **oko 2 minuta** (to određuje Signal). Zato pre `/povezi` pripremi drugi ekran i otvori
   Signal na ekranu „Povezani uređaji”. Ako istekne, bot javi; pošalji `/povezi` ponovo.
7. Kad bot javi „Signal je povezan”, gotovo. Kad ti neko piše na Signal-u, bot ti pošalje link
   „Nova poruka sa Signal-a od: …” — dodirni ga i otvoriće se razgovor sa tom osobom. Piši odatle normalno.
8. Prijatelje dodaješ porukom `/pozovi Ime` botu; on ti da link koji pošalješ prijatelju.

Komande botu: `/povezi`, `/status`, `/odvezi` (prekida vezu i briše razgovore mosta; posle toga u
Signal-u → Povezani uređaji ukloni i „Shapat most”), `/pozovi Ime` (samo administrator).

## Test

```sh
npm test
```

`test/e2e.ts` pokreće most sa lažnim signal-cli-jem (`test/mock-signal.ts`) i drugi `simplex-chat` CLI
kao „prijatelja”, preko pravih Shapat releja (portovi 5235/5236 na 127.0.0.1, folder
`~/shapat-bridge-runtime/test-e2e`). Proverava: pozivnicu za administratora, `/povezi` (QR slika +
`sgnl://`), novi Signal kontakt → pozivnica → poseban razgovor, poruke koje čekaju, odgovor na Signal,
slike u oba smera (isti bajtovi), citate, poruke sa telefona, preskakanje grupa, `/status`, `/pozovi`,
`/odvezi`, i da se tekst poruka ne nalazi u `bridge.db` ni u logu.

## Otvoreni rizici i ograničenja

- **Čist tekst na serveru**: poruke prolaze kroz memoriju mosta; jezgro simplex-chat ih čuva u svojoj
  bazi do 1 dan (TTL), slike se brišu čim se proslede. Baza jezgra nije šifrovana (`-k` nije uključen).
- **WebSocket jezgra nema lozinku**: sluša samo na 127.0.0.1, ali svaki drugi korisnik na istoj mašini
  (npr. `mesindzer`) može da se poveže na port i šalje poruke u ime profila mosta. Za pravo korišćenje:
  zasebna mašina ili poseban korisnik, ili prelazak na `simplex-chat` Node biblioteku (bez porta).
- **signal-cli/Signal**: nezvaničan klijent; posle izmena na Signal-u treba ga ažurirati. Povezani uređaj
  koji se ne javlja 30 dana Signal sam ukloni.
- **Poruke koje čekaju** da prijatelj otvori pozivnicu su samo u memoriji: gube se ako se most restartuje.
- **Jedna poruka = jedno slanje**: nema potvrda o čitanju, kucanja, poziva, glasovnih poruka kao glasovnih
  (stižu kao fajl), ni brisanja/izmena iz Shapat-a ka Signal-u.
- **Imena profila** moraju biti jedinstvena u jezgru: ako dva prijatelja imaju kontakta istog imena, drugi
  dobija „Marko · Signal 2”.
- Interoperabilnost sa Shapat **aplikacijom** nije proverena na telefonu (proveren je CLI ↔ CLI preko
  Shapat releja, iste verzije protokola).
