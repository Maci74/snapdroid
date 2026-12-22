# KodiM Audio - Analisi architetturale 0.3.0

## Ambito

Analisi e personalizzazione del fork `Maci74/snapdroid` per KodiM Audio 0.3.0,
sviluppato da KodiM; il submodule Snapcast resta fissato alla versione `0.29.0`.
Il package Android indipendente è `com.kodim.audio`; il namespace del codice
sorgente resta `de.badaix.snapcast`. L'indirizzo del server di riferimento non
è incluso.

KodiM Audio gestisce la riproduzione multimediale Snapcast; CasaCandy gestisce
la domotica. I due ecosistemi sono indipendenti ma interoperabili e
l'integrazione non richiede di rinominare o fondere i rispettivi progetti.

## Architettura attuale

```text
MainActivity
        |                         |
        | controllo JSON-RPC      | start/stop e bind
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
| UI | `MainActivity`, `ServerDialogFragment` | Schermata KodiM Audio con stato del solo client locale, pulsante mute e impostazioni server. Le vecchie classi UI per gruppi e client restano nel codice upstream ma non sono più presentate dalla schermata principale. |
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
separa l'identità Snapcast di KodiM Audio dagli ID usati dall'app originale.
Lo stato JSON-RPC contiene il campo `id`, esposto da `Client.getId()`;
`MainActivity` confronta questo valore con l'ID persistito e mostra solo il
client corrispondente, anche quando riceve aggiornamenti di gruppi o notifiche
per altri client. Il service locale, la connessione JSON-RPC e il flag
`Client.connected` devono risultare attivi perché la UI consideri il client
connesso. L'`applicationId` distinto mantiene inoltre le preferenze Android
separate dall'app Snapcast originale.

### Mute / unmute

La schermata 0.3.0 usa esclusivamente le API JSON-RPC esistenti:
`RemoteControl.setVolume(Client, percent, mute)` invia `Client.SetVolume` con
la percentuale corrente e il nuovo flag mute, senza alterare il volume. Il
comando viene inviato solo per il `Client` il cui ID coincide con l'ID host
persistito. Le notifiche `Client.OnVolumeChanged` aggiornano lo stato mostrato
anche quando il mute è stato cambiato da un controller esterno. La matita usa
`RemoteControl.setName` / `Client.SetName`; il nome è conservato dal server
Snapcast e l'identificativo locale non viene modificato. Non viene usato il
mute globale di `AudioManager` né `Group.SetMute`.

La UI distingue `Disconnected`, `Muted` e `Audio active`. Il pulsante è
disabilitato quando il servizio Snapclient locale, la connessione di controllo
o il client non risultano connessi; quindi non presenta lo stato audio come
attivo offline. La schermata mostra solo il nome del client locale, la matita,
il mute centrale e il nome configurabile del server. Host e porte sono visibili
solo nella finestra impostazioni. Il nome server predefinito è `KodiM`; host,
porte e nome restano nelle preferenze esistenti. La connessione JSON-RPC viene
ritentata ogni 5 secondi dopo una disconnessione, mentre il service Snapclient
mantiene la propria gestione della riconnessione e della riproduzione.

## Build e dipendenze

Configurazione rilevata:

- Gradle wrapper `8.4`, Android Gradle Plugin `8.3.1`, Java source/target 17.
- `compileSdk 35`, `targetSdk 35`, `minSdk 21`, Build Tools `35.0.0`,
  NDK `27.0.12077973`, CMake `3.22.1`.
- `applicationId` `com.kodim.audio`, `versionCode` `3000`, `versionName`
  `0.3.0`; il namespace
  Java/Kotlin resta `de.badaix.snapcast` per limitare l'ambito della migrazione.
- La build nativa usa il submodule Snapcast e produce `libsnapclient.so` per
  `armeabi-v7a`, `arm64-v8a`, `x86` e `x86_64`; il server e i test C++ sono
  disabilitati per l'app Android.
- Le dipendenze native sono Oboe, Boost, FLAC, Ogg, Opus, soxr, Tremor e
  Vorbis. `Snapcast/libs/readme.txt` documenta gli AAR locali e il feed GitHub
  Packages. Il workflow `.github/workflows/ci.yml` scarica gli AAR della
  release `v0.29.0` e compila con Java 17. Ogni esecuzione archivia l'APK
  `KodiM-Audio-0.3.0-debug.apk`, firmato automaticamente con la chiave
  debug standard Android, come artifact Actions `KodiM-Audio-0.3.0-debug`
  per 14 giorni.

La verifica locale ha inizializzato correttamente il submodule al commit
`208066e5bb3f77482a62301283a8075912a7e22c`, ma `./gradlew build` non ha
raggiunto la compilazione: l'ambiente dispone di Java 27 (class file major
version 71), non supportato da Gradle 8.4/Groovy del progetto. L'errore è
quindi un limite dell'ambiente di verifica, non un esito di compilazione del
codice. Il workflow GitHub Actions run `51199663801` ha invece completato con
successo la build con Java 17, recuperato gli AAR e caricato l'artifact
`KodiM-Audio-0.3.0-debug`. Il manifest dell'APK è stato verificato:
application ID `com.kodim.audio`, versione `0.3.0`.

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

## Firma debug e aggiornamento da 0.2.0

La build debug viene firmata dalla chiave debug standard Android generata
nell'ambiente GitHub Actions. La chiave privata non è persistita nel repository
né nel workflow: runner effimeri possono quindi generare certificati diversi
Runner effimeri hanno generato certificati diversi tra gli artifact 0.2.0 e
0.3.0. Il certificato debug SHA-256 dell'artifact 0.2.0 è
`23:D3:52:85:E9:F4:AA:9D:C8:79:38:50:98:53:AC:22:07:01:D6:DB:FE:CE:A3:49:84:3F:C5:EE:DB:46:0A:C1`;
quello dell'artifact 0.3.0 del run `51199663801` è
`C8:12:A2:5C:79:BE:EA:FD:84:0D:53:61:A7:70:FB:91:48:85:6A:FD:CC:1D:64:B5:2B:6B:56:13:2C:77:09:CD`.
Le firme non sono compatibili: Android non consente l'aggiornamento in-place
da 0.2.0 a 0.3.0. Il `versionCode` 3000 è superiore al precedente, ma non
risolve il conflitto. Non essendo disponibile la chiave privata 0.2.0, occorre
disinstallare la versione precedente prima di installare la 0.3.0; la
disinstallazione elimina le preferenze locali. Per aggiornamenti successivi
affidabili serve conservare una chiave privata in modo sicuro in GitHub Actions
Secrets.

## Implicazioni per KodiM Audio e compatibilità upstream

- Conservare `SnapclientService`, il submodule Snapcast e i backend Oboe /
  OpenSL ES, senza sostituire il trasporto stream o la sincronizzazione.
- L'application ID distinto consente l'installazione parallela all'app
  upstream; l'host ID con prefisso dedicato evita che i due client Snapcast
  condividano un'identità sul server.
- Riutilizzare JSON-RPC Snapcast e il suo stato client; nessuna nuova
  dipendenza o API non nativa è necessaria per il mute.
- Risolvere esplicitamente il client locale tramite `hostID`/id server prima
  di inviare mute, rinomina o aggiornamenti di stato, evitando `Group.SetMute`.
- Limitare le modifiche future alla UI e al controllo del client, mantenendo
  versione, API e submodule allineati all'upstream; verificare le modifiche con
  il workflow CI esistente.
- Il progetto e il submodule Snapcast dichiarano licenza GNU GPL v3 o
  successiva; ogni distribuzione e modifica deve rispettare `LICENSE` e gli
  avvisi di copyright originali.
