import { MantineProvider } from '@mantine/core';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LiveChannelsPage } from './LiveChannelsPage';
import type {
  LiveChannel,
  LiveChannelEvent,
  LiveChannelSettings,
  LiveChannelTopic,
  LiveChannelMode,
  LiveChannelUser,
} from '../api/liveChannels';
import type { UserHomeChannel } from '../api/me';

const liveApi = vi.hoisted(() => ({
  getLiveChannels: vi.fn(),
  getLiveChannelEventStreamUrl: vi.fn(),
  getLiveChannelSettings: vi.fn(),
  getLiveChannelTopic: vi.fn(),
  getLiveChannelMode: vi.fn(),
  getLiveChannelUsers: vi.fn(),
  saveLiveChannelTopic: vi.fn(),
  saveLiveChannelMode: vi.fn(),
  saveAndApplyLiveChannelSettings: vi.fn(),
  sendLiveChannelMessage: vi.fn(),
  setLiveChannelIrcOperatorMode: vi.fn(),
  uploadLiveChannelMedia: vi.fn(),
}));

const meApi = vi.hoisted(() => ({ getMe: vi.fn() }));

vi.mock('../api/liveChannels', async () => {
  const actual = await vi.importActual<typeof import('../api/liveChannels')>('../api/liveChannels');
  return { ...actual, ...liveApi };
});

vi.mock('../api/me', async () => {
  const actual = await vi.importActual<typeof import('../api/me')>('../api/me');
  return { ...actual, ...meApi };
});

class FakeEventSource {
  static instances: FakeEventSource[] = [];
  readonly url: string;
  closed = false;
  onopen: (() => void) | null = null;
  onmessage: ((event: MessageEvent<string>) => void) | null = null;
  onerror: (() => void) | null = null;

  constructor(url: string) {
    this.url = url;
    FakeEventSource.instances.push(this);
  }

  close() {
    this.closed = true;
  }

  open() {
    this.onopen?.();
  }

  message(event: LiveChannelEvent) {
    this.onmessage?.({ data: JSON.stringify(event) } as MessageEvent<string>);
  }

  error() {
    this.onerror?.();
  }
}

const channel: LiveChannel = {
  echoToAlias: 'IRC-TEST',
  label: '#test',
  connectionType: 'IRC',
  network: 'IRCNet',
  channelType: 'IrcPublic',
  sendAllowed: true,
  adminAllowed: true,
  modeAllowed: true,
  mediaUploadEnabled: false,
};

const viewOnlyChannel: LiveChannel = {
  ...channel,
  echoToAlias: 'IRC-VIEW',
  label: '#view-only',
  sendAllowed: false,
  adminAllowed: false,
  modeAllowed: false,
};

const settings: LiveChannelSettings = {
  publicAiEnabled: true,
  allowAnonymousAiCommands: false,
  resolveUrls: true,
  captureResolvedUrls: false,
  captureImages: false,
  showCapturedUrl: false,
  mediaUploadEnabled: false,
};

function pastedImage(name = 'pasted.png'): File {
  return new File([new Uint8Array([137, 80, 78, 71, 13, 10])], name, { type: 'image/png' });
}

function pasteImage(target: Element, file: File) {
  fireEvent.paste(target, {
    clipboardData: {
      items: [{ kind: 'file', type: file.type, getAsFile: () => file }],
    },
  });
}

function transcriptPanel(): Element {
  const output = screen.getByLabelText('IRC-TEST live output');
  const panel = output.closest('.live-channel-transcript');
  if (!panel) {
    throw new Error('Live channel transcript panel was not rendered');
  }
  return panel;
}

const topic: LiveChannelTopic = {
  echoToAlias: 'IRC-TEST',
  channelName: '#test',
  configuredTopic: 'Configured topic',
  currentTopic: 'Current topic',
  manageTopic: true,
  connected: true,
  joined: true,
  mismatch: false,
  editable: true,
};

const mode: LiveChannelMode = {
  echoToAlias: 'IRC-TEST',
  channelName: '#test',
  configuredModes: '+st',
  currentModes: '+st',
  manageMode: true,
  connected: true,
  joined: true,
  mismatch: false,
  editable: true,
};

