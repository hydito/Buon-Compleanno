# Buon Compleanno 🎂

App Android (Kotlin, nessuna libreria esterna) per festeggiare un compleanno:

1. All'avvio si impostano gli anni (e, se vuoi, il nome).
2. Compare la torta con le candeline oppure con il numero fatto di candela (selettore in alto a destra).
3. Prendi il fiammifero dalla scatola e strofinalo sulla striscia marrone: si accende (con il suo suono) e accende da solo tutte le candele.
4. Parte "Tanti auguri a te" a ripetizione.
5. Soffia sul telefono: le candele si spengono, la musica si ferma e parte l'applauso. Tocca per ricominciare.

Tutti i suoni sono generati via codice (`audio/Synth.kt`), quindi non ci sono file audio con licenze da gestire.
Il soffio è riconosciuto da `audio/BlowAnalyzer.kt` (volume + "piattezza spettrale", così la musica non lo fa scattare).
Se il microfono non è disponibile, tieni premuto sulla torta per soffiare.

## Compilare

Serve l'Android SDK (API 35) e JDK 17+:

    ./gradlew assembleRelease
    # APK: app/build/outputs/apk/release/app-release.apk

Test (rilevatore del soffio + rendering delle schermate con Robolectric):

    ./gradlew testDebugUnitTest
