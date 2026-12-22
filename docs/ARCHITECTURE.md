# KodiM Audio - Analisi architetturale 0.2.0

## Ambito

Analisi e personalizzazione del fork `Maci74/snapdroid` per KodiM Audio 0.2.0,
sviluppato da KodiM; il submodule Snapcast resta fissato alla versione `0.29.0`.
Il package Android indipendente è `com.kodim.audio`; il namespace del codice
sorgente resta `de.badaix.snapcast`. L'indirizzo del server di riferimento non
è incluso.

KodiM Audio gestisce la riproduzione multimediale Snapcast; CasaCandy gestisce
la domotica. I due ecosistemi sono indipendenti ma interoperabili e
l'integrazione non richiede di rinominare o fondere i rispettivi progetti.

## Architettura attuale

```text
MainActivity / GroupListFragment
        |                         |
        | controlli JSON-RPC      | start/stop e bind
        v                         v
RemoteControl -> TcpClient     SnapclientService
        |                         |
        v                         v
Snapserver JSON-RPC          libsnapclient.so
                                  |
                     Oboe / OpenSL ES -> audio Android
```

| Area | Componenti | Responsabilità |
| --- | --- | --- |
| UI | `MainActivity`, `GroupListFragment`, `GroupItem`, `ClientItem` | Connessione al server, stato e controlli per gruppi/clienti. La schermata principale visualizza gruppi e relativi client; il menu avvia o arresta il player. |
| Controllo server | `RemoteControl`, `TcpClient`, `JsonRPC`, `control/json/*` | Connessione TCP al servizio JSON-RPC Snapcast, parsing di notifiche e stato e invio di operazioni. La porta di controllo predefinita è la porta stream + 1. |
| Player Android | `SnapclientService`, `BroadcastReceiver` | Avvia il player come servizio foreground, lega l'attività al servizio, gestisce notifica, wake lock e avvio automatico configurabile. |
| Motore audio | submodule `Snapcast/src/main/cpp/snapcast`, `client/player/oboe_player.cpp`, `client/player/opensl_player.cpp` | Compila Snapclient nativo insieme ai decoder e ai componenti audio. Il player usa Oboe (AAudio quando disponibile, altrimenti OpenSL ES) oppure OpenSL ES selezionato esplicitamente. La sincronizzazione e il protocollo stream restano nel client Snapcast originale. |

### Avvio e riproduzione

`MainActivity.startSnapclient()` passa host e porta stream a `SnapclientService`.
Il servizio avvia `libsnapclient.so` tramite `ProcessBuilder`, indicando host,
porta, `--hostID`, player e formato audio. Conserva il processo in esecuzione
con un foreground service di tipo `mediaPlayback` e wake lock CPU/Wi-Fi.
`Settings.getAudioEngine()` restituisce attualmente `Auto`; in tale modalità
il servizio sceglie Oboe da Android 8.0/API 26 e OpenSL ES sui livelli
precedenti. Il servizio usa inoltre il sample rate nativo Android per
configurare il resampling Snapclient.

### Connessione e riconoscimento del client locale

`MainActivity` ricava l'host e le porte da preferenze oppure trova il servizio
DNS-SD `_snapcast._tcp.` con `NsdHelper`; l'indirizzo rilevato fornisce la porta
stream e la porta JSON-RPC è assunta pari a stream + 1. `RemoteControl` mantiene
la connessione di controllo TCP e richiede lo stato completo con
`Server.GetStatus`.

`SnapclientService.getUniqueId()` genera e persiste un ID host con prefisso
`com.kodim.audio:` e UUID casuale, passato al player con `--hostID`. Il prefisso
separa l'identità Snapcast di KodiM Audio dagli UUID non prefissati generati
dall'app originale; il server accetta `hostID` come stringa. Il nuovo
`applicationId` crea inoltre uno spazio preferenze Android distinto. Nello
stato server il modello `Client` legge l'id JSON come `id` (con `host.mac` come
fallback per dati precedenti). Questo fornisce il criterio per riconoscere il
client installato localmente confrontando l'ID persistito con `Client.getId()`.
**L'app upstream non esegue attualmente tale confronto**: mostra i client di
tutti i gruppi senza isolare quello del telefono.

### Mute / unmute

Il controllo per singolo client è già esposto dal protocollo JSON-RPC nativo:
`RemoteControl.setVolume(Client, percent, mute)` invia `Client.SetVolume` con
la percentuale corrente e il flag `muted`. `ClientItem` usa questo percorso per
il mute del singolo client. Il controllo mute principale oggi presente in
`GroupItem` chiama invece `Group.SetMute` e interessa l'intero gruppo.