function user(overrides: Partial<LiveChannelUser>): LiveChannelUser {
  return {
    account: null,
    awayMessage: null,
    host: null,
    nick: null,
    operatorInformation: null,
    realName: null,
    server: null,
    userString: null,
    displayPrefix: null,
    channelModes: null,
    channelRoles: null,
    away: false,
    ...overrides,
  };
}

function renderPage(homeChannel: UserHomeChannel | null = {
  connectionType: 'IRC',
  network: 'IRCNet',
  echoToAlias: channel.echoToAlias,
  label: channel.label,
}) {
  const queryClient = new QueryClient({
    defaultOptions: {
      queries: { retry: false, gcTime: 0 },
      mutations: { retry: false },
    },
  });
  return render(
    <QueryClientProvider client={queryClient}>
      <MantineProvider>
        <LiveChannelsPage homeChannel={homeChannel} />
      </MantineProvider>
    </QueryClientProvider>,
  );
}

beforeEach(() => {
  vi.clearAllMocks();
  FakeEventSource.instances = [];
  Object.defineProperty(window, 'EventSource', {
    configurable: true,
    writable: true,
    value: FakeEventSource,
  });
  Object.defineProperty(URL, 'createObjectURL', {
    configurable: true,
    writable: true,
    value: vi.fn(() => 'blob:pasted-media'),
  });
  Object.defineProperty(URL, 'revokeObjectURL', {
    configurable: true,
    writable: true,
    value: vi.fn(),
  });
  liveApi.getLiveChannels.mockResolvedValue([channel]);
  liveApi.getLiveChannelEventStreamUrl.mockReturnValue('/api/web/live-channels/stream?echoToAlias=IRC-TEST&afterId=0');
  liveApi.getLiveChannelUsers.mockResolvedValue([
    user({ nick: 'zeta' }),
    user({ nick: 'Pete', displayPrefix: '@', realName: 'Petri' }),
    user({ nick: 'Alice' }),
  ]);
  liveApi.getLiveChannelSettings.mockResolvedValue(settings);
  liveApi.getLiveChannelTopic.mockResolvedValue(topic);
  liveApi.getLiveChannelMode.mockResolvedValue(mode);
  liveApi.saveLiveChannelTopic.mockResolvedValue({
    echoToAlias: 'IRC-TEST',
    channelName: '#test',
    changed: true,
    truncated: false,
    topic: 'Updated topic',
    error: null,
  });
  liveApi.saveLiveChannelMode.mockResolvedValue({
    echoToAlias: 'IRC-TEST',
    channelName: '#test',
    changed: true,
    modes: '+nst',
    error: null,
  });
  liveApi.saveAndApplyLiveChannelSettings.mockResolvedValue({ status: 'OK', settings });
  liveApi.sendLiveChannelMessage.mockResolvedValue({ sent: true, sentTo: '#test', message: 'hello' });
  liveApi.uploadLiveChannelMedia.mockResolvedValue({
    url: 'https://bot.test/m/abc123',
    announcement: 'sent',
  });
  liveApi.setLiveChannelIrcOperatorMode.mockResolvedValue({
    echoToAlias: channel.echoToAlias,
    botHasOperator: true,
    operator: true,
    changed: ['Alice'],
    unchanged: [],
    error: null,
  });
  meApi.getMe.mockResolvedValue({});
});

afterEach(() => {
  vi.restoreAllMocks();
});

