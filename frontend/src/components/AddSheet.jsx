import AddTransaction from './AddTransaction.jsx';
import Sheet from './Sheet.jsx';

/**
 * The add form as a sheet over the current tab. **Add** closes it and hands what was added to the
 * shell; **Add another** keeps it open, and `note` (the shell's "Added ₹X · Category") shows inside.
 */
export default function AddSheet({ mobile, alone, onClose, onCreated, note }) {
  return (
    <Sheet title="Add expense" mobile={mobile} onClose={onClose}>
      <AddTransaction mobile={mobile} alone={alone} onCreated={onCreated} note={note} />
    </Sheet>
  );
}
