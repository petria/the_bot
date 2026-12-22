export type MetadataStreamMeta = {
  enabled: boolean;
  storageDir: string | null;
  publicUrlPrefix?: string | null;
  detail: string | null;
};

export type MetadataStreamComplete = {
  receivedItems: number;
  cacheHit: boolean;
};

export type MetadataStreamError = {
  message: string;
};
