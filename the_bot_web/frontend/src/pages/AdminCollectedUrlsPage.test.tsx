import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { CollectedUrlItem } from '../api/adminCollectedUrls';
import type { MetadataStreamMeta } from '../api/metadataStream';
import { installEventSourceMock, renderPage } from '../test/pageTestUtils';
import { AdminCollectedUrlsPage } from './AdminCollectedUrlsPage';

const meta: MetadataStreamMeta = {
  enabled: true,
  storageDir: '/media',
  detail: null,
};

const videoItem: CollectedUrlItem = {
  id: '1', shortCode: 'abc', url: 'https://example.test/video', provider: 'YouTube',
  title: 'Example video', author: 'Author', description: null, duration: null,
  publishedAt: null, viewCount: null, createdAt: '2026-08-06T10:00:00Z', expiresAt: null,
  sourceProtocol: 'IRC', sourceNetwork: 'IRCNet', sourceChannelAlias: 'IRC-TEST',
  sourceChannelName: '#test', sourceSender: 'Petri',
};

function complete(items: CollectedUrlItem[], cacheHit = false) {
  return { receivedItems: items.length, cacheHit };
}

async function openPage() {
  const sources = installEventSourceMock();
  renderPage(<AdminCollectedUrlsPage />);
  await waitFor(() => expect(sources).toHaveLength(1));
  return sources;
}

describe('AdminCollectedUrlsPage', () => {
  it('renders streamed collected URL metadata', async () => {
    const sources = await openPage();
    act(() => {
      sources[0].emit('meta', meta);
      sources[0].emit('batch', [videoItem]);
      sources[0].emit('complete', complete([videoItem]));
    });

    expect((await screen.findAllByText('Example video')).length).toBeGreaterThan(0);
    expect((await screen.findAllByText('YouTube')).length).toBeGreaterThan(0);
    expect(sources[0].url).toBe('/api/web/admin/collected-urls/stream');
  });

  it('stacks the filter fields into a mobile field row', async () => {
    const sources = installEventSourceMock();
    const { container } = renderPage(<AdminCollectedUrlsPage />);
    await waitFor(() => expect(sources).toHaveLength(1));
    act(() => sources[0].emit('complete', complete([])));

    await screen.findByText('Collected URLs');
    const fieldRow = container.querySelector('.field-row');
    expect(fieldRow).not.toBeNull();
    expect(fieldRow?.querySelector('.mantine-TextInput-root')).toBeInTheDocument();
    expect(screen.getByRole('textbox', { name: 'Provider' }).closest('.field-row')).toBe(fieldRow);
  });

  it('renders a card variant that repeats every table column', async () => {
    const sources = await openPage();
    act(() => {
      sources[0].emit('meta', meta);
      sources[0].emit('batch', [videoItem]);
      sources[0].emit('complete', complete([videoItem]));
    });

    await screen.findAllByText('Example video');
    const table = document.querySelector('.data-table');
    const cards = document.querySelector('.data-cards');
    expect(table).toBeInTheDocument();
    expect(cards).toBeInTheDocument();

    const card = within(cards as HTMLElement).getByText('Example video').closest('.mantine-Card-root');
    expect(card).not.toBeNull();
    for (const label of ['Title', 'Source', 'Sender', 'Created', 'Expires', 'URL']) {
      expect(within(card as HTMLElement).getByText(label)).toBeInTheDocument();
    }
    expect(within(card as HTMLElement).getByText('YouTube')).toBeInTheDocument();
    expect(within(card as HTMLElement).getByText('Petri')).toBeInTheDocument();
    expect(within(card as HTMLElement).getByText('IRC-TEST')).toBeInTheDocument();
    const urlRow = within(card as HTMLElement).getByText('URL').closest('.info-row');
    expect(within(urlRow as HTMLElement).getByText('https://example.test/video')).toBeInTheDocument();
    expect(within(card as HTMLElement).getByRole('link', { name: 'Open original URL' }).closest('.action-row')).toBeInTheDocument();
    expect(within(card as HTMLElement).getByRole('button', { name: 'Copy original URL' })).toBeInTheDocument();
  });

  it('keeps a readable empty state after the stream completes', async () => {
    const sources = await openPage();
    act(() => {
      sources[0].emit('meta', meta);
      sources[0].emit('complete', complete([]));
    });

    expect((await screen.findAllByText('No collected URLs found.')).length).toBeGreaterThan(0);
  });

  it('shows batches before completion and paginates and filters locally', async () => {
    const sources = await openPage();
    const items = Array.from({ length: 101 }, (_, index) => ({
      ...videoItem,
      id: String(index + 1),
      title: `URL ${index + 1}`,
      url: `https://example.test/${index + 1}`,
      provider: index % 2 === 0 ? 'YouTube' : 'Web',
      createdAt: new Date(Date.UTC(2026, 7, 6, 10, 0, 100 - index)).toISOString(),
    }));

    act(() => {
      sources[0].emit('meta', meta);
      sources[0].emit('batch', items.slice(0, 100));
    });
    expect((await screen.findAllByText('URL 1')).length).toBeGreaterThan(0);
    expect(screen.getByText(/100 items loaded/)).toBeInTheDocument();

    act(() => {
      sources[0].emit('batch', items.slice(100));
      sources[0].emit('complete', complete(items));
    });
    expect(await screen.findByText('101 matching')).toBeInTheDocument();
    expect(screen.getByText('101 total')).toBeInTheDocument();

    const next = screen.getByRole('button', { name: 'Next' });
    await waitFor(() => expect(next).toBeEnabled());
    fireEvent.click(next);
    expect((await screen.findAllByText('URL 101')).length).toBeGreaterThan(0);
    expect(screen.queryAllByText('URL 1')).toHaveLength(0);

    fireEvent.change(screen.getByRole('textbox', { name: 'Filter' }), {
      target: { value: 'URL 101' },
    });
    expect(await screen.findByText('1 matching')).toBeInTheDocument();
    expect((await screen.findAllByText('URL 101')).length).toBeGreaterThan(0);
    expect(screen.queryAllByText('URL 1')).toHaveLength(0);
  }, 20000);

  it('opens a new stream when Refresh is clicked', async () => {
    const sources = await openPage();
    act(() => {
      sources[0].emit('meta', meta);
      sources[0].emit('batch', [videoItem]);
      sources[0].emit('complete', complete([videoItem]));
    });
    await screen.findAllByText('Example video');

    fireEvent.click(screen.getByRole('button', { name: 'Refresh' }));
    await waitFor(() => expect(sources).toHaveLength(2));
    const refreshed = { ...videoItem, id: 'new', title: 'Fresh URL' };
    act(() => {
      sources[1].emit('meta', meta);
      sources[1].emit('batch', [refreshed]);
      sources[1].emit('complete', complete([refreshed]));
    });

    expect((await screen.findAllByText('Fresh URL')).length).toBeGreaterThan(0);
    expect(screen.queryAllByText('Example video')).toHaveLength(0);
  });
});
