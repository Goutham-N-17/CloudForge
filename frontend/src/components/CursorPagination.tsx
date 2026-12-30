import Pagination from '@cloudscape-design/components/pagination';

import type { useCursorPages } from '../useCursorPages';

/** Pagination for a list paged by key; its end opens while a next page exists. */
export function CursorPagination({
  pages,
  next,
}: {
  pages: ReturnType<typeof useCursorPages>;
  next: string | null;
}) {
  return (
    <Pagination
      currentPageIndex={pages.index + 1}
      pagesCount={pages.count}
      openEnd={next !== null}
      onChange={({ detail }) => pages.turn(detail.currentPageIndex - 1, next)}
      onNextPageClick={({ detail }) => {
        if (!detail.requestedPageAvailable) pages.turn(pages.index + 1, next);
      }}
      ariaLabels={{
        nextPageLabel: 'Next page',
        previousPageLabel: 'Previous page',
        pageLabel: (number) => `Page ${number}`,
      }}
    />
  );
}
