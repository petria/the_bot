import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import * as statsApi from '../api/adminMcpStats';
import { renderPage } from '../test/pageTestUtils';
import { AdminMcpStatsPage } from './AdminMcpStatsPage';

const snapshot: statsApi.McpStats = {
  range: '24h', generatedAt: '2026-12-26T12:00:00Z', skippedEntries: 0,
  totals: { success: 3, error: 1, denied: 1 },
  buckets: [{ start: '2026-12-26T11:00:00Z', success: 3, error: 1, denied: 1 }],
  tools: [{ name: 'topCounts.get', success: 3, error: 1, denied: 1 }],
  tokens: [{ id: 'token-1', name: 'reader', active: true, lastUsedAt: 1798286400000,
    success: 3, error: 1, denied: 1 }],
};

describe('AdminMcpStatsPage', () => {
  it('shows usage and changes range without automatic polling', async () => {
    const fetchStats = vi.spyOn(statsApi, 'getMcpStats').mockResolvedValue(snapshot);
    const user = userEvent.setup();
    renderPage(<AdminMcpStatsPage />);

    expect(await screen.findByText('topCounts.get')).toBeInTheDocument();
    expect(screen.getByText('reader')).toBeInTheDocument();
    expect(fetchStats).toHaveBeenCalledWith('24h');
    await user.selectOptions(screen.getByLabelText('Time range'), '7d');
    await waitFor(() => expect(fetchStats).toHaveBeenCalledWith('7d'));
    expect(fetchStats).toHaveBeenCalledTimes(2);
    await user.selectOptions(screen.getByLabelText('Time range'), '24h');
    await waitFor(() => expect(fetchStats).toHaveBeenCalledTimes(3));
  });

  it('supports manual refresh and empty data', async () => {
    const fetchStats = vi.spyOn(statsApi, 'getMcpStats').mockResolvedValue({
      ...snapshot, totals: { success: 0, error: 0, denied: 0 }, tools: [], tokens: [], buckets: [],
    });
    const user = userEvent.setup();
    renderPage(<AdminMcpStatsPage />);

    expect(await screen.findByText(/No MCP tool activity/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Refresh' }));
    await waitFor(() => expect(fetchStats).toHaveBeenCalledTimes(2));
  });

  it('shows a loading failure', async () => {
    vi.spyOn(statsApi, 'getMcpStats').mockRejectedValue(new Error('unavailable'));
    renderPage(<AdminMcpStatsPage />);
    expect(await screen.findByText(/Could not load MCP statistics/)).toBeInTheDocument();
  });
});
