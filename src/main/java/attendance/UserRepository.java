package attendance;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Finds teacher accounts for the login page. */
public interface UserRepository extends JpaRepository<AppUser, Integer> {
    Optional<AppUser> findByUsername(String username);
}
