// All user-visible texts (Serbian, ekavica).

export const T = {
  welcomeAdmin:
    "Zdravo! Ja sam Signal most. Preko mene možeš da se dopisuješ iz Shapat-a sa ljudima koji su na Signal-u.\n\n" +
    "Ti si administrator mosta: komandom /pozovi Ime praviš pozivnicu za prijatelja.\n\n" +
    "Da povežeš svoj Signal, pošalji /povezi.",
  welcome:
    "Zdravo! Ja sam Signal most. Preko mene možeš da se dopisuješ iz Shapat-a sa ljudima koji su na Signal-u.\n\n" +
    "Da povežeš svoj Signal, pošalji /povezi.",
  help:
    "Komande:\n" +
    "/povezi – poveži svoj Signal nalog\n" +
    "/status – stanje veze\n" +
    "/odvezi – prekini vezu sa Signal-om i obriši razgovore mosta\n" +
    "/pisi +38164… ili /pisi Ime – otvori razgovor sa nekim na Signal-u\n" +
    "/pozovi Ime – pozivnica za prijatelja (samo administrator)",
  alreadyLinked: (acc: string) => `Već si povezan sa Signal nalogom ${acc}. Ako želiš ponovo da povežeš, prvo pošalji /odvezi.`,
  linkInProgress: "Povezivanje je već u toku. Skeniraj QR kod koji sam poslao. Ako ne uspe, za par minuta pošalji /povezi ponovo.",
  linkSteps:
    "Poveži Signal ovako:\n" +
    "1. Otvori ovu sliku na DRUGOM ekranu (računar, tablet ili tuđi telefon), jer ćeš je skenirati kamerom svog telefona.\n" +
    "2. Na telefonu otvori Signal → Podešavanja → Povezani uređaji → dodirni „+” (Poveži novi uređaj).\n" +
    "3. Skeniraj QR kod i potvrdi. Uređaj će se zvati „Shapat most”.\n\n" +
    "Kod važi oko 2 minuta, zato prvo pripremi drugi ekran i Signal. Kad se poveže, javiću ti ovde.",
  linkUri: (uri: string) => `Ako ti treba, ovo je isti kod kao tekst (može da se pretvori u QR na drugom uređaju):\n${uri}`,
  linked: (acc: string) =>
    `Signal je povezan (${acc}). Od sada, kad ti neko piše na Signal-u, poslaću ti pozivnicu za razgovor sa tom osobom ovde u Shapat-u. Odgovori koje pošalješ iz tog razgovora idu na Signal sa tvog naloga.`,
  linkFailed: "Povezivanje nije uspelo ili je kod istekao. Pošalji /povezi da pokušaš ponovo.",
  linkTaken: "Ovaj Signal nalog je već povezan za drugog korisnika mosta.",
  notLinked: "Signal još nije povezan. Pošalji /povezi.",
  status: (acc: string, n: number, waiting: number) =>
    `Povezan Signal nalog: ${acc}\nRazgovora preko mosta: ${n}${waiting ? `\nČeka da otvoriš razgovor: ${waiting}` : ""}`,
  unlinked:
    "Veza sa Signal-om je prekinuta i razgovori mosta su obrisani.\n" +
    "Na telefonu u Signal-u → Podešavanja → Povezani uređaji ukloni i „Shapat most”.",
  unlinkFailed: (e: string) => `Odvezivanje nije uspelo: ${e}`,
  newContact: (name: string, link: string) =>
    `Nova poruka sa Signal-a od: ${name}.\nDodirni link da otvoriš razgovor sa ${name} ovde (poruka čeka):\n${link}`,
  reopenContact: (name: string, link: string) =>
    `${name} ti ponovo piše sa Signal-a, a razgovor je bio obrisan. Dodirni link da ga otvoriš:\n${link}`,
  writeUsage: "Napiši broj ili ime sa Signal-a, na primer: /pisi +381641234567 ili /pisi Marko",
  writeNotOnSignal: (n: string) => `Signal ne daje nalog za broj ${n}: ili broj nije na Signal-u, ili je ta osoba sakrila da može da se nađe po broju. Kad ti ona prva piše, razgovor se otvara sam.`,
  writeNoMatch: (q: string) => `Među tvojim Signal kontaktima nema „${q}”. Probaj deo imena ili broj telefona (/pisi +381…).`,
  writeMany: (names: string[], total: number) =>
    `Više kontakata odgovara (${total}):\n${names.join("\n")}\nNapiši tačnije ime ili broj.`,
  writeOpen: (name: string, link: string) => `Dodirni link da otvoriš razgovor sa ${name} (Signal) ovde u Shapat-u:\n${link}`,
  writeExists: (name: string) => `Razgovor „${name} · Signal” već postoji u tvojoj listi razgovora. Piši tamo.`,
  inviteOnlyAdmin: "Samo administrator može da pravi pozivnice.",
  inviteUsage: "Napiši ime prijatelja, na primer: /pozovi Marko",
  inviteCreated: (name: string, link: string) =>
    `Pozivnica za ${name} (važi za jedno povezivanje). Pošalji mu ovaj link:\n${link}`,
  friendJoined: (name: string) => `${name} se povezao sa mostom.`,
  error: "Došlo je do greške. Pokušaj ponovo malo kasnije.",
  sendFailed: (e: string) => `⚠️ Poruka nije poslata na Signal: ${e}`,
  notConnectedYet: "Ovaj razgovor više nije povezan sa Signal nalogom.",

  // prefixes for messages coming from Signal
  fromPhone: "📱 Ti (sa telefona):",
  quote: (author: string, text: string) => `↪ ${author}: „${text}”`,
  edited: "✏️ (izmenjeno)",
  reaction: (emoji: string) => `${emoji} (reakcija na poruku)`,
  deleted: "🗑 (poruka je obrisana na Signal-u)",
  sticker: "[nalepnica]",
  attachment: (name: string) => `[prilog: ${name}]`,
  viewOnce: "[slika za jedno gledanje – otvori je na telefonu]",
};
