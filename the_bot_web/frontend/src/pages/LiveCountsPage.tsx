import {
  Alert,
  Badge,
  Card,
  Group,
  Loader,
  NativeSelect,
  SimpleGrid,
  Stack,
  Table,
  Text,
  Title,
} from '@mantine/core';
import { useQuery } from '@tanstack/react-query';
import { AlertCircle } from 'lucide-react';
import { useEffect, useMemo, useState } from 'react';
import { ApiError } from '../api/client';
import {
  getLiveCountsSnapshot,
  getLiveCountsStreamUrl,
  type GeneratedPageResponse,
  type LiveCountCounterOption,
  type LiveCountsSnapshot,
} from '../api/generatedPages';

interface LiveCountsPageProps {
  page: GeneratedPageResponse;
  id: string;
  token: string;
}

export function LiveCountsPage({ page, id, token }: LiveCountsPageProps) {
  const props = page.props || {};
  const network = stringValue(props.network);
  const initialCounterKey = stringValue(props.counterKey);
  const counterOptions = useMemo(
    () => normalizeCounterOptions(props.counters, initialCounterKey, stringValue(props.counterName)),
    [props.counters, initialCounterKey, props.counterName],
  );
  const [selectedCounterKey, setSelectedCounterKey] = useState(initialCounterKey);
  const [streamSnapshot, setStreamSnapshot] = useState<LiveCountsSnapshot | null>(null);
  const [streamConnected, setStreamConnected] = useState(false);
  const [streamError, setStreamError] = useState<string | null>(null);

  useEffect(() => {
    setSelectedCounterKey(initialCounterKey);
  }, [id, token, network, initialCounterKey]);

  const selectedCounter =
    counterOptions.find((option) => option.key === selectedCounterKey) || counterOptions[0];
  const counterName = selectedCounter?.name || selectedCounter?.prettyName || selectedCounterKey;

  const snapshotQuery = useQuery({
    queryKey: ['live-counts-snapshot', id, token, network, selectedCounterKey],
    queryFn: () => getLiveCountsSnapshot(id, token, selectedCounterKey),
    enabled: Boolean(id && token && network && selectedCounterKey),
    retry: false,
    staleTime: Infinity,
    refetchOnMount: false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });

  useEffect(() => {
    setStreamSnapshot(null);
    setStreamConnected(false);
    setStreamError(null);
  }, [id, token, network, selectedCounterKey]);

  useEffect(() => {
    if (!id || !token || !network || !selectedCounterKey) {
      return;
    }
    let closed = false;
    const source = new EventSource(getLiveCountsStreamUrl(id, token, selectedCounterKey));
    source.onopen = () => {
      if (closed) {
        return;
      }
      setStreamConnected(true);
      setStreamError(null);
    };
    source.addEventListener('snapshot', (messageEvent) => {
      if (closed || !messageEvent.data) {
        return;
      }
      try {
        const parsed = JSON.parse(messageEvent.data) as LiveCountsSnapshot;
        if (!parsed || typeof parsed !== 'object') {
          throw new Error('Empty snapshot');
        }
        if (!sameScope(parsed, network, selectedCounterKey)) {
          throw new Error('Snapshot scope does not match this page');
        }
        setStreamSnapshot(normalizeSnapshot(parsed));
        setStreamError(null);
      } catch {
        setStreamError('Live counts stream returned an unreadable snapshot.');
      }
    });
    source.onerror = () => {
      if (closed) {
        return;
      }
      setStreamConnected(false);
      setStreamError('Live counts stream disconnected; reconnecting...');
    };
    return () => {
      closed = true;
      source.close();
      setStreamConnected(false);
    };
  }, [id, token, network, selectedCounterKey]);

  const querySnapshot = snapshotQuery.data && sameScope(snapshotQuery.data, network, selectedCounterKey)
    ? snapshotQuery.data
    : undefined;
  const currentStreamSnapshot = streamSnapshot && sameScope(streamSnapshot, network, selectedCounterKey)
    ? streamSnapshot
    : null;
  const snapshot = currentStreamSnapshot && isSameOrNewer(currentStreamSnapshot, querySnapshot)
    ? currentStreamSnapshot
    : querySnapshot || currentStreamSnapshot;
  const rows = snapshot?.rows || [];

  return (
    <Stack gap="md">
      <Group justify="space-between" align="flex-start" gap="sm" wrap="wrap">
        <div>
          <Title order={1}>{page.title}</Title>
          <Text c="dimmed">{network} / all channels</Text>
        </div>
        <Badge color={streamConnected ? 'green' : 'yellow'} variant="light">
          {streamConnected ? 'Live' : streamError ? 'Reconnecting' : 'Connecting'}
        </Badge>
      </Group>

      <NativeSelect
        label="Counter"
        data={counterOptions.map((option) => ({
          value: option.key,
          label: option.prettyName || option.name || option.key,
        }))}
        value={selectedCounterKey}
        onChange={(event) => setSelectedCounterKey(event.currentTarget.value)}
        disabled={counterOptions.length === 0}
      />

      {!id || !token ? (
        <Alert color="red" icon={<AlertCircle size={18} />}>
          Generated page token is missing.
        </Alert>
      ) : null}
      {!snapshot && snapshotQuery.isLoading ? <Loader /> : null}
      {!snapshot && snapshotQuery.isError ? <LiveCountsError error={snapshotQuery.error} /> : null}
      {streamError ? (
        <Alert color="yellow" icon={<AlertCircle size={18} />}>
          <Text fw={700}>{streamError}</Text>
        </Alert>
      ) : null}

      {snapshot ? (
        <>
          <Card withBorder radius="sm">
            <SimpleGrid cols={{ base: 2, sm: 4 }} spacing="sm">
              <InfoValue label="Total count" value={formatCount(snapshot.totalCount)} />
              <InfoValue label="Nicks" value={formatCount(snapshot.nickCount)} />
              <InfoValue label="Updated" value={formatDateTime(snapshot.updatedAt)} />
              <InfoValue label="Expires" value={formatDateTime(page.expiresAt)} />
            </SimpleGrid>
          </Card>

          {rows.length === 0 ? (
            <Alert color="blue">No {counterName} counts recorded for this network.</Alert>
          ) : (
            <>
              <Table.ScrollContainer minWidth={520} className="generated-counts-table-scroll">
                <Table striped highlightOnHover className="generated-counts-table">
                  <Table.Thead>
                    <Table.Tr>
                      <Table.Th className="generated-rank-cell">Rank</Table.Th>
                      <Table.Th>Nick</Table.Th>
                      <Table.Th className="generated-count-cell">Count</Table.Th>
                    </Table.Tr>
                  </Table.Thead>
                  <Table.Tbody>
                    {rows.map((row, index) => (
                      <Table.Tr key={`${row.nick}-${row.rank || index}`}>
                        <Table.Td className="generated-rank-cell">{row.rank || index + 1}</Table.Td>
                        <Table.Td>
                          <Text fw={600} className="generated-nick">{row.nick}</Text>
                        </Table.Td>
                        <Table.Td className="generated-count-cell">
                          {formatCount(row.value)}
                        </Table.Td>
                      </Table.Tr>
                    ))}
                  </Table.Tbody>
                </Table>
              </Table.ScrollContainer>

              <Stack gap="xs" className="generated-counts-cards">
                {rows.map((row, index) => (
                  <Card withBorder radius="sm" key={`${row.nick}-${row.rank || index}`}>
                    <Group justify="space-between" gap="sm" wrap="nowrap">
                      <Group gap="sm" wrap="nowrap">
                        <Badge variant="light">#{row.rank || index + 1}</Badge>
                        <Text fw={700} className="generated-nick">{row.nick}</Text>
                      </Group>
                      <Text fw={700}>{formatCount(row.value)}</Text>
                    </Group>
                  </Card>
                ))}
              </Stack>
            </>
          )}
        </>
      ) : null}
    </Stack>
  );
}

