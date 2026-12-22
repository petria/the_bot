export type PageParams = {
  page: number;
  pageSize: number;
};

export type PageMetadata = {
  page?: number;
  pageSize?: number;
  totalItems?: number;
  accessibleItems?: number;
  hasMore?: boolean;
};

export const DEFAULT_PAGE_SIZE = 100;

export function paginatedPath(
  path: string,
  params: PageParams,
  filters: Record<string, string | null | undefined> = {},
): string {
  const search = new URLSearchParams();
  search.set('page', String(params.page));
  search.set('pageSize', String(params.pageSize));
  for (const [key, value] of Object.entries(filters)) {
    if (value && value !== 'all') {
      search.set(key, value);
    }
  }
  return `${path}?${search.toString()}`;
}
