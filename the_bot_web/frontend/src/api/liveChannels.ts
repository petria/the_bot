import { getJson, postJson, postMultipart, putJson } from './client';

export type LiveChannelDirection = 'INBOUND' | 'WEB_OUTBOUND';

export type LiveChannelEvent = {
  id: number;
  requestId: number;
  createdAt: number;
  echoToAlias: string | null;
  sender: string | null;
  senderId: string | null;
  message: string | null;
  protocol: string | null;
  network: string | null;
  chatType: string | null;
  chatId: string | null;
  direction: LiveChannelDirection | null;
};

export type LiveChannelSendResponse = {
  sent: boolean;
  sentTo: string | null;
  message: string | null;
};

export type LiveChannel = {
  echoToAlias: string;
  label: string;
  connectionType: string | null;
  network: string | null;
  channelType: string | null;
  sendAllowed: boolean;
  adminAllowed: boolean;
  modeAllowed: boolean;
  mediaUploadEnabled: boolean;
};

export type LiveChannelSettings = {
  publicAiEnabled: boolean;
  allowAnonymousAiCommands: boolean;
  resolveUrls: boolean;
  captureResolvedUrls: boolean;
  captureImages: boolean;
  showCapturedUrl: boolean;
  mediaUploadEnabled: boolean;
};

export type LiveChannelMediaUploadResponse = {
  url: string;
  expiresAt?: string;
  announcement: 'not_requested' | 'sent' | 'failed';
};

export type LiveChannelSettingsApplyResponse = {
  status: string;
  settings: LiveChannelSettings;
};

export type LiveChannelUser = {
  account: string | null;
  awayMessage: string | null;
  host: string | null;
  nick: string | null;
  operatorInformation: string | null;
  realName: string | null;
  server: string | null;
  userString: string | null;
  displayPrefix: string | null;
  channelModes: string[] | null;
  channelRoles: string[] | null;
  away: boolean;
};

export type IrcOperatorModeResponse = {
  echoToAlias: string | null;
  botHasOperator: boolean;
  operator: boolean;
  changed: string[] | null;
  unchanged: string[] | null;
  error: string | null;
};

export type LiveChannelTopic = {
  echoToAlias: string;
  channelName: string | null;
  configuredTopic: string | null;
  currentTopic: string | null;
  manageTopic: boolean;
  connected: boolean;
  joined: boolean;
  mismatch: boolean;
  editable: boolean;
};

export type LiveChannelMode = {
  echoToAlias: string;
  channelName: string | null;
  configuredModes: string | null;
  currentModes: string | null;
  manageMode: boolean;
  connected: boolean;
  joined: boolean;
  mismatch: boolean;
  editable: boolean;
};

export type IrcModeSetResponse = {
  echoToAlias: string | null;
  channelName: string | null;
  changed: boolean;
  modes: string | null;
  error: string | null;
};

export type IrcTopicSetResponse = {
  echoToAlias: string | null;
  channelName: string | null;
  changed: boolean;
  truncated: boolean;
  topic: string | null;
  error: string | null;
};

type LiveChannelEventsResponse = {
  events: LiveChannelEvent[] | null;
};

type LiveChannelUsersResponse = {
  channelUsers: LiveChannelUser[] | null;
};

type LiveChannelsResponse = {
  channels: LiveChannel[] | null;
};

export async function getLiveChannels(): Promise<LiveChannel[]> {
  const response = await getJson<LiveChannelsResponse>('/api/web/live-channels/channels');
  return response.channels ?? [];
}

export async function getLiveChannelEvents(echoToAlias: string, afterId: number): Promise<LiveChannelEvent[]> {
  const params = new URLSearchParams({
    echoToAlias,
    afterId: `${afterId}`,
  });
  const response = await getJson<LiveChannelEventsResponse>(`/api/web/live-channels/events?${params.toString()}`);
  return response.events ?? [];
}

export function getLiveChannelEventStreamUrl(echoToAlias: string, afterId: number): string {
  const params = new URLSearchParams({
    echoToAlias,
    afterId: `${afterId}`,
  });
  return `/api/web/live-channels/stream?${params.toString()}`;
}

export async function getLiveChannelUsers(echoToAlias: string): Promise<LiveChannelUser[]> {
  const params = new URLSearchParams({ echoToAlias });
  const response = await getJson<LiveChannelUsersResponse>(`/api/web/live-channels/users?${params.toString()}`);
  return response.channelUsers ?? [];
}

export async function getLiveChannelSettings(echoToAlias: string): Promise<LiveChannelSettings> {
  const params = new URLSearchParams({ echoToAlias });
  return getJson<LiveChannelSettings>(`/api/web/live-channels/settings?${params.toString()}`);
}

export async function saveAndApplyLiveChannelSettings(
  echoToAlias: string,
  settings: LiveChannelSettings,
): Promise<LiveChannelSettingsApplyResponse> {
  return putJson<LiveChannelSettingsApplyResponse>('/api/web/live-channels/settings', {
    echoToAlias,
    ...settings,
  });
}

export async function sendLiveChannelMessage(echoToAlias: string, message: string): Promise<LiveChannelSendResponse> {
  return postJson<LiveChannelSendResponse>('/api/web/live-channels/send', {
    echoToAlias,
    message,
  });
}

export async function uploadLiveChannelMedia(
  echoToAlias: string,
  file: File,
  caption: string,
): Promise<LiveChannelMediaUploadResponse> {
  const data = new FormData();
  data.append('echoToAlias', echoToAlias);
  data.append('file', file);
  data.append('caption', caption);
  return postMultipart<LiveChannelMediaUploadResponse>('/api/web/live-channels/media', data);
}

export async function setLiveChannelIrcOperatorMode(
  echoToAlias: string,
  nicks: string[],
  operator: boolean,
): Promise<IrcOperatorModeResponse> {
  return postJson<IrcOperatorModeResponse>('/api/web/live-channels/irc-operator-mode', {
    echoToAlias,
    nicks,
    operator,
  });
}

export async function getLiveChannelTopic(echoToAlias: string): Promise<LiveChannelTopic> {
  const params = new URLSearchParams({ echoToAlias });
  return getJson<LiveChannelTopic>(`/api/web/live-channels/topic?${params.toString()}`);
}

export async function saveLiveChannelTopic(
  echoToAlias: string,
  topic: string,
): Promise<IrcTopicSetResponse> {
  return putJson<IrcTopicSetResponse>('/api/web/live-channels/topic', {
    echoToAlias,
    topic,
  });
}

export async function getLiveChannelMode(echoToAlias: string): Promise<LiveChannelMode> {
  const params = new URLSearchParams({ echoToAlias });
  return getJson<LiveChannelMode>(`/api/web/live-channels/mode?${params.toString()}`);
}

export async function saveLiveChannelMode(
  echoToAlias: string,
  modes: string,
): Promise<IrcModeSetResponse> {
  return putJson<IrcModeSetResponse>('/api/web/live-channels/mode', { echoToAlias, modes });
}
