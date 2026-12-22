import { useCallback, useEffect, useState } from 'react';
import type {
  MetadataStreamComplete,
  MetadataStreamError,
  MetadataStreamMeta,
} from '../api/metadataStream';

export type MetadataStreamState<T, M extends MetadataStreamMeta> = {
  items: T[];
  meta: M | null;
  complete: MetadataStreamComplete | null;
  error: Error | null;
  loading: boolean;
  connected: boolean;
};

const emptyState = <T, M extends MetadataStreamMeta>(): MetadataStreamState<T, M> => ({
  items: [],
  meta: null,
  complete: null,
  error: null,
  loading: true,
  connected: false,
});

export function useMetadataStream<T, M extends MetadataStreamMeta>(url: string) {
  const [state, setState] = useState<MetadataStreamState<T, M>>(emptyState);
  const [refreshVersion, setRefreshVersion] = useState(0);
  const refresh = useCallback(() => setRefreshVersion((version) => version + 1), []);

  useEffect(() => {
    let closed = false;
    setState(emptyState());
    const source = new EventSource(url);

    const fail = (message: string) => {
      if (closed) {
        return;
      }
      closed = true;
      setState((current) => ({
        ...current,
        error: new Error(message),
        loading: false,
        connected: false,
      }));
      source.close();
    };

    source.onopen = () => {
      if (!closed) {
        setState((current) => ({ ...current, connected: true, error: null }));
      }
    };
    source.addEventListener('meta', (event) => {
      if (closed || !event.data) {
        return;
      }
      try {
        const meta = JSON.parse(event.data) as M;
        setState((current) => ({ ...current, meta, error: null }));
      } catch {
        fail('Metadata stream returned an unreadable meta event.');
      }
    });
    source.addEventListener('batch', (event) => {
      if (closed || !event.data) {
        return;
      }
      try {
        const batch = JSON.parse(event.data) as T[];
        if (!Array.isArray(batch)) {
          throw new Error('Batch is not an array');
        }
        setState((current) => ({ ...current, items: [...current.items, ...batch] }));
      } catch {
        fail('Metadata stream returned an unreadable batch.');
      }
    });
    source.addEventListener('complete', (event) => {
      if (closed || !event.data) {
        return;
      }
      try {
        const complete = JSON.parse(event.data) as MetadataStreamComplete;
        closed = true;
        setState((current) => ({
          ...current,
          complete,
          loading: false,
          connected: false,
          error: null,
        }));
        source.close();
      } catch {
        fail('Metadata stream returned an unreadable complete event.');
      }
    });
    source.addEventListener('error', (event) => {
      if (closed) {
        return;
      }
      let message = 'Metadata stream failed.';
      try {
        const parsed = JSON.parse((event as MessageEvent).data) as MetadataStreamError;
        if (parsed.message) {
          message = parsed.message;
        }
      } catch {
        // Keep the generic message when the server sent a non-JSON error.
      }
      fail(message);
    });
    source.onerror = () => fail('Metadata stream disconnected. Use Refresh to try again.');

    return () => {
      closed = true;
      source.close();
    };
  }, [url, refreshVersion]);

  return { ...state, refresh };
}
