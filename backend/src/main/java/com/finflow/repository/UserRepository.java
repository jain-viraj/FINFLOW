package com.finflow.repository;

import com.finflow.entity.User;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByUsername(String username);

    Optional<User> findByEmail(String email);

    boolean existsByPhone(String phone);

    @Query(value = "SELECT user_id FROM account_username_aliases WHERE username = :username", nativeQuery = true)
    Optional<Long> findMarketOwner(@Param("username") String username);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.email = :email")
    Optional<User> lockByEmail(@Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.username = :identifier or u.email = :identifier")
    Optional<User> lockByIdentifier(@Param("identifier") String identifier);
}
