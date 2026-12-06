import { Alert, Anchor, Button, FileButton, Group, NativeSelect, Paper, Stack, Text, Textarea, TextInput, Title } from '@mantine/core';
import { useMutation, useQuery } from '@tanstack/react-query';
import { Upload } from 'lucide-react';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '../api/client';
import { getUploadOptions, uploadMedia } from '../api/mediaUploads';

const fileTypes = '.jpg,.jpeg,.png,.gif,.webp,.mp4,.m4v,.webm,.mov,.mp3,.m4a,.ogg,.opus,.wav,.pdf';

function isImage(file: File | null) {
  return file != null && (/^image\//.test(file.type) || /\.(jpe?g|png|gif|webp)$/i.test(file.name));
}

export function MediaUploadPage() {
  const options = useQuery({ queryKey: ['media-upload-options'], queryFn: getUploadOptions, retry: false });
  const upload = useMutation({ mutationFn: ({ file, channel, caption }: { file: File; channel: string; caption: string }) =>
    uploadMedia(file, channel, caption) });
  const resetPicker = useRef<() => void>(null);
  const [file, setFile] = useState<File | null>(null);
  const [channel, setChannel] = useState('');
  const [caption, setCaption] = useState('');
  const [dragging, setDragging] = useState(false);
  const [selectionError, setSelectionError] = useState('');
  const [copyStatus, setCopyStatus] = useState('');
  const config = options.data;
  const enabled = config?.enabled === true;
  const maxBytes = config?.maxBytes;
  const fileTooLarge = file != null && maxBytes != null && file.size > maxBytes;
  const channelAvailable = !channel || config?.channels.some((item) => item.alias === channel);
  const result = upload.data;
  const { reset, isPending } = upload;

  const choose = useCallback((candidate: File) => {
    reset();
    setCopyStatus('');
    setCaption('');
    setSelectionError('');
    setFile(candidate);
  }, [reset]);

  useEffect(() => {
    if (!enabled || isPending) {
      return;
    }
    function onPaste(event: ClipboardEvent) {
      const file = Array.from(event.clipboardData?.files ?? []).find((item) => item.type.startsWith('image/'))
        ?? Array.from(event.clipboardData?.items ?? []).find((item) =>
          item.kind === 'file' && item.type.startsWith('image/'))?.getAsFile();
      if (file) {
        event.preventDefault();
        choose(file);
      }
    }
    window.addEventListener('paste', onPaste);
    return () => window.removeEventListener('paste', onPaste);
  }, [enabled, isPending, choose]);

  async function copyLink(url: string) {
    try {
      await navigator.clipboard.writeText(url);
      setCopyStatus('Link copied.');
    } catch {
      setCopyStatus('Select the link and copy it manually.');
    }
  }

  function submit() {
    if (!file || !enabled || file.size === 0 || fileTooLarge || !channelAvailable || isPending) {
      return;
    }
    setCopyStatus('');
    upload.mutate({ file, channel, caption: channel && isImage(file) ? caption : '' });
  }

  return (
    <Stack gap="md">
      <Title order={2}>Media Upload</Title>
      {options.isLoading && <Text>Loading media storage settings…</Text>}
      {options.isError && <Alert color="red">Could not load media storage settings. <Button variant="subtle" onClick={() => options.refetch()}>Retry</Button></Alert>}
      {config && !enabled && <Alert color="yellow">Media storage is disabled.</Alert>}
      {config?.enabled && (
        <>
          <Paper withBorder p="xl" radius="md" bg={dragging ? 'var(--mantine-color-default-hover)' : undefined}
            style={{ borderStyle: 'dashed' }}
            onDragOver={(event) => {
              if (Array.from(event.dataTransfer.types).includes('Files')) {
                event.preventDefault();
                if (!isPending) setDragging(true);
              }
            }}
            onDragLeave={(event) => {
              if (!event.currentTarget.contains(event.relatedTarget as Node | null)) setDragging(false);
            }}
            onDrop={(event) => {
              event.preventDefault();
              setDragging(false);
              if (isPending) return;
              const files = event.dataTransfer.files;
              if (files.length === 1) choose(files[0]);
              else if (files.length > 1) setSelectionError('Choose one file at a time.');
            }}>
            <Stack align="center" gap="xs">
              <Upload aria-hidden="true" size={24} />
              <Text fw={600}>Paste an image or drop a file</Text>
              <Text size="sm" c="dimmed" ta="center">
                Images, video, audio, and PDF. Up to {(config.maxBytes / 1024 ** 2).toLocaleString()} MB per upload.
              </Text>
              <FileButton resetRef={resetPicker} onChange={(picked) => picked && choose(picked)} accept={fileTypes}
                inputProps={{ 'aria-label': 'Choose a file' }}>
                {(props) => <Button {...props} variant="light" disabled={isPending}>Choose a file</Button>}
              </FileButton>
            </Stack>
          </Paper>

          {selectionError && <Alert color="red">{selectionError}</Alert>}
          {file && (
            <Group justify="space-between">
              <Text fw={500} style={{ overflowWrap: 'anywhere' }}>{file.name}</Text>
              <Button variant="subtle" disabled={isPending} onClick={() => {
                setFile(null);
                setCaption('');
                setSelectionError('');
                resetPicker.current?.();
              }}>Remove file</Button>
            </Group>
          )}
          {fileTooLarge && <Alert color="red">The file exceeds the upload size limit.</Alert>}
          {file?.size === 0 && <Alert color="red">The file is empty.</Alert>}
          <NativeSelect label="Announce to channel" value={channel}
            data={[{ value: '', label: 'No announcement' }, ...config.channels.map((item) => ({
              value: item.alias, label: item.label,
            }))]}
            disabled={isPending || (!config.channels.length && !channel)}
            onChange={(event) => setChannel(event.currentTarget.value)} />
          {!config.channelsAvailable && <Text size="sm" c="dimmed">Channels are unavailable. You can still upload and copy the link.</Text>}
          {!channelAvailable && <Alert color="yellow">The selected channel is unavailable. Select another channel or choose no announcement.</Alert>}
          {channel && isImage(file) && (
            <Textarea label="Image caption" placeholder="Optional" value={caption} maxLength={1000}
              onChange={(event) => setCaption(event.currentTarget.value)} disabled={isPending} />
          )}
          <Text size="sm" c="dimmed">Anyone with the link can open the file until it expires.</Text>
          <Group>
            <Button onClick={submit} loading={isPending} disabled={!file || !file.size || fileTooLarge || !channelAvailable || !!result}>
              {channel ? 'Upload and announce' : 'Upload'}
            </Button>
          </Group>
        </>
      )}

      {upload.isError && (
        <Alert color="red">
          {upload.error instanceof ApiError && upload.error.status === 413 ? 'The file exceeds the upload size limit.' : upload.error.message}
        </Alert>
      )}
      {result && (
        <Paper withBorder p="md" radius="md">
          <Stack gap="sm">
            {result.announcement === 'sent' && <Alert color="green">Announced to the selected channel.</Alert>}
            {result.announcement === 'failed' && <Alert color="yellow">The file was saved, but the channel announcement could not be confirmed.</Alert>}
            <TextInput label="Shareable link" value={result.url} readOnly onFocus={(event) => event.currentTarget.select()} />
            {result.expiresAt && <Text size="sm" c="dimmed">Expires {new Date(result.expiresAt).toLocaleString()}.</Text>}
            <Group>
              <Button variant="light" onClick={() => copyLink(result.url)}>Copy link</Button>
              <Anchor href={result.url} target="_blank" rel="noreferrer">Open file</Anchor>
              <Text size="sm" role="status">{copyStatus}</Text>
            </Group>
          </Stack>
        </Paper>
      )}
    </Stack>
  );
}
