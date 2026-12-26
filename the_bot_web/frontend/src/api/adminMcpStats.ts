import { getJson } from './client';

export type McpStatsRange = '24h' | '7d' | '30d';
export type McpCounts = { success: number; error: number; denied: number };
export type McpStats = {
  range: McpStatsRange;
  generatedAt: string;
  skippedEntries: number;
  totals: McpCounts;
  buckets: (McpCounts & { start: string })[];
  tools: (McpCounts & { name: string })[];
  tokens: (McpCounts & { id: string; name: string; active: boolean; lastUsedAt: number })[];
};

export function getMcpStats(range: McpStatsRange): Promise<McpStats> {
  return getJson<McpStats>(`/api/web/admin/mcp-stats?range=${range}`);
}