describe('LiveChannelsPage', () => {
  it('opens the home channel and renders users in operator-first order', async () => {
    renderPage();

    expect(await screen.findByText('@Pete')).toBeInTheDocument();
    const rows = [...document.querySelectorAll('.live-channel-user-row')];
    expect(rows.map((row) => row.querySelector('.live-channel-user-details .mantine-Text-root')?.textContent)).toEqual([
      '@Pete',
      'Alice',
      'zeta',
    ]);
    expect(screen.getByText('Live stream reconnecting...')).toBeInTheDocument();
  });

  it('opens and closes a selected channel tab', async () => {
    const user = userEvent.setup();
    liveApi.getLiveChannels.mockResolvedValue([channel, viewOnlyChannel]);
    renderPage(null);

    const channelSelect = await screen.findByPlaceholderText('Select public channel');
    await user.click(channelSelect);
    await user.click(screen.getByText('#view-only'));
    await user.click(screen.getByRole('button', { name: 'Open tab' }));
    expect(await screen.findByText('You have view-only access to this channel.')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Close IRC-VIEW' }));
    await waitFor(() => expect(screen.queryByText('You have view-only access to this channel.')).not.toBeInTheDocument());
  });

  it('keeps checkbox selection stable and sends the selected users to the operator API', async () => {
    const user = userEvent.setup();
    renderPage();

    const checkbox = await screen.findByRole('checkbox', { name: 'Select Alice' });
    await user.click(checkbox);
    expect(checkbox).toBeChecked();
    expect(screen.getByRole('button', { name: 'Op selected' })).toBeEnabled();

    await user.click(screen.getByRole('button', { name: 'Op selected' }));
    await waitFor(() => expect(liveApi.setLiveChannelIrcOperatorMode).toHaveBeenCalledWith(
      'IRC-TEST',
      ['Alice'],
      true,
    ));
    await waitFor(() => {
      const output = screen.getByLabelText('IRC-TEST live output') as HTMLTextAreaElement;
      expect(output.value).toContain('system> opped: Alice');
    });
  });

  it('supports deselecting a user without losing the rendered page', async () => {
    const user = userEvent.setup();
    renderPage();

    const checkbox = await screen.findByRole('checkbox', { name: 'Select Alice' });
    await user.click(checkbox);
    await user.click(checkbox);

    expect(checkbox).not.toBeChecked();
    expect(screen.getByText('Users')).toBeInTheDocument();
    expect(liveApi.setLiveChannelIrcOperatorMode).not.toHaveBeenCalled();
  });

  it('sends a message and restores the input for another message', async () => {
    const user = userEvent.setup();
    renderPage();

    const input = await screen.findByPlaceholderText('Message to channel');
    await user.type(input, 'hello channel');
    await waitFor(() => expect(screen.getByRole('button', { name: 'Send' })).toBeEnabled());
    await user.click(screen.getByRole('button', { name: 'Send' }));

    await waitFor(() => expect(liveApi.sendLiveChannelMessage).toHaveBeenCalledWith('IRC-TEST', 'hello channel'));
    expect(input).toHaveValue('');
    expect(input).toHaveFocus();
  });

  it('loads and explicitly saves the IRC topic', async () => {
    const user = userEvent.setup();
    renderPage();

    const topicInput = await screen.findByRole('textbox', { name: 'IRC-TEST IRC topic' });
    await waitFor(() => expect(topicInput).toHaveValue('Current topic'));
    const saveButton = screen.getByRole('button', { name: 'Save topic' });
    expect(saveButton).toBeDisabled();

    await user.clear(topicInput);
    await user.type(topicInput, 'Updated topic');
    expect(saveButton).toBeEnabled();
    await user.click(saveButton);

    await waitFor(() => expect(liveApi.saveLiveChannelTopic).toHaveBeenCalledWith('IRC-TEST', 'Updated topic'));
    expect(await screen.findByText('Topic saved')).toBeInTheDocument();
  });

  it('does not render a topic panel for non-IRC channels', async () => {
    const discordChannel: LiveChannel = {
      ...channel,
      echoToAlias: 'DISCORD-TEST',
      label: 'Discord test',
      connectionType: 'DISCORD_CONNECTION',
    };
    liveApi.getLiveChannels.mockResolvedValue([discordChannel]);
    liveApi.getLiveChannelUsers.mockResolvedValue([]);
    renderPage({
      connectionType: 'DISCORD_CONNECTION',
      network: 'DiscordNetwork',
      echoToAlias: discordChannel.echoToAlias,
      label: discordChannel.label,
    });

    expect(await screen.findByText('Users')).toBeInTheDocument();
    expect(screen.queryByRole('textbox', { name: 'DISCORD-TEST IRC topic' })).not.toBeInTheDocument();
    expect(liveApi.getLiveChannelTopic).not.toHaveBeenCalled();
  });

  it('does not expose send, settings, or operator controls for a view-only channel', async () => {
    liveApi.getLiveChannels.mockResolvedValue([viewOnlyChannel]);
    liveApi.getLiveChannelUsers.mockResolvedValue([]);
    renderPage({
      connectionType: 'IRC',
      network: 'IRCNet',
      echoToAlias: viewOnlyChannel.echoToAlias,
      label: viewOnlyChannel.label,
    });

    expect(await screen.findByText('You have view-only access to this channel.')).toBeInTheDocument();
    expect(screen.getByPlaceholderText('Message to channel')).toBeDisabled();
    expect(screen.queryByRole('button', { name: 'Channel settings for IRC-VIEW' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Op selected' })).not.toBeInTheDocument();
  });

  it('edits and saves IRC channel modes for an authorized user', async () => {
    const user = userEvent.setup();
    renderPage({ connectionType: 'IRC', network: 'IRCNet', echoToAlias: 'IRC-TEST', label: '#test' });

    const input = await screen.findByRole('textbox', { name: 'IRC-TEST IRC modes' });
    await waitFor(() => expect(input).toHaveValue('+st'));
    await user.clear(input);
    await user.type(input, '+nst');
    await user.click(screen.getByRole('button', { name: 'Save modes' }));

    await waitFor(() => expect(liveApi.saveLiveChannelMode).toHaveBeenCalledWith('IRC-TEST', '+nst'));
  });

  it('loads, edits, and saves channel settings for an admin channel', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(await screen.findByRole('button', { name: 'Channel settings for IRC-TEST' }));
    await waitFor(() => expect(liveApi.getLiveChannelSettings).toHaveBeenCalledWith('IRC-TEST'));
    const publicAi = await screen.findByLabelText('Public AI');
    await user.click(publicAi);
    await user.click(screen.getByRole('button', { name: 'Save and apply' }));

    await waitFor(() => expect(liveApi.saveAndApplyLiveChannelSettings).toHaveBeenCalledWith(
      'IRC-TEST',
      { ...settings, publicAiEnabled: false },
    ));
    expect(await screen.findByText('OK')).toBeInTheDocument();
  });

  it('shows and saves captured URLs only under media capture', async () => {
    const user = userEvent.setup();
    renderPage();
    await user.click(await screen.findByRole('button', { name: 'Channel settings for IRC-TEST' }));
    await screen.findByLabelText('Capture media');
    expect(screen.queryByRole('switch', { name: /Show captured URL/ })).not.toBeInTheDocument();
    await user.click(screen.getByLabelText('Capture media'));
    expect(screen.getByRole('switch', { name: /Show captured URL/ })).not.toBeChecked();
    await user.click(screen.getByRole('switch', { name: /Show captured URL/ }));
    await user.click(screen.getByLabelText('Capture media'));
    expect(screen.queryByRole('switch', { name: /Show captured URL/ })).not.toBeInTheDocument();
    await user.click(screen.getByLabelText('Capture media'));
    expect(screen.getByRole('switch', { name: /Show captured URL/ })).toBeChecked();
    await user.click(screen.getByRole('button', { name: 'Save and apply' }));
    await waitFor(() => expect(liveApi.saveAndApplyLiveChannelSettings).toHaveBeenCalledWith(
      'IRC-TEST', { ...settings, captureImages: true, showCapturedUrl: true },
    ));
  });

  it('saves the media upload toggle with the channel settings', async () => {
    const user = userEvent.setup();
    renderPage();

    await user.click(await screen.findByRole('button', { name: 'Channel settings for IRC-TEST' }));
    const mediaUpload = await screen.findByRole('switch', { name: /Media upload/ });
    expect(mediaUpload).not.toBeChecked();
    await user.click(mediaUpload);
    await user.click(screen.getByRole('button', { name: 'Save and apply' }));

    await waitFor(() => expect(liveApi.saveAndApplyLiveChannelSettings).toHaveBeenCalledWith(
      'IRC-TEST', { ...settings, mediaUploadEnabled: true },
    ));
  });

  it('previews a pasted image and sends it with the caption when media upload is enabled', async () => {
    const user = userEvent.setup();
    liveApi.getLiveChannels.mockResolvedValue([{ ...channel, mediaUploadEnabled: true }]);
    renderPage();
    await screen.findByLabelText('IRC-TEST live output');

    const file = pastedImage();
    pasteImage(transcriptPanel(), file);

    expect(await screen.findByText('pasted.png')).toBeInTheDocument();
    await user.type(screen.getByLabelText('IRC-TEST media caption'), 'look at this');
    await user.click(screen.getByRole('button', { name: 'Send image' }));

    await waitFor(() => expect(liveApi.uploadLiveChannelMedia).toHaveBeenCalledWith('IRC-TEST', file, 'look at this'));
    await waitFor(() => {
      const output = screen.getByLabelText('IRC-TEST live output') as HTMLTextAreaElement;
      expect(output.value).toContain('system> media sent to IRC-TEST: https://bot.test/m/abc123');
    });
    expect(screen.queryByRole('button', { name: 'Send image' })).not.toBeInTheDocument();
  });

  it('keeps the pasted image preview for retry when the upload fails', async () => {
    const user = userEvent.setup();
    liveApi.getLiveChannels.mockResolvedValue([{ ...channel, mediaUploadEnabled: true }]);
    liveApi.uploadLiveChannelMedia.mockRejectedValueOnce(new Error('upload exploded'));
    renderPage();
    await screen.findByLabelText('IRC-TEST live output');

    pasteImage(transcriptPanel(), pastedImage());
    expect(await screen.findByText('pasted.png')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Send image' }));

    expect(await screen.findByText('Could not send image')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Send image' })).toBeEnabled();
  });

  it('discards the pasted image preview on cancel', async () => {
    const user = userEvent.setup();
    liveApi.getLiveChannels.mockResolvedValue([{ ...channel, mediaUploadEnabled: true }]);
    renderPage();
    await screen.findByLabelText('IRC-TEST live output');

    pasteImage(transcriptPanel(), pastedImage());
    expect(await screen.findByText('pasted.png')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Cancel' }));

    expect(screen.queryByText('pasted.png')).not.toBeInTheDocument();
    expect(liveApi.uploadLiveChannelMedia).not.toHaveBeenCalled();
  });

  it('ignores pasted images when the channel media upload toggle is off', async () => {
    renderPage();
    await screen.findByLabelText('IRC-TEST live output');

    pasteImage(transcriptPanel(), pastedImage());
    expect(screen.queryByRole('button', { name: 'Send image' })).not.toBeInTheDocument();
    expect(liveApi.uploadLiveChannelMedia).not.toHaveBeenCalled();
  });

  it('ignores pasted images on a view-only channel even when media upload is enabled', async () => {
    liveApi.getLiveChannels.mockResolvedValue([{ ...viewOnlyChannel, mediaUploadEnabled: true }]);
    renderPage({
      connectionType: 'IRC',
      network: 'IRCNet',
      echoToAlias: viewOnlyChannel.echoToAlias,
      label: viewOnlyChannel.label,
    });

    await screen.findByText('You have view-only access to this channel.');
    const viewPanel = screen.getByLabelText('IRC-VIEW live output').closest('.live-channel-transcript') as Element;
    pasteImage(viewPanel, pastedImage());
    expect(screen.queryByRole('button', { name: 'Send image' })).not.toBeInTheDocument();
    expect(liveApi.uploadLiveChannelMedia).not.toHaveBeenCalled();
  });

  it('connects to SSE, appends events once, and reports stream failures', async () => {
    renderPage();
    await screen.findByText('@Pete');
    const source = FakeEventSource.instances[0];
    source.open();
    expect(await screen.findByText('Live stream connected')).toBeInTheDocument();

    const event: LiveChannelEvent = {
      id: 7,
      requestId: 7,
      createdAt: new Date(2026, 7, 6, 12, 34, 56).getTime(),
      echoToAlias: 'IRC-TEST',
      sender: 'Alice',
      senderId: 'alice',
      message: 'hello from IRC',
      protocol: 'irc',
      network: 'IRCNet',
      chatType: 'channel',
      chatId: '#test',
      direction: 'INBOUND',
    };
    source.message(event);
    source.message(event);
    await waitFor(() => {
      const output = screen.getByLabelText('IRC-TEST live output') as HTMLTextAreaElement;
      expect(output.value.match(/Alice: hello from IRC/g)).toHaveLength(1);
    });

    source.error();
    expect(await screen.findByText('Live stream disconnected; reconnecting...')).toBeInTheDocument();
  });
});
