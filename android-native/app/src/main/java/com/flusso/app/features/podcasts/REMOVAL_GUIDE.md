# Rimozione atomica del modulo Podcast (Android)

Tutta la funzionalità Podcast (ricerca Apple/Spreaker, sezione verde, player audio Media3 `ExoPlayer` / `MediaLibraryService`, Android Auto con `Coda` e `Recenti`, capitoli e mini-player) è isolata in `features/podcasts/` (con un database Room separato `flusso_podcasts.db`, v5) e collegata tramite blocchi contrassegnati con:
- `[PODCASTS-MODULE:BEGIN]`
- `[PODCASTS-MODULE:END]`

Per rimuovere completamente la funzionalità senza introdurre regressioni e **senza alcuna migrazione di `FlussoDatabase`**:

1. **Elimina i file/cartelle isolati**
   - `android-native/app/src/main/java/com/flusso/app/features/podcasts/`
   - `android-native/app/src/main/res/xml/automotive_app_desc.xml`

2. **Rimuovi i blocchi tra `[PODCASTS-MODULE:BEGIN]` e `[PODCASTS-MODULE:END]` in:**
   - `gradle/libs.versions.toml` e `app/build.gradle.kts` (dipendenze Media3 1.11.1)
   - `app/proguard-rules.pro` (keep rule `PodcastPlaybackService`)
   - `ui/model/FlussoShellState.kt` (voce `PODCASTS(2)` e ripristino `REDDIT(2)`)
   - `ui/components/SectionGlow.kt`
   - `ui/components/FlussoBottomBar.kt`
   - `ui/components/FlussoFloatingActions.kt`
   - `ui/components/FlussoHeader.kt`
   - `ui/screens/SettingsSheet.kt` (slot opzionale generico `extraSubscriptionsSlot`)
   - `AndroidManifest.xml` (permessi `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, meta-data Android Auto, `<service PodcastPlaybackService>` e `<provider PodcastArtworkProvider>`)
   - `ui/viewmodel/FlussoViewModel.kt` (ramo `FlussoSection.PODCASTS -> Unit` e routing `"podcasts"` da notifica)
   - `ui/screens/MainShellScreen.kt` (sezione, salvati, mini-player, dialog ricerca, accordion impostazioni)

3. **Database & Dipendenze**
   - Il database podcast `flusso_podcasts.db` (`PodcastDatabase` v5) è completamente separato da `FlussoDatabase`: nessuna modifica di schema o migrazione è necessaria sul database principale.

4. **Verifica**
   - Cerca eventuali residui con: `grep -rn "PODCASTS-MODULE\|PodcastViewModel\|PodcastColors\|PodcastMiniPlayer\|PODCASTS" android-native/app/src/main/java/`
   - Ricompila in Android Studio o CI (`./gradlew assembleDebug`).
