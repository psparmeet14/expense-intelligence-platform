/**
 * What the owner has changed by hand and may not have saved (Phase 13.4 part B), so that a page isn't
 * taken away under it: when the Mac can't be reached, or when a new version is ready. A field counts
 * for as long as it's on the page, saved or not; a form counts once one of its own buttons was used,
 * such as "Fill with my typical".
 */
const changed = new Set();

const onType = (e) => changed.add(e.target);
document.addEventListener('input', onType, true);
document.addEventListener('change', onType, true);
document.addEventListener('click', (e) => {
  const button = e.target.closest?.('button');
  if (button?.form && button.type !== 'submit') changed.add(button.form);
}, true);

/** Whether anything inside `place` was changed by hand. */
export function typedIn(place) {
  changed.forEach((el) => { if (!el.isConnected) changed.delete(el); });
  return place != null && [...changed].some((el) => place.contains(el));
}
