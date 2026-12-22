import {
  ActionIcon,
  Alert,
  Badge,
  Button,
  Card,
  Group,
  Loader,
  Select,
  Stack,
  Table,
  Text,
  TextInput,
  Title,
  Tooltip,
} from '@mantine/core';
import { useEffect, useMemo, useState } from 'react';
import { AlertCircle, Copy, ExternalLink, FileAudio, FileText, FileVideo, Image as ImageIcon, Link2, RefreshCw, Search } from 'lucide-react';
import { ApiError } from '../api/client';
import { getLiveMediaStreamUrl, type LiveMediaItem } from '../api/liveMedia';
import type { MetadataStreamMeta } from '../api/metadataStream';
import { DEFAULT_PAGE_SIZE } from '../api/pagination';
import { useMetadataStream } from '../hooks/useMetadataStream';
import { PaginationControls } from './PaginationControls';

type TypeFilter = 'all' | 'media' | 'url' | 'image' | 'video' | 'audio' | 'document';

const typeColumnStyle = { width: 132, minWidth: 132 };

export function LiveMediaPage() {
  const [typeFilter, setTypeFilter] = useState<TypeFilter>('all');
  const [channelFilter, setChannelFilter] = useState<string | null>('all');
  const [textFilter, setTextFilter] = useState('');
  const [copiedKey, setCopiedKey] = useState<string | null>(null);
  const [page, setPage] = useState(1);
  const mediaStream = useMetadataStream<LiveMediaItem, MetadataStreamMeta>(getLiveMediaStreamUrl());
  const items = useMemo(() => dedupeLiveMedia(mediaStream.items), [mediaStream.items]);
  const filteredItems = useMemo(() => items.filter((item) => matchesFilters(
    item, channelFilter, typeFilter, textFilter,
  )), [items, channelFilter, typeFilter, textFilter]);
  const totalPages = Math.max(1, Math.ceil(filteredItems.length / DEFAULT_PAGE_SIZE));
  useEffect(() => {
    if (page > totalPages) {
      setPage(totalPages);
    }
  }, [page, totalPages]);
  const visibleItems = filteredItems.slice((page - 1) * DEFAULT_PAGE_SIZE, page * DEFAULT_PAGE_SIZE);
  const channelOptions = useMemo(() => {
    const channels = Array.from(
      new Set(items.map((item) => item.sourceChannelAlias).filter(Boolean) as string[]),
    ).sort();
    return [{ label: 'All channels', value: 'all' }, ...channels.map((value) => ({ label: value, value }))];
  }, [items]);

  return (
    <Stack gap="md">
      <Group justify="space-between" align="flex-start">
        <div>
          <Title order={2}>Live Media</Title>
          <Text c="dimmed">Browse media and URLs collected from channels you can view.</Text>
        </div>
        <Button
          variant="light"
          leftSection={<RefreshCw size={16} />}
          onClick={mediaStream.refresh}
          loading={mediaStream.loading}
        >
          Refresh
        </Button>
      </Group>

      {mediaStream.loading ? (
        <Group gap="xs">
          <Loader size="sm" />
          <Text size="sm" c="dimmed">Loading metadata… {items.length.toLocaleString('fi-FI')} items loaded</Text>
        </Group>
      ) : null}
      {mediaStream.error ? <LiveMediaError error={mediaStream.error} /> : null}
      {mediaStream.meta && !mediaStream.meta.enabled ? (
        <Alert color="yellow" variant="light" icon={<AlertCircle size={18} />}>
          Media storage is disabled.
        </Alert>
      ) : null}
      {mediaStream.meta?.detail ? (
        <Alert color={mediaStream.meta.enabled ? 'yellow' : 'red'} variant="light" icon={<AlertCircle size={18} />}>
          {mediaStream.meta.detail}
        </Alert>
      ) : null}

      <Card withBorder radius="sm">
        <Stack gap="md">
          <Group grow align="flex-end" className="field-row">
            <TextInput
              label="Filter"
              placeholder="Title, file, URL, sender, channel"
              leftSection={<Search size={16} />}
              value={textFilter}
              onChange={(event) => {
                setTextFilter(event.currentTarget.value);
                setPage(1);
              }}
            />
            <Select
              label="Type"
              value={typeFilter}
              data={[
                { label: 'All types', value: 'all' },
                { label: 'Media', value: 'media' },
                { label: 'URLs', value: 'url' },
                { label: 'Images', value: 'image' },
                { label: 'Videos', value: 'video' },
                { label: 'Audio', value: 'audio' },
                { label: 'Documents', value: 'document' },
              ]}
              onChange={(value) => {
                setTypeFilter((value ?? 'all') as TypeFilter);
                setPage(1);
              }}
              allowDeselect={false}
            />
            <Select
              label="Channel"
              value={channelFilter}
              data={channelOptions}
              onChange={(value) => {
                setChannelFilter(value);
                setPage(1);
              }}
              allowDeselect={false}
            />
          </Group>

          <Group gap="xs">
            <Badge variant="light">{filteredItems.length.toLocaleString('fi-FI')} matching</Badge>
            <Badge variant="light" color="gray">{items.length.toLocaleString('fi-FI')} accessible</Badge>
          </Group>
          <PaginationControls
            page={page}
            pageSize={DEFAULT_PAGE_SIZE}
            totalItems={filteredItems.length}
            hasMore={page < totalPages}
            loading={mediaStream.loading && items.length === 0}
            onPageChange={setPage}
          />

          <Table.ScrollContainer minWidth={1080} className="data-table">
            <Table striped highlightOnHover>
              <Table.Thead>
                <Table.Tr>
                  <Table.Th style={typeColumnStyle}>Type</Table.Th>
                  <Table.Th>Content</Table.Th>
                  <Table.Th>Source</Table.Th>
                  <Table.Th>Sender</Table.Th>
                  <Table.Th>Created</Table.Th>
                  <Table.Th>Expires</Table.Th>
                  <Table.Th>Open</Table.Th>
                </Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {visibleItems.length === 0 ? (
                  <Table.Tr>
                    <Table.Td colSpan={7}>
                      <Text c="dimmed">{mediaStream.loading ? 'Loading live media…' : 'No live media found.'}</Text>
                    </Table.Td>
                  </Table.Tr>
                ) : visibleItems.map((item) => (
                  <Table.Tr key={`${item.type}:${item.id}`}>
                    <Table.Td style={typeColumnStyle}><TypeCell item={item} /></Table.Td>
                    <Table.Td><ContentCell item={item} /></Table.Td>
                    <Table.Td><SourceCell item={item} /></Table.Td>
                    <Table.Td>{item.sourceSender || '-'}</Table.Td>
                    <Table.Td>{formatDateTime(item.createdAt)}</Table.Td>
                    <Table.Td>{formatDateTime(item.expiresAt)}</Table.Td>
                    <Table.Td>
                      <ItemActions
                        item={item}
                        copied={copiedKey === itemKey(item)}
                        onCopy={() => copyItem(item)}
                      />
                    </Table.Td>
                  </Table.Tr>
                ))}
              </Table.Tbody>
            </Table>
          </Table.ScrollContainer>

          <MediaCards
            items={visibleItems}
            copiedKey={copiedKey}
            onCopy={copyItem}
            loading={mediaStream.loading && items.length === 0}
          />
        </Stack>
      </Card>
    </Stack>
  );

  async function copyItem(item: LiveMediaItem) {
    const value = copyValue(item);
    if (!value) {
      return;
    }
    await navigator.clipboard.writeText(value);
    setCopiedKey(itemKey(item));
    window.setTimeout(() => setCopiedKey((current) => current === itemKey(item) ? null : current), 1500);
  }
}

