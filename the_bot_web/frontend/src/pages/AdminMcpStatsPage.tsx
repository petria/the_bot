import { Alert, Badge, Button, Card, Group, Loader, NativeSelect, SimpleGrid, Stack, Table, Text, Title } from '@mantine/core';
import { useQuery } from '@tanstack/react-query';
import { RefreshCw } from 'lucide-react';
import { useState } from 'react';
import { getMcpStats, type McpCounts, type McpStatsRange } from '../api/adminMcpStats';

const sum = (count: McpCounts) => count.success + count.error + count.denied;

export function AdminMcpStatsPage() {
  const [range, setRange] = useState<McpStatsRange>('24h');
  const query = useQuery({
    queryKey: ['admin-mcp-stats', range],
    queryFn: () => getMcpStats(range),
    retry: false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
    refetchOnMount: false,
    staleTime: Infinity,
  });
  const data = query.data;

  return (
    <Stack gap="md">
      <Group justify="space-between" align="flex-end">
        <div>
          <Title order={2}>MCP Statistics</Title>
          <Text c="dimmed">Tool usage and token activity from this server's audit log.</Text>
        </div>
        <Group align="flex-end">
          <NativeSelect label="Time range" value={range}
            data={[{ value: '24h', label: '24 hours' }, { value: '7d', label: '7 days' }, { value: '30d', label: '30 days' }]}
            onChange={(event) => setRange(event.currentTarget.value as McpStatsRange)} />
          <Button variant="light" leftSection={<RefreshCw size={16} />} loading={query.isFetching}
            onClick={() => query.refetch()}>Refresh</Button>
        </Group>
      </Group>

      {query.isLoading && <Loader />}
      {query.isError && <Alert color="red">Could not load MCP statistics. Try refreshing the page.</Alert>}
      {data && <>
        <SimpleGrid cols={{ base: 2, sm: 4 }}>
          <Stat label="Tool calls" value={sum(data.totals)} />
          <Stat label="Successful" value={data.totals.success} />
          <Stat label="Errors" value={data.totals.error} />
          <Stat label="Scope denials" value={data.totals.denied} />
        </SimpleGrid>
        {data.skippedEntries > 0 && <Alert color="yellow">
          {data.skippedEntries} unreadable audit {data.skippedEntries === 1 ? 'entry was' : 'entries were'} skipped.
        </Alert>}
        {sum(data.totals) === 0 && <Alert color="blue">No MCP tool activity in this time range.</Alert>}

        <Card withBorder>
          <Title order={3} mb="sm">Tool calls over time (UTC)</Title>
          <Table.ScrollContainer minWidth={560}>
            <Table striped>
              <Table.Thead><Table.Tr><Table.Th>Period</Table.Th><Table.Th>Activity</Table.Th><Table.Th>Success</Table.Th><Table.Th>Errors</Table.Th><Table.Th>Denials</Table.Th></Table.Tr></Table.Thead>
              <Table.Tbody>{data.buckets.map((bucket) => (
                <Table.Tr key={bucket.start}>
                  <Table.Td>{bucket.start.slice(0, range === '24h' ? 16 : 10)}</Table.Td>
                  <Table.Td><ActivityBar counts={bucket} max={Math.max(1, ...data.buckets.map(sum))} /></Table.Td>
                  <Table.Td>{bucket.success}</Table.Td><Table.Td>{bucket.error}</Table.Td><Table.Td>{bucket.denied}</Table.Td>
                </Table.Tr>
              ))}</Table.Tbody>
            </Table>
          </Table.ScrollContainer>
        </Card>

        <Card withBorder>
          <Title order={3} mb="sm">Top tools</Title>
          <Table.ScrollContainer minWidth={500}>
            <Table striped>
              <Table.Thead><Table.Tr><Table.Th>Tool</Table.Th><Table.Th>Calls</Table.Th><Table.Th>Success</Table.Th><Table.Th>Errors</Table.Th><Table.Th>Denials</Table.Th></Table.Tr></Table.Thead>
              <Table.Tbody>{data.tools.map((tool) => <Table.Tr key={tool.name}>
                <Table.Td>{tool.name}</Table.Td><Table.Td>{sum(tool)}</Table.Td>
                <Table.Td>{tool.success}</Table.Td><Table.Td>{tool.error}</Table.Td><Table.Td>{tool.denied}</Table.Td>
              </Table.Tr>)}</Table.Tbody>
            </Table>
          </Table.ScrollContainer>
        </Card>

        <Card withBorder>
          <Title order={3} mb="xs">Token activity</Title>
          <Text size="sm" c="dimmed" mb="sm">Active means the token is not expired or revoked; it does not mean a client is connected.</Text>
          <Table.ScrollContainer minWidth={650}>
            <Table striped>
              <Table.Thead><Table.Tr><Table.Th>Token</Table.Th><Table.Th>Status</Table.Th><Table.Th>Last used (UTC)</Table.Th><Table.Th>Calls</Table.Th><Table.Th>Errors</Table.Th><Table.Th>Denials</Table.Th></Table.Tr></Table.Thead>
              <Table.Tbody>{data.tokens.map((token) => <Table.Tr key={token.id}>
                <Table.Td>{token.name}</Table.Td>
                <Table.Td><Badge color={token.active ? 'green' : 'gray'}>{token.active ? 'Active' : 'Inactive'}</Badge></Table.Td>
                <Table.Td>{token.lastUsedAt ? new Date(token.lastUsedAt).toISOString().slice(0, 16) : 'Never'}</Table.Td>
                <Table.Td>{sum(token)}</Table.Td><Table.Td>{token.error}</Table.Td><Table.Td>{token.denied}</Table.Td>
              </Table.Tr>)}</Table.Tbody>
            </Table>
          </Table.ScrollContainer>
        </Card>
        <Text size="xs" c="dimmed">Generated {data.generatedAt}. Counts cover recorded tool calls and scope denials, not authentication failures.</Text>
      </>}
    </Stack>
  );
}

function Stat({ label, value }: { label: string; value: number }) {
  return <Card withBorder><Text size="sm" c="dimmed">{label}</Text><Text size="xl" fw={700}>{value}</Text></Card>;
}

function ActivityBar({ counts, max }: { counts: McpCounts; max: number }) {
  return <div aria-label={`${sum(counts)} calls`} style={{ display: 'flex', height: 12, width: '100%', background: 'var(--mantine-color-gray-2)' }}>
    <div style={{ width: `${counts.success / max * 100}%`, background: 'var(--mantine-color-green-6)' }} />
    <div style={{ width: `${counts.error / max * 100}%`, background: 'var(--mantine-color-red-6)' }} />
    <div style={{ width: `${counts.denied / max * 100}%`, background: 'var(--mantine-color-yellow-6)' }} />
  </div>;
}
