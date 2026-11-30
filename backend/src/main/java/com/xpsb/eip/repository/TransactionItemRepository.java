package com.xpsb.eip.repository;

import com.xpsb.eip.domain.TransactionItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** CRUD + the few targeted reads/deletes the split flow needs (Phase 5). */
public interface TransactionItemRepository extends JpaRepository<TransactionItem, Long> {

    /** All items of one parent, insertion order (extraction order = display order). */
    List<TransactionItem> findByTxnIdOrderByItemIdAsc(UUID txnId);

    /** Confirmed items for a set of parents — the drill-down drawer's nesting read. */
    List<TransactionItem> findByTxnIdInAndStatusInOrderByItemIdAsc(
            Collection<UUID> txnIds, Collection<String> statuses);

    /**
     * Clear a parent's MACHINE items before re-proposing (normal re-run or {@code --refresh}).
     * Human items are never deleted by the machine — enforced by the source filter here and by
     * the runner never selecting HUMAN_CONFIRMED/REJECTED parents at all.
     */
    @Modifying
    @Query("DELETE FROM TransactionItem i WHERE i.txnId = :txnId AND i.source = 'LLM'")
    int deleteMachineItems(@Param("txnId") UUID txnId);

    /** Full replace on human confirm: the human's edited set supersedes the whole proposal. */
    @Modifying
    @Query("DELETE FROM TransactionItem i WHERE i.txnId = :txnId")
    int deleteAllForTransaction(@Param("txnId") UUID txnId);
}