function TypeCell({ item }: { item: LiveMediaItem }) {
  if (item.type === 'url') {
    return (
      <Group gap="xs" wrap="nowrap" style={{ flexShrink: 0 }}>
        <Link2 size={18} />
        <Badge variant="light" style={{ whiteSpace: 'nowrap' }}>{item.provider || 'Web'}</Badge>
      </Group>
    );
  }
  const Icon = item.mediaType === 'image'
    ? ImageIcon
    : item.mediaType === 'video'
      ? FileVideo
      : item.mediaType === 'audio'
        ? FileAudio
        : FileText;
  return (
    <Group gap="xs" wrap="nowrap" style={{ flexShrink: 0 }}>
      <Icon size={18} />
      <Badge variant="light" style={{ whiteSpace: 'nowrap' }}>{item.mediaType || 'media'}</Badge>
    </Group>
  );
}

function ContentCell({ item }: { item: LiveMediaItem }) {
  if (item.type === 'url') {
    return (
      <Stack gap={1}>
        <Text fw={700}>{item.title || item.url}</Text>
        {item.description ? <Text size="xs" c="dimmed" lineClamp={2}>{item.description}</Text> : null}
        <Text size="xs" c="dimmed" lineClamp={1}>{item.url}</Text>
        <Group gap="xs">
          {item.author ? <Badge variant="light" color="gray">{item.author}</Badge> : null}
          {item.duration ? <Badge variant="light" color="gray">{formatDuration(item.duration)}</Badge> : null}
          {item.viewCount != null ? <Badge variant="light" color="gray">{item.viewCount.toLocaleString('fi-FI')} views</Badge> : null}
        </Group>
      </Stack>
    );
  }
  return (
    <Group gap="sm" wrap="nowrap">
      {item.mediaType === 'image' && item.shortCode ? (
        <img
          src={shortPath(item)}
          alt=""
          loading="lazy"
          style={{ width: 46, height: 46, objectFit: 'cover', borderRadius: 4 }}
        />
      ) : null}
      <Stack gap={1}>
        <Text fw={700}>{item.originalFileName || item.id}</Text>
        <Text size="xs" c="dimmed">{item.contentType || '-'}</Text>
        <Text size="xs" c="dimmed">{formatBytes(item.sizeBytes)}</Text>
      </Stack>
    </Group>
  );
}

