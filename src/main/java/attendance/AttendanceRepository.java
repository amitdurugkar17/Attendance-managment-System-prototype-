package attendance;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/** Queries for the attendance table. Most of them are built from the method name. */
public interface AttendanceRepository extends JpaRepository<AttendanceRecord, Integer> {
    List<AttendanceRecord> findByStudentIdOrderByAttendanceDate(Integer studentId);

    List<AttendanceRecord> findByStudentIdIn(Collection<Integer> studentIds);

    Optional<AttendanceRecord> findByStudentIdAndAttendanceDate(Integer studentId, LocalDate attendanceDate);

    @Modifying
    @Transactional
    @Query("delete from AttendanceRecord a where a.studentId = :studentId")
    void deleteAllForStudent(@Param("studentId") Integer studentId);

    /**
     * Inserts a mark, or changes it when this student already has a mark on that date.
     * {@code @Transactional} makes the find and the save one unit of work.
     */
    @Transactional
    default void mark(Integer studentId, LocalDate date, String status) {
        Optional<AttendanceRecord> existing = findByStudentIdAndAttendanceDate(studentId, date);
        if (existing.isPresent()) {
            AttendanceRecord record = existing.get();
            record.setStatus(status);
            save(record);
        } else {
            save(new AttendanceRecord(studentId, date, status));
        }
    }
}
