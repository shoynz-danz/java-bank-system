package bank.jpa;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

// 12.12 этап 4: Spring Data JPA интерфейс для таблицы accounts
public interface SpringDataAccountJpaRepository extends JpaRepository<AccountEntity, Long> {

    Optional<AccountEntity> findByAccountNumber(String accountNumber);

    Optional<AccountEntity> findByAccountNumberAndClosedFalse(String accountNumber);

    List<AccountEntity> findAllByClosedFalseOrderByIdAsc();
}