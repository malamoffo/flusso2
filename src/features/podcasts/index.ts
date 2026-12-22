/**
 * Atomic Podcast Module (Phase 1 & 2: Apple Podcasts + Spreaker, no Podcast Index, full audio player & chapters).
 * Delete this entire directory and remove `[PODCASTS-MODULE:BEGIN..END]` blocks
 * to strip the feature cleanly with zero regressions.
 */
export const PODCASTS_ENABLED = true;

export { usePodcastsFeature } from './usePodcastsFeature';
export { PodcastsSection, PodcastsSectionGlow } from './PodcastsSection';
export { PodcastEpisodeCard } from './PodcastEpisodeCard';
export { PodcastPlayerPanel } from './PodcastPlayerPanel';
export { PodcastMiniPlayer } from './PodcastMiniPlayer';
export { PodcastInfoModal } from './PodcastInfoModal';
export { PodcastSearchDialog } from './PodcastSearchDialog';
export {
  PodcastsSettingsAccordion,
  PodcastsImportOptionTile,
  PodcastsExportOptionTile,
  PodcastDetailModalHost,
} from './PodcastsSettingsAccordion';
export type {
  Podcast,
  PodcastChapter,
  PodcastEpisode,
  PodcastPlayerController,
  PodcastSearchResult,
  PodcastSource,
} from './types';
