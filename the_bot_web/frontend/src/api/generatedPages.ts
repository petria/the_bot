import { getJson } from './client';

export interface GeneratedPageResponse {
  id: string;
  componentType: string;
  title: string;
  createdAt: string;
  expiresAt: string;
  props: Record<string, unknown>;
}

export interface LiveCountRow {
  rank: number;
  nick: string;
  value: number;
}

export interface LiveCountCounterOption {
  key: string;
  name: string;
  prettyName: string;
}

export interface LiveCountsSnapshot {
  network: string;
  counterKey: string;
  counterName: string;
  totalCount: number;
  nickCount: number;
  rows: LiveCountRow[];
  updatedAt: string;
}

export function getGeneratedPage(id: string, token: string) {
  return getJson<GeneratedPageResponse>(
    `/api/web/generated-pages/${encodeURIComponent(id)}?token=${encodeURIComponent(token)}`,
  );
}

export function getLiveCountsSnapshot(id: string, token: string, counterKey: string) {
  const params = new URLSearchParams({ token, counterKey });
  return getJson<LiveCountsSnapshot>(
    `/api/web/generated-pages/${encodeURIComponent(id)}/live-counts?${params.toString()}`,
  );
}

export function getLiveCountsStreamUrl(id: string, token: string, counterKey: string) {
  const params = new URLSearchParams({ token, counterKey });
  return `/api/web/generated-pages/${encodeURIComponent(id)}/live-counts/stream?${params.toString()}`;
}
