package bank.jpa;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

// 12.12 этап 4 + этап 5: Spring Data JPA интерфейс для accounts с блокировкой FOR UPDATE
public interface SpringDataAccountJpaRepository extends JpaRepository<AccountEntity, Long> {

    Optional<AccountEntity> findByAccountNumber(String accountNumber);

    Optional<AccountEntity> findByAccountNumberAndClosedFalse(String accountNumber);

    List<AccountEntity> findAllByClosedFalseOrderByIdAsc();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM AccountEntity a WHERE a.accountNumber = :number AND a.closed = false")
    Optional<AccountEntity> findActiveForUpdate(@Param("number") String number);
}