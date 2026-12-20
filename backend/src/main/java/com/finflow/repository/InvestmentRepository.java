package com.finflow.repository;

import com.finflow.entity.Investment;
import java.util.List;
import java.util.Optional;
import java.time.Instant;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface InvestmentRepository extends JpaRepository<Investment, Long> {
    @Query("select i from Investment i where i.id=:id and i.owner.id=:ownerId and i.deletedAt is null")
    Optional<Investment> findByIdAndOwnerId(long id, long ownerId);

    @Query("select i from Investment i where i.owner.id=:ownerId and i.deletedAt is null order by i.purchaseDate desc,i.id desc")
    List<Investment> findByOwnerIdOrderByPurchaseDateDescIdDesc(long ownerId);

    @Query("select distinct i.instrumentKey from Investment i where i.owner.id = :ownerId and i.instrumentKey is not null and i.deletedAt is null")
    List<String> findQuotedInstrumentKeys(long ownerId);

    @Query("select count(i) from Investment i where i.owner.id=:ownerId and i.instrumentKey is not null and i.deletedAt is null")
    long countByOwnerIdAndInstrumentKeyIsNotNull(long ownerId);

    @Query("select distinct i.owner.id from Investment i where i.deletedAt is null")
    List<Long> findInvestmentOwners();

    @Query("select i from Investment i where i.owner.id=:ownerId and i.deletedAt>=:cutoff order by i.deletedAt desc,i.id desc")
    List<Investment> recentlyDeleted(long ownerId, Instant cutoff);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Investment i where i.id=:id and i.owner.id=:ownerId")
    Optional<Investment> findForRestore(long id,long ownerId);

    @Modifying
    @Query("delete from Investment i where i.deletedAt<:cutoff")
    int purgeDeleted(Instant cutoff);
}
