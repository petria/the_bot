import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import * as generatedApi from '../api/generatedPages';
import type { GeneratedPageResponse, LiveCountsSnapshot } from '../api/generatedPages';
import { installEventSourceMock, renderPage } from '../test/pageTestUtils';
import { LiveCountsPage } from './LiveCountsPage';

const page: GeneratedPageResponse = {
  id: 'page-1',
  componentType: 'LiveCountsPage',
  title: 'Live counts for ircnet',
  createdAt: '2026-12-20T10:00:00Z',
  expiresAt: '2026-12-27T10:00:00Z',
  props: {
    network: 'ircnet',
    counterKey: 'GLUGGA_COUNT',
    counterName: '*glugga*',
    counters: [
      { key: 'GLUGGA_COUNT', name: 'GLUGGA_COUNT', prettyName: '*glugga*' },
      { key: 'KORINA_COUNT', name: 'KORINA_COUNT', prettyName: '*korina*' },
    ],
  },
};

const initialSnapshot: LiveCountsSnapshot = {
  network: 'ircnet',
  counterKey: 'GLUGGA_COUNT',
  counterName: '*glugga*',
  totalCount: 3,
  nickCount: 1,
  rows: [{ rank: 1, nick: 'NickA', value: 3 }],
  updatedAt: '2026-12-20T10:00:00Z',
};

const updatedSnapshot: LiveCountsSnapshot = {
  ...initialSnapshot,
  totalCount: 7,
  nickCount: 2,
  rows: [
    { rank: 1, nick: 'NickA', value: 4 },
    { rank: 2, nick: 'NickB', value: 3 },
  ],
  updatedAt: '2026-12-20T10:01:00Z',
};

const korinaSnapshot: LiveCountsSnapshot = {
  network: 'ircnet',
  counterKey: 'KORINA_COUNT',
  counterName: '*korina*',
  totalCount: 5,
  nickCount: 1,
  rows: [{ rank: 1, nick: 'NickC', value: 5 }],
  updatedAt: '2026-12-20T10:02:00Z',
};

describe('LiveCountsPage', () => {
  it('applies backend snapshots without another snapshot request', async () => {
    const sources = installEventSourceMock();
    const getSnapshot = vi.spyOn(generatedApi, 'getLiveCountsSnapshot').mockResolvedValue(initialSnapshot);

    renderPage(<LiveCountsPage page={page} id="page-1" token="test-token" />);

    expect(await screen.findAllByText('NickA')).not.toHaveLength(0);
    await waitFor(() => expect(sources).toHaveLength(1));
    expect(getSnapshot).toHaveBeenCalledWith('page-1', 'test-token', 'GLUGGA_COUNT');

    act(() => sources[0].emit('snapshot', updatedSnapshot));

    expect(await screen.findAllByText('NickB')).not.toHaveLength(0);
    const nickARow = screen.getByRole('row', { name: /NickA/ });
    expect(within(nickARow).getByText('4')).toBeInTheDocument();
    expect(getSnapshot).toHaveBeenCalledTimes(1);
    expect(document.querySelector('.generated-counts-cards')).toBeInTheDocument();
  });

  it('loads the selected counter and follows its backend stream without polling', async () => {
    const sources = installEventSourceMock();
    const user = userEvent.setup();
    const getSnapshot = vi.spyOn(generatedApi, 'getLiveCountsSnapshot').mockImplementation(
      (_id, _token, counterKey) => Promise.resolve(
        counterKey === 'KORINA_COUNT' ? korinaSnapshot : initialSnapshot,
      ),
    );

    renderPage(<LiveCountsPage page={page} id="page-1" token="test-token" />);

    await waitFor(() => expect(sources).toHaveLength(1));
    const select = screen.getByLabelText('Counter');
    expect(within(select).getAllByRole('option')).toHaveLength(2);

    await user.selectOptions(select, 'KORINA_COUNT');

    await waitFor(() => expect(getSnapshot).toHaveBeenCalledWith(
      'page-1', 'test-token', 'KORINA_COUNT',
    ));
    await waitFor(() => expect(sources).toHaveLength(2));
    expect(sources[1].url).toContain('counterKey=KORINA_COUNT');
    expect(await screen.findAllByText('NickC')).not.toHaveLength(0);

    act(() => sources[1].emit('snapshot', {
      ...korinaSnapshot,
      totalCount: 6,
      rows: [{ rank: 1, nick: 'NickC', value: 6 }],
      updatedAt: '2026-12-20T10:03:00Z',
    }));

    expect(await screen.findAllByText('6')).not.toHaveLength(0);
    expect(getSnapshot).toHaveBeenCalledTimes(2);
  });
});
