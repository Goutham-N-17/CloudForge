import { useState } from 'react';

/**
 * Pages of a list that the Control Plane pages by key: the first page
 * has no key, and each answer names the key of the next one. The keys
 * of the pages seen so far allow going back; `reset` starts over, for
 * example when a filter changes.
 */
export function useCursorPages() {
  const [state, setState] = useState<{ cursors: (string | null)[]; index: number }>({
    cursors: [null],
    index: 0,
  });

  return {
    cursor: state.cursors[state.index] ?? null,
    index: state.index,
    count: state.cursors.length,
    /** Moves to a page seen before, or to the next one with its key. */
    turn(pageIndex: number, next: string | null) {
      setState((previous) => {
        if (pageIndex === previous.cursors.length && next) {
          return { cursors: [...previous.cursors, next], index: pageIndex };
        }
        return { ...previous, index: Math.max(0, Math.min(pageIndex, previous.cursors.length - 1)) };
      });
    },
    reset() {
      setState({ cursors: [null], index: 0 });
    },
  };
}
