package com.finflow.repository;

import com.finflow.entity.FinancialTransaction;
import com.finflow.enums.TransactionType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface TransactionRepository extends JpaRepository<FinancialTransaction, Long>,
        JpaSpecificationExecutor<FinancialTransaction> {
    Optional<FinancialTransaction> findByIdAndOwnerId(long transactionId, long ownerId);

    @Query("select t from FinancialTransaction t where t.owner.id=:owner and t.type=:type and t.category.code='OTHER'")
    List<FinancialTransaction> miscellaneous(long owner, TransactionType type);

    @EntityGraph(attributePaths = "category")
    List<FinancialTransaction> findByOwnerIdAndTransactionDateBetweenOrderByTransactionDateDescIdDesc(
            long ownerId, LocalDate start, LocalDate end, Pageable page);

    interface Total {
        TransactionType getType();
        BigDecimal getAmount();
    }

    interface DailyTotal extends Total {
        LocalDate getDay();
        String getClassification();
    }

    interface CategoryTotal {
        String getCategory();
        BigDecimal getAmount();
    }

    @Query("""
            select t.type as type, sum(t.amount) as amount from FinancialTransaction t
            where t.owner.id = :owner and t.transactionDate <= :end
            group by t.type
            """)
    List<Total> balanceTotals(long owner, LocalDate end);

    @Query("""
            select t.transactionDate as day, t.type as type, t.classification as classification, sum(t.amount) as amount from FinancialTransaction t
            where t.owner.id = :owner and t.transactionDate between :start and :end and t.classification <> 'TRANSFER'
            group by t.transactionDate, t.type, t.classification
            """)
    List<DailyTotal> dailyTotals(long owner, LocalDate start, LocalDate end);

    @Query(value = """
            SELECT c.name AS category, SUM(CASE WHEN t.classification='REFUND' THEN -t.amount ELSE t.amount END) AS amount
            FROM financial_transactions t JOIN categories c ON t.category_code=c.code
            WHERE t.user_id=:owner AND t.transaction_date BETWEEN :start AND :end
            AND ((t.classification='NORMAL' AND t.type=:direction)
                 OR (t.classification='REFUND' AND :direction='EXPENSE'))
            GROUP BY c.code,c.name ORDER BY amount DESC,c.name
            """, nativeQuery = true)
    List<CategoryTotal> netCategoryTotals(long owner, LocalDate start, LocalDate end, String direction);

    default List<CategoryTotal> categoryTotals(long owner, LocalDate start, LocalDate end, TransactionType type) {
        return netCategoryTotals(owner, start, end, type.name());
    }

    @Query(value = """
            SELECT SUM(CASE WHEN t.classification='REFUND' THEN -t.amount ELSE t.amount END)
            FROM financial_transactions t
            WHERE t.user_id=:owner AND t.transaction_date BETWEEN :start AND :end
            AND ((t.classification='NORMAL' AND t.type=:direction)
                 OR (t.classification='REFUND' AND :direction='EXPENSE'))
            AND LOCATE(:term,LOWER(t.description))>0
            """, nativeQuery = true)
    BigDecimal netDescriptionTotal(long owner, LocalDate start, LocalDate end, String direction, String term);

    default BigDecimal descriptionTotal(long owner, LocalDate start, LocalDate end, TransactionType type, String term) {
        return netDescriptionTotal(owner, start, end, type.name(), term);
    }
}
