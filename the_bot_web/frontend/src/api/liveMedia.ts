import { getJson } from './client';
import { paginatedPath, type PageMetadata, type PageParams } from './pagination';

export type LiveMediaItem = {
  type: 'media' | 'url';
  id: string;
  shortCode: string | null;
  createdAt: string | null;
  expiresAt: string | null;
  sourceProtocol: string | null;
  sourceNetwork: string | null;
  sourceChannelAlias: string | null;
  sourceChannelName: string | null;
  sourceSender: string | null;
  contentType: string | null;
  mediaType: 'image' | 'video' | 'audio' | 'document' | 'media' | null;
  originalFileName: string | null;
  sizeBytes: number | null;
  url: string | null;
  provider: string | null;
  title: string | null;
  author: string | null;
  description: string | null;
  duration: string | null;
  publishedAt: string | null;
  viewCount: number | null;
};

export type LiveMediaResponse = PageMetadata & {
  enabled: boolean;
  storageDir: string | null;
  publicUrlPrefix: string | null;
  detail: string | null;
  items: LiveMediaItem[];
  channels?: string[];
};

export type LiveMediaQuery = PageParams & {
  channel?: string;
  type?: string;
  query?: string;
};

export function getLiveMedia(params?: LiveMediaQuery): Promise<LiveMediaResponse> {
  const path = params
    ? paginatedPath('/api/web/live-media', params, {
        channel: params.channel,
        type: params.type,
        query: params.query,
      })
    : '/api/web/live-media';
  return getJson<LiveMediaResponse>(path);
}

export function getLiveMediaStreamUrl(): string {
  return '/api/web/live-media/stream';
}
