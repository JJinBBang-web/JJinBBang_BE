package JJinBBang.app.domain.user.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import JJinBBang.app.domain.user.entity.Users;

public interface UsersRepository extends JpaRepository<Users, Long> {

    Optional<Users> findByProviderId(String providerId);

    @EntityGraph(attributePaths = {"university"})
    Optional<Users> findWithUniversityByProviderId(String providerId);

    Optional<Users> findByUserId(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from Users u where u.userId = :id and u.disabledAt is null")
    Optional<Users> lockActiveUser(@Param("id") Long id);

    @Query("SELECT u FROM Users u WHERE u.disabledAt IS NOT NULL AND u.disabledAt <= :deadline")
    List<Users> findAllDeletionDue(@Param("deadline") LocalDateTime deadline);

    boolean existsByProviderId(@Param("providerId") String providerId);

    List<Users> findAllByDisabledAtIsNotNull();
}