function normalizeCounterOptions(
  value: unknown,
  initialCounterKey: string,
  initialCounterName: string,
): LiveCountCounterOption[] {
  const options = Array.isArray(value)
    ? value.flatMap((item): LiveCountCounterOption[] => {
      if (!item || typeof item !== 'object') {
        return [];
      }
      const option = item as Record<string, unknown>;
      const key = stringValue(option.key);
      if (!key) {
        return [];
      }
      return [{
        key,
        name: stringValue(option.name) || key,
        prettyName: stringValue(option.prettyName) || stringValue(option.name) || key,
      }];
    })
    : [];
  if (options.length > 0) {
    return options;
  }
  if (!initialCounterKey) {
    return [];
  }
  return [{
    key: initialCounterKey,
    name: initialCounterName || initialCounterKey,
    prettyName: initialCounterName || initialCounterKey,
  }];
}

function sameScope(snapshot: LiveCountsSnapshot, network: string, counterKey: string) {
  return stringValue(snapshot.network).toLowerCase() === network.toLowerCase()
    && stringValue(snapshot.counterKey).toUpperCase() === counterKey.toUpperCase();
}

function normalizeSnapshot(snapshot: LiveCountsSnapshot): LiveCountsSnapshot {
  const rows = Array.isArray(snapshot.rows) ? snapshot.rows : [];
  return {
    ...snapshot,
    totalCount: numberValue(snapshot.totalCount),
    nickCount: numberValue(snapshot.nickCount),
    rows: rows.map((row) => ({
      rank: numberValue(row.rank),
      nick: stringValue(row.nick),
      value: numberValue(row.value),
    })),
  };
}

function isSameOrNewer(candidate: LiveCountsSnapshot, current?: LiveCountsSnapshot) {
  if (!current) {
    return true;
  }
  const candidateTime = Date.parse(candidate.updatedAt);
  const currentTime = Date.parse(current.updatedAt);
  if (Number.isNaN(candidateTime) || Number.isNaN(currentTime)) {
    return true;
  }
  return candidateTime >= currentTime;
}

function InfoValue({ label, value }: { label: string; value: string }) {
  return (
    <div className="info-item">
      <Text size="xs" c="dimmed" fw={600}>{label}</Text>
      <Text fw={700} className="info-value">{value}</Text>
    </div>
  );
}

function LiveCountsError({ error }: { error: Error | null }) {
  const apiError = error instanceof ApiError ? error : null;
  return (
    <Alert color="red" icon={<AlertCircle size={18} />}>
      <Text fw={700}>
        {apiError?.status === 404
          ? 'Link not found or expired'
          : apiError?.message || 'Could not load live counts.'}
      </Text>
      {apiError?.status === 404 ? (
        <Text size="sm" mt={4}>The shared bot page does not exist, has expired, or is no longer available.</Text>
      ) : null}
    </Alert>
  );
}

function stringValue(value: unknown) {
  return typeof value === 'string' ? value : '';
}

function numberValue(value: unknown) {
  return typeof value === 'number' && Number.isFinite(value) ? value : 0;
}

function formatCount(value: number) {
  return value.toLocaleString('fi-FI');
}

function formatDateTime(value: string | null | undefined) {
  if (!value) {
    return '-';
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return '-';
  }
  return new Intl.DateTimeFormat('fi-FI', {
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  }).format(date);
}