function SourceCell({ item }: { item: LiveMediaItem }) {
  return (
    <Stack gap={1}>
      <Text>{item.sourceChannelAlias || item.sourceChannelName || '-'}</Text>
      <Text size="xs" c="dimmed">{[item.sourceProtocol, item.sourceNetwork].filter(Boolean).join(' / ') || '-'}</Text>
    </Stack>
  );
}

function MediaCards({
  items,
  copiedKey,
  onCopy,
  loading,
}: {
  items: LiveMediaItem[];
  copiedKey: string | null;
  onCopy: (item: LiveMediaItem) => void;
  loading: boolean;
}) {
  if (items.length === 0) {
    return (
      <Stack gap="sm" className="data-cards">
        <Card withBorder radius="sm">
          <Text c="dimmed">{loading ? 'Loading live media…' : 'No live media found.'}</Text>
        </Card>
      </Stack>
    );
  }

  return (
    <Stack gap="sm" className="data-cards">
      {items.map((item) => (
        <Card withBorder radius="sm" key={`${item.type}:${item.id}`}>
          <Stack gap="xs">
            <TypeCell item={item} />
            <Stack gap={2} className="info-row">
              <Text size="xs" c="dimmed" fw={600}>Content</Text>
              <ContentCell item={item} />
            </Stack>
            <Stack gap={2} className="info-row">
              <Text size="xs" c="dimmed" fw={600}>Source</Text>
              <SourceCell item={item} />
            </Stack>
            <InfoLine label="Sender" value={item.sourceSender || '-'} />
            <InfoLine label="Created" value={formatDateTime(item.createdAt)} />
            <InfoLine label="Expires" value={formatDateTime(item.expiresAt)} />
            <ItemActions
              item={item}
              touch
              copied={copiedKey === itemKey(item)}
              onCopy={() => onCopy(item)}
            />
          </Stack>
        </Card>
      ))}
    </Stack>
  );
}

function ItemActions({
  item,
  copied,
  onCopy,
  touch,
}: {
  item: LiveMediaItem;
  copied: boolean;
  onCopy: () => void;
  touch?: boolean;
}) {
  const href = itemHref(item);
  const value = copyValue(item);

  return (
    <Group gap="xs" wrap="nowrap" className={touch ? 'action-row' : undefined}>
      {href ? (
        <Tooltip label="Open">
          <ActionIcon
            component="a"
            href={href}
            target="_blank"
            rel="noreferrer"
            variant="light"
            size={touch ? 'lg' : undefined}
            aria-label="Open item"
          >
            <ExternalLink size={touch ? 20 : 16} />
          </ActionIcon>
        </Tooltip>
      ) : null}
      {value ? (
        <Tooltip label={copied ? 'Copied' : 'Copy link'}>
          <ActionIcon
            variant="light"
            size={touch ? 'lg' : undefined}
            aria-label="Copy link"
            onClick={onCopy}
          >
            <Copy size={touch ? 20 : 16} />
          </ActionIcon>
        </Tooltip>
      ) : null}
    </Group>
  );
}

