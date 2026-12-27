import { useRef } from 'react';
import { typedIn } from '../lib/typed.js';

/**
 * Takes a page off the screen while it's `away` (Phase 13.4 part B). It's gone, and is read afresh when
 * it comes back, unless something in it was changed by hand: then it's only hidden.
 */
export default function Held({ away, children }) {
  const place = useRef(null);
  if (away && !typedIn(place.current)) return null;
  return <div ref={place} hidden={away}>{children}</div>;
}
