import { Button, Group, Text } from '@mantine/core';

type PaginationControlsProps = {
  page: number;
  pageSize: number;
  totalItems?: number;
  hasMore?: boolean;
  loading?: boolean;
  onPageChange: (page: number) => void;
};

export function PaginationControls({
  page,
  pageSize,
  totalItems,
  hasMore,
  loading,
  onPageChange,
}: PaginationControlsProps) {
  const totalPages = totalItems == null ? null : Math.max(1, Math.ceil(totalItems / pageSize));
  return (
    <Group justify="space-between" gap="sm">
      <Button
        variant="default"
        size="xs"
        disabled={page <= 1 || loading}
        onClick={() => onPageChange(page - 1)}
      >
        Previous
      </Button>
      <Text size="sm" c="dimmed">
        Page {page}{totalPages == null ? '' : ` of ${totalPages}`}
      </Text>
      <Button
        variant="default"
        size="xs"
        disabled={!hasMore || loading}
        onClick={() => onPageChange(page + 1)}
      >
        Next
      </Button>
    </Group>
  );
}
