package attendance;

import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * Spring Data JPA writes the code for this interface when the app starts.
 * {@code save}, {@code findById}, {@code findAll} and {@code deleteById} come from JpaRepository.
 * A method named {@code findByDivision} is turned into SELECT ... WHERE division = ? from its name alone.
 */
public interface StudentRepository extends JpaRepository<Student, Integer> {
    List<Student> findByDivision(String division, Sort sort);

    /** JPQL: like SQL, but written with class and field names instead of table and column names. */
    @Query("select distinct s.division from Student s order by s.division")
    List<String> findDivisions();
}
