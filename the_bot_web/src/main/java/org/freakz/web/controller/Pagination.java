package org.freakz.web.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public final class Pagination {

  public static final int DEFAULT_PAGE_SIZE = 100;
  public static final int MAX_PAGE_SIZE = 200;

  private Pagination() {
  }

  public static PageRequest request(Integer page, Integer pageSize) {
    boolean paginated = page != null || pageSize != null;
    if (!paginated) {
      return new PageRequest(1, DEFAULT_PAGE_SIZE, false);
    }
    int normalizedPage = page == null ? 1 : page;
    int normalizedPageSize = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
    if (normalizedPage < 1) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be greater than zero");
    }
    if (normalizedPageSize < 1 || normalizedPageSize > MAX_PAGE_SIZE) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Page size must be between 1 and " + MAX_PAGE_SIZE);
    }
    return new PageRequest(normalizedPage, normalizedPageSize, true);
  }

  public static <T> PageResult<T> paginate(List<T> items, PageRequest request) {
    if (!request.paginated()) {
      return new PageResult<>(List.copyOf(items), 1, items.size(), items.size(), false);
    }
    int totalItems = items.size();
    long from = (long) (request.page() - 1) * request.pageSize();
    if (from >= totalItems) {
      return new PageResult<>(List.of(), request.page(), request.pageSize(), totalItems, false);
    }
    int fromIndex = (int) from;
    int toIndex = Math.min(fromIndex + request.pageSize(), totalItems);
    return new PageResult<>(
        List.copyOf(items.subList(fromIndex, toIndex)),
        request.page(),
        request.pageSize(),
        totalItems,
        toIndex < totalItems);
  }

  public record PageRequest(int page, int pageSize, boolean paginated) {
  }

  public record PageResult<T>(
      List<T> items,
      int page,
      int pageSize,
      int totalItems,
      boolean hasMore) {
  }
}