Per il futuro pulsante KodiM Audio il percorso appropriato è quindi individuare
il `Client` locale nello stato ricevuto e usare `Client.SetVolume`, mantenendo
la percentuale attuale e invertendo solo `muted`. Non serve cambiare il player
né usare un mute globale di `AudioManager`: il mute desiderato appartiene alla
configurazione del client Snapcast sul server.

## Build e dipendenze

Configurazione rilevata:

- Gradle wrapper `8.4`, Android Gradle Plugin `8.3.1`, Java source/target 17.
- `compileSdk 35`, `targetSdk 35`, `minSdk 21`, Build Tools `35.0.0`,
  NDK `27.0.12077973`, CMake `3.22.1`.
- `applicationId` `com.kodim.audio`, `versionName` `0.2.0`; il namespace
  Java/Kotlin resta `de.badaix.snapcast` per limitare l'ambito della migrazione.
- La build nativa usa il submodule Snapcast e produce `libsnapclient.so` per
  `armeabi-v7a`, `arm64-v8a`, `x86` e `x86_64`; il server e i test C++ sono
  disabilitati per l'app Android.
- Le dipendenze native sono Oboe, Boost, FLAC, Ogg, Opus, soxr, Tremor e
  Vorbis. `Snapcast/libs/readme.txt` documenta gli AAR locali e il feed GitHub
  Packages. Il workflow `.github/workflows/ci.yml` scarica gli AAR della
  release `v0.29.0` e compila con Java 17. Ogni esecuzione archivia l'APK
  `KodiM-Audio-0.2.0-debug.apk`, firmato automaticamente con la chiave
  debug standard Android, come artifact Actions `KodiM-Audio-0.2.0-debug`
  per 14 giorni.

La verifica locale ha inizializzato correttamente il submodule al commit
`208066e5bb3f77482a62301283a8075912a7e22c`, ma `./gradlew build` non ha
raggiunto la compilazione: l'ambiente dispone di Java 27 (class file major
version 71), non supportato da Gradle 8.4/Groovy del progetto. L'errore è
quindi un limite dell'ambiente di verifica, non un esito di compilazione del
codice. Il workflow CI, che seleziona Java 17 e recupera gli AAR, è il percorso
previsto per confermare la build completa; fino al suo completamento la
compilabilità non è considerata verificata.

## Compatibilità Android

La configurazione dichiara Android 5.0/API 21 come minimo e compila/targetta
API 35. Il manifest include il permesso e il tipo foreground service
`mediaPlayback` richiesti per il servizio, oltre a `POST_NOTIFICATIONS`; da
Android 13 l'attività richiede il permesso notifiche a runtime. La scelta
automatica del player usa Oboe da API 26 e OpenSL ES sotto API 26.

È presente una limitazione importante per Android recenti: il ricevitore di
boot può avviare `SnapclientService` come foreground service media playback
quando l'opzione autostart è attiva. Per le app target API 35, Android 15
vieta l'avvio di un foreground service `mediaPlayback` da
`BOOT_COMPLETED`; l'avvio automatico al boot non è quindi compatibile con
questa combinazione. La funzionalità principale avviata dall'attività resta
separata da questo caso. Non è stata eseguita una prova su dispositivi o
emulatori Android: compatibilità runtime e comportamento dei vari backend
audio richiedono verifica pratica.

## Implicazioni per KodiM Audio e compatibilità upstream

- Conservare `SnapclientService`, il submodule Snapcast e i backend Oboe /
  OpenSL ES, senza sostituire il trasporto stream o la sincronizzazione.
- L'application ID distinto consente l'installazione parallela all'app
  upstream; l'host ID con prefisso dedicato evita che i due client Snapcast
  condividano un'identità sul server.
- Riutilizzare JSON-RPC Snapcast e il suo stato client; nessuna nuova
  dipendenza o API non nativa è necessaria per il mute.
- Risolvere esplicitamente il client locale tramite `hostID`/id server prima
  di inviare comandi, evitando `Group.SetMute`.
- Limitare le modifiche future alla UI e al controllo del client, mantenendo
  versione, API e submodule allineati all'upstream; verificare le modifiche con
  il workflow CI esistente.
- Il progetto e il submodule Snapcast dichiarano licenza GNU GPL v3 o
  successiva; ogni distribuzione e modifica deve rispettare `LICENSE` e gli
  avvisi di copyright originali.
