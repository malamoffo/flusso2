# Rimozione atomica del modulo Podcast (Web)

Tutta la funzionalità Podcast (Fase 1 & 2: ricerca Apple/Spreaker, sezione verde, player audio, capitoli e mini-player) è isolata e contrassegnata con i marker:
- `[PODCASTS-MODULE:BEGIN]`
- `[PODCASTS-MODULE:END]`

Per rimuovere completamente la funzionalità senza introdurre regressioni:

1. **Elimina i file/cartelle isolati**
   - `/server/podcastsRoutes.ts` (contiene `/api/podcasts/search` e `/api/podcasts/chapters`)
   - `/src/features/podcasts/` (intera cartella, inclusi player, capitoli e mini-player)

2. **Rimuovi i blocchi tra `[PODCASTS-MODULE:BEGIN]` e `[PODCASTS-MODULE:END]` in:**
   - `/server.ts` (import e registrazione route podcast)
   - `/src/index.css` (keyframe animazione marquee del mini-player)
   - `/src/types.ts` (valore `'podcasts'` in `FlussoSection`)
   - `/src/components/SettingsModal.tsx` (prop opzionale generica `extraSubscriptionsSlot`)
   - `/src/App.tsx` (hook, sezione verde, filtro podcast, salvati podcast, mini-player, dialog ricerca, label `Mark All`)

3. **Dipendenze**
   - Nessuna dipendenza npm dedicata è stata aggiunta a `package.json` (audio gestito con HTML5 `<audio>` e `MediaSession` nativi).

4. **Verifica**
   - Cerca eventuali residui con: `grep -rn "PODCASTS-MODULE\|podcastsFeature\|PodcastsSection\|PodcastMiniPlayer" server.ts src/`
   - Esegui build e lint (`npm run build && npm run lint`).
