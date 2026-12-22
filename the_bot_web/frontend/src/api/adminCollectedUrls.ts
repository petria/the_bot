import { getJson } from './client';
import { paginatedPath, type PageMetadata, type PageParams } from './pagination';

export type CollectedUrlItem = {
  id: string;
  shortCode: string;
  url: string;
  provider: string | null;
  title: string;
  author: string | null;
  description: string | null;
  duration: string | null;
  publishedAt: string | null;
  viewCount: number | null;
  createdAt: string | null;
  expiresAt: string | null;
  sourceProtocol: string | null;
  sourceNetwork: string | null;
  sourceChannelAlias: string | null;
  sourceChannelName: string | null;
  sourceSender: string | null;
};

export type CollectedUrlsResponse = PageMetadata & {
  enabled: boolean;
  storageDir: string | null;
  detail: string | null;
  items: CollectedUrlItem[];
  providers?: string[];
};

export type CollectedUrlsQuery = PageParams & {
  provider?: string;
  query?: string;
};

export function getCollectedUrls(params?: CollectedUrlsQuery): Promise<CollectedUrlsResponse> {
  const path = params
    ? paginatedPath('/api/web/admin/collected-urls', params, {
        provider: params.provider,
        query: params.query,
      })
    : '/api/web/admin/collected-urls';
  return getJson<CollectedUrlsResponse>(path);
}

export function getCollectedUrlsStreamUrl(): string {
  return '/api/web/admin/collected-urls/stream';
}
