package bank.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

// 12.12 этап 5: Spring Data JPA репозиторий для журнала операций
public interface TransactionJpaRepository extends JpaRepository<TransactionEntity, Long> {
}