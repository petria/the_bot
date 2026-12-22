package org.freakz.web.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class PaginationTest {

  @Test
  void keepsFullListWhenPaginationIsNotRequested() {
    Pagination.PageRequest request = Pagination.request(null, null);
    Pagination.PageResult<Integer> result = Pagination.paginate(List.of(1, 2, 3), request);

    assertThat(request.paginated()).isFalse();
    assertThat(result.items()).containsExactly(1, 2, 3);
    assertThat(result.totalItems()).isEqualTo(3);
    assertThat(result.hasMore()).isFalse();
  }

  @Test
  void returnsRequestedPageAndMetadata() {
    Pagination.PageRequest request = Pagination.request(2, 2);
    Pagination.PageResult<Integer> result = Pagination.paginate(List.of(1, 2, 3, 4, 5), request);

    assertThat(result.items()).containsExactly(3, 4);
    assertThat(result.page()).isEqualTo(2);
    assertThat(result.pageSize()).isEqualTo(2);
    assertThat(result.totalItems()).isEqualTo(5);
    assertThat(result.hasMore()).isTrue();
  }

  @Test
  void returnsEmptyPageBeyondTheEnd() {
    Pagination.PageResult<Integer> result = Pagination.paginate(
        List.of(1, 2), Pagination.request(4, 2));

    assertThat(result.items()).isEmpty();
    assertThat(result.page()).isEqualTo(4);
    assertThat(result.hasMore()).isFalse();
  }

  @Test
  void rejectsInvalidPagination() {
    assertThatThrownBy(() -> Pagination.request(0, 100))
        .isInstanceOfSatisfying(ResponseStatusException.class, error ->
            assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    assertThatThrownBy(() -> Pagination.request(1, 201))
        .isInstanceOfSatisfying(ResponseStatusException.class, error ->
            assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
  }
}
