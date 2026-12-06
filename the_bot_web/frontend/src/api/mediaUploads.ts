import { getJson, postMultipart } from './client';

const uploadPath = '/api/web/media-uploads';

type UploadChannel = { alias: string; label: string };
type UploadOptions = {
  enabled: boolean;
  maxBytes: number;
  channelsAvailable: boolean;
  channels: UploadChannel[];
};
type UploadResult = {
  url: string;
  expiresAt?: string;
  announcement: 'not_requested' | 'sent' | 'failed';
};

export function getUploadOptions(): Promise<UploadOptions> {
  return getJson<UploadOptions>(uploadPath + '/options');
}

export function uploadMedia(file: File, channel: string, caption: string): Promise<UploadResult> {
  const data = new FormData();
  data.append('file', file);
  if (channel) {
    data.append('channel', channel);
    if (caption.trim()) {
      data.append('caption', caption.trim());
    }
  }
  return postMultipart<UploadResult>(uploadPath, data);
}
