import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { LiveMediaItem } from '../api/liveMedia';
import type { MetadataStreamMeta } from '../api/metadataStream';
import { installEventSourceMock, renderPage } from '../test/pageTestUtils';
import { LiveMediaPage } from './LiveMediaPage';

const meta: MetadataStreamMeta = {
  enabled: true,
  storageDir: '/media',
  publicUrlPrefix: '/media',
  detail: null,
};

const imageItem: LiveMediaItem = {
  type: 'media', id: '1', shortCode: 'abc', createdAt: '2026-08-06T10:00:00Z',
  expiresAt: null, sourceProtocol: 'discord', sourceNetwork: 'Test',
  sourceChannelAlias: 'DISCORD-TEST', sourceChannelName: '#test', sourceSender: 'Petri',
  contentType: 'image/png', mediaType: 'image', originalFileName: 'chart.png',
  sizeBytes: 1024, url: '/m/abc', provider: null, title: null, author: null,
  description: null, duration: null, publishedAt: null, viewCount: null,
};

function complete(items: LiveMediaItem[], cacheHit = false) {
  return { receivedItems: items.length, cacheHit };
}

async function openPage() {
  const sources = installEventSourceMock();
  renderPage(<LiveMediaPage />);
  await waitFor(() => expect(sources).toHaveLength(1));
  return sources;
}

describe('LiveMediaPage', () => {
  it('renders streamed captured media with its source channel', async () => {
    const sources = await openPage();

    act(() => {
      sources[0].emit('meta', meta);
      sources[0].emit('batch', [imageItem]);
      sources[0].emit('complete', complete([imageItem]));
    });

    expect((await screen.findAllByText('chart.png')).length).toBeGreaterThan(0);
    expect((await screen.findAllByText('DISCORD-TEST')).length).toBeGreaterThan(0);
    expect(sources[0].url).toBe('/api/web/live-media/stream');
  });

  it('renders streamed captured documents', async () => {
    const sources = await openPage();
    const documentItem = {
      ...imageItem, id: '2', shortCode: 'pdf12', contentType: 'application/pdf',
      mediaType: 'document' as const, originalFileName: 'document.pdf', sizeBytes: 2048,
    };

    act(() => {
      sources[0].emit('meta', meta);
      sources[0].emit('batch', [documentItem]);
      sources[0].emit('complete', complete([documentItem]));
    });

    expect((await screen.findAllByText('document.pdf')).length).toBeGreaterThan(0);
    expect((await screen.findAllByText('document')).length).toBeGreaterThan(0);
  });

  it('stacks the filter fields into a mobile field row', async () => {
    const sources = installEventSourceMock();
    const { container } = renderPage(<LiveMediaPage />);
    await waitFor(() => expect(sources).toHaveLength(1));
    act(() => sources[0].emit('complete', complete([])));

    await screen.findAllByText('Live Media');
    const fieldRow = container.querySelector('.field-row');
    expect(fieldRow).not.toBeNull();
    expect(fieldRow?.querySelectorAll('.mantine-TextInput-root')).toHaveLength(1);
    expect(fieldRow?.querySelectorAll('.mantine-Select-root')).toHaveLength(2);
    expect(screen.getByRole('textbox', { name: 'Filter' }).closest('.field-row')).toBe(fieldRow);
  });

  it('renders a card variant that repeats every table column', async () => {
    const sources = await openPage();
    act(() => {
      sources[0].emit('meta', meta);
      sources[0].emit('batch', [imageItem]);
      sources[0].emit('complete', complete([imageItem]));
    });

    await screen.findAllByText('chart.png');
    const table = document.querySelector('.data-table');
    const cards = document.querySelector('.data-cards');
    expect(table).toBeInTheDocument();
    expect(cards).toBeInTheDocument();

    const card = within(cards as HTMLElement).getByText('chart.png').closest('.mantine-Card-root');
    expect(card).not.toBeNull();
    for (const label of ['Content', 'Source', 'Sender', 'Created', 'Expires']) {
      expect(within(card as HTMLElement).getByText(label)).toBeInTheDocument();
    }
    expect(within(card as HTMLElement).getByText('Petri')).toBeInTheDocument();
    expect(within(card as HTMLElement).getByText('DISCORD-TEST')).toBeInTheDocument();
    expect(within(card as HTMLElement).getByText('image')).toBeInTheDocument();
    expect(within(card as HTMLElement).getByRole('link', { name: 'Open item' })).toBeInTheDocument();
    expect(within(card as HTMLElement).getByRole('button', { name: 'Copy link' }).closest('.action-row')).toBeInTheDocument();
  });

  it('keeps a readable empty state after the stream completes', async () => {
    const sources = await openPage();
    act(() => {
      sources[0].emit('meta', meta);
      sources[0].emit('complete', complete([]));
    });

    expect((await screen.findAllByText('No live media found.')).length).toBeGreaterThan(0);
  });

  it('shows batches before completion and paginates and filters locally', async () => {
    const sources = await openPage();
    const items = Array.from({ length: 101 }, (_, index) => ({
      ...imageItem,
      id: String(index + 1),
      originalFileName: `item-${index + 1}.png`,
      createdAt: new Date(Date.UTC(2026, 7, 6, 10, 0, 100 - index)).toISOString(),
    }));

    act(() => {
      sources[0].emit('meta', meta);
      sources[0].emit('batch', items.slice(0, 100));
    });
    expect((await screen.findAllByText('item-1.png')).length).toBeGreaterThan(0);
    expect(screen.getByText(/100 items loaded/)).toBeInTheDocument();

    act(() => {
      sources[0].emit('batch', items.slice(100));
      sources[0].emit('complete', complete(items));
    });
    expect(await screen.findByText('101 matching')).toBeInTheDocument();
    expect(screen.getByText('101 accessible')).toBeInTheDocument();

    const next = screen.getByRole('button', { name: 'Next' });
    await waitFor(() => expect(next).toBeEnabled());
    fireEvent.click(next);
    expect((await screen.findAllByText('item-101.png')).length).toBeGreaterThan(0);
    expect(screen.queryAllByText('item-1.png')).toHaveLength(0);

    fireEvent.change(screen.getByRole('textbox', { name: 'Filter' }), {
      target: { value: 'item-101.png' },
    });
    expect(await screen.findByText('1 matching')).toBeInTheDocument();
    expect((await screen.findAllByText('item-101.png')).length).toBeGreaterThan(0);
    expect(screen.queryAllByText('item-1.png')).toHaveLength(0);
  }, 20000);

  it('opens a new stream when Refresh is clicked', async () => {
    const sources = await openPage();
    act(() => {
      sources[0].emit('meta', meta);
      sources[0].emit('batch', [imageItem]);
      sources[0].emit('complete', complete([imageItem]));
    });
    await screen.findAllByText('chart.png');

    fireEvent.click(screen.getByRole('button', { name: 'Refresh' }));
    await waitFor(() => expect(sources).toHaveLength(2));
    const refreshed = { ...imageItem, id: 'new', originalFileName: 'fresh.png' };
    act(() => {
      sources[1].emit('meta', meta);
      sources[1].emit('batch', [refreshed]);
      sources[1].emit('complete', complete([refreshed]));
    });

    expect((await screen.findAllByText('fresh.png')).length).toBeGreaterThan(0);
    expect(screen.queryAllByText('chart.png')).toHaveLength(0);
  });
});