function InfoLine({ label, value }: { label: string; value: string }) {
  return (
    <Group justify="space-between" gap="sm" wrap="nowrap" className="info-row">
      <Text size="xs" c="dimmed" fw={600}>{label}</Text>
      <Text size="sm" ta="right" className="info-value">{value || '-'}</Text>
    </Group>
  );
}

function LiveMediaError({ error }: { error: Error }) {
  const apiError = error instanceof ApiError ? error : null;
  return (
    <Alert color="red" variant="light" icon={<AlertCircle size={18} />}>
      <Text fw={700}>Could not load live media</Text>
      <Text>{apiError?.message || error.message}</Text>
      {apiError?.detail ? <Text size="sm">{apiError.detail}</Text> : null}
    </Alert>
  );
}

function itemKey(item: LiveMediaItem) {
  return `${item.type}:${item.id}`;
}

function itemHref(item: LiveMediaItem) {
  if (item.type === 'url') {
    return item.url || undefined;
  }
  return item.shortCode ? shortPath(item) : undefined;
}

function copyValue(item: LiveMediaItem) {
  if (item.type === 'url') {
    return item.url || undefined;
  }
  return item.shortCode ? `${window.location.origin}${shortPath(item)}` : undefined;
}

function shortPath(item: LiveMediaItem) {
  return `/m/${item.shortCode}`;
}

function dedupeLiveMedia(items: LiveMediaItem[]): LiveMediaItem[] {
  const byKey = new Map<string, LiveMediaItem>();
  items.forEach((item) => byKey.set(itemKey(item), item));
  return Array.from(byKey.values()).sort((left, right) => {
    const dateOrder = compareCreatedAt(left.createdAt, right.createdAt);
    if (dateOrder !== 0) {
      return dateOrder;
    }
    return itemKey(left).localeCompare(itemKey(right));
  });
}

function matchesFilters(
  item: LiveMediaItem,
  channel: string | null,
  type: TypeFilter,
  query: string,
): boolean {
  if (channel && channel !== 'all' && channel !== item.sourceChannelAlias) {
    return false;
  }
  if (type !== 'all') {
    const matchesType = type === 'media' || type === 'url'
      ? item.type === type
      : item.mediaType === type;
    if (!matchesType) {
      return false;
    }
  }
  const normalizedQuery = query.trim().toLowerCase();
  if (!normalizedQuery) {
    return true;
  }
  return [
    item.originalFileName,
    item.contentType,
    item.url,
    item.title,
    item.description,
    item.author,
    item.provider,
    item.sourceSender,
    item.sourceChannelAlias,
    item.sourceChannelName,
    item.sourceNetwork,
    item.sourceProtocol,
  ].some((value) => value?.toLowerCase().includes(normalizedQuery));
}

function compareCreatedAt(left: string | null, right: string | null): number {
  if (left === right) {
    return 0;
  }
  if (!left) {
    return 1;
  }
  if (!right) {
    return -1;
  }
  return left < right ? 1 : -1;
}

function formatBytes(value: number | null | undefined) {
  if (value == null || !Number.isFinite(value) || value < 0) {
    return '-';
  }
  if (value < 1024) {
    return `${value} B`;
  }
  const units = ['KB', 'MB', 'GB'];
  let size = value / 1024;
  let unitIndex = 0;
  while (size >= 1024 && unitIndex < units.length - 1) {
    size /= 1024;
    unitIndex += 1;
  }
  return `${size.toLocaleString('fi-FI', { maximumFractionDigits: 1 })} ${units[unitIndex]}`;
}

function formatDateTime(value: string | null | undefined) {
  if (!value) {
    return '-';
  }
  return new Date(value).toLocaleString('fi-FI', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  });
}

function formatDuration(value: string) {
  const match = value.match(/^PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?$/);
  if (!match) {
    return value;
  }
  const hours = Number(match[1] ?? 0);
  const minutes = Number(match[2] ?? 0);
  const seconds = Number(match[3] ?? 0);
  if (hours > 0) {
    return `${hours}:${String(minutes).padStart(2, '0')}:${String(seconds).padStart(2, '0')}`;
  }
  return `${minutes}:${String(seconds).padStart(2, '0')}`;
}
