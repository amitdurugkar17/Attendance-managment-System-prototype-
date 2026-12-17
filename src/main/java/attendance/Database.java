package attendance;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.TransactionException;

/**
 * The database layer, built on Spring Data JPA.
 * <p>
 * How to read this class: every public method is one database job (add a student,
 * list students, mark attendance, check a login...). AttendanceController calls these methods.
 * The methods do not write SQL. They call three repositories, and Spring Data JPA with Hibernate
 * turns those calls into SQL for MySQL:
 * <ul>
 *     <li>{@link StudentRepository} for the {@code students} table ({@link Student}).</li>
 *     <li>{@link AttendanceRepository} for the {@code attendance} table ({@link AttendanceRecord}).</li>
 *     <li>{@link UserRepository} for the {@code users} table ({@link AppUser}).</li>
 * </ul>
 * Hibernate sends values to MySQL as separate parameters, so text like {@code ' OR 1=1 --}
 * is just text. This is what protects the app from SQL injection.
 * <p>
 * The public method names and the {@link SQLException} they throw are the same as in the older
 * JDBC version, so the controller did not need to change. Spring's own exceptions are converted
 * to {@link SQLException} in {@link #asSqlException(RuntimeException)}.
 */
public class Database {
    // The two values the status column can have. Using constants avoids typing mistakes.
    public static final String PRESENT = "PRESENT";
    public static final String ABSENT = "ABSENT";

    private final DbConfig config;    // host, port, user... read from db.properties
    private final DataSource dataSource;    // the pool of MySQL connections; null when the config is missing
    private final StudentRepository studentRepository;
    private final AttendanceRepository attendanceRepository;
    private final UserRepository userRepository;
    private String lastError;         // the last problem, shown on the page when MySQL is down

    /** The normal constructor. Spring passes in the connection pool and the three repositories. */
    public Database(DbConfig config, DataSource dataSource, StudentRepository studentRepository,
                    AttendanceRepository attendanceRepository, UserRepository userRepository) {
        this.config = config;
        this.dataSource = dataSource;
        this.studentRepository = studentRepository;
        this.attendanceRepository = attendanceRepository;
        this.userRepository = userRepository;
        this.lastError = "MySQL is not connected.";
    }

    /** Connection test only, without Spring. Every query fails with the reason until MySQL answers. */
    public Database(DbConfig config) {
        this(config,
                config == null ? null : new DriverManagerDataSource(config.jdbcUrl(), config.getUser(), config.getPassword()),
                null, null, null);
    }

    /** Used when db.properties could not be read. connect() will fail with this reason. */
    public Database(String unavailableReason) {
        this.config = null;
        this.dataSource = null;
        this.studentRepository = null;
        this.attendanceRepository = null;
        this.userRepository = null;
        this.lastError = unavailableReason;
    }

    public String getLastError() {
        if (lastError == null || lastError.isBlank()) {
            return "MySQL is not connected.";
        }
        return lastError;
    }

    /** Text like "localhost:3306/attendance_db", used in messages. */
    public String location() {
        if (config == null) {
            return "the database in db.properties";
        }
        return config.location();
    }

    /**
     * Tries to reach MySQL. Returns true if it worked.
     * It never throws: on failure it saves the reason in lastError so the page can show it.
     */
    public boolean connect() {
        return isConnected();
    }

    /** True if MySQL answers right now (checked with a 2 second timeout). */
    public boolean isConnected() {
        if (dataSource == null) {
            return false;
        }
        // try-with-resources hands the connection back to the pool when the block ends.
        try (Connection connection = dataSource.getConnection()) {
            if (connection.isValid(2)) {
                lastError = "";
                return true;
            }
            lastError = "The MySQL connection is closed.";
        } catch (SQLException | RuntimeException ex) {
            lastError = describe(ex);
        }
        return false;
    }

    /** Nothing to close here. The connection pool is closed by Spring when the app stops. */
    public void close() {
    }

    /** Students tab, Add Student button. Throws SQLException (error 1062) if the roll number already exists. */
    public void addStudent(String name, String rollNumber, String division) throws SQLException {
        ensureConnected();
        try {
            students().save(new Student(safeTrim(name), safeTrim(rollNumber), safeTrim(division)));
        } catch (DataAccessException | TransactionException ex) {
            throw asSqlException(ex);
        }
    }

    /**
     * Login page. Returns true when the username exists and the password is right.
     * The users table keeps a salt and SHA-256(salt + password), so the password itself is never stored.
     * We hash what the teacher typed the same way and compare the two hashes.
     */
    public boolean checkLogin(String username, String password) throws SQLException {
        ensureConnected();
        try {
            Optional<AppUser> found = users().findByUsername(safeTrim(username));
            if (found.isEmpty()) {
                return false;    // no user with that name
            }
            AppUser user = found.get();
            String expected = user.getPasswordHash();
            String actual = sha256(user.getSalt() + (password == null ? "" : password));
            // MessageDigest.isEqual compares every byte, so the time taken
            // does not give away how much of the hash matched.
            return MessageDigest.isEqual(
                    expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8));
        } catch (DataAccessException | TransactionException ex) {
            throw asSqlException(ex);
        }
    }

    /**
     * Sign Up page. Creates a new teacher account.
     * We never store the password. We make a random salt, hash (salt + password) with SHA-256,
     * and save only the salt and the hash, the same way {@link #checkLogin} checks them.
     * Throws SQLException (error 1062) if the username is already taken.
     */
    public void addUser(String username, String password) throws SQLException {
        ensureConnected();
        try {
            String salt = newSalt();
            users().save(new AppUser(safeTrim(username), salt, sha256(salt + password)));
        } catch (DataAccessException | TransactionException ex) {
            throw asSqlException(ex);
        }
    }

    /** 16 random bytes as 32 hex characters. The salt makes two users with the same password get different hashes. */
    private static String newSalt() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    /** SHA-256 of the text as 64 lowercase hex characters, the same as MySQL's SHA2(text, 256). */
    public static String sha256(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);    // bytes -> text like "ba7816bf..."
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is missing from this Java install.", ex);
        }
    }

    /** Report tab, View button. Every marked day for one student, oldest first. Each item is {date, status}. */
    public List<String[]> studentHistory(int studentId) throws SQLException {
        ensureConnected();
        try {
            List<String[]> days = new ArrayList<>();
            for (AttendanceRecord mark : attendance().findByStudentIdOrderByAttendanceDate(studentId)) {
                days.add(new String[] {mark.getAttendanceDate().toString(), mark.getStatus()});
            }
            return days;
        } catch (DataAccessException | TransactionException ex) {
            throw asSqlException(ex);
        }
    }

    /**
     * Students tab, Update Student button. Changes a student's name, roll number, and division.
     * Returns false if the id is not found.
     */
    public boolean updateStudent(int id, String name, String rollNumber, String division) throws SQLException {
        ensureConnected();
        try {
            Optional<Student> found = students().findById(id);
            if (found.isEmpty()) {
                return false;
            }
            Student student = found.get();
            student.setName(safeTrim(name));
            student.setRollNumber(safeTrim(rollNumber));
            student.setDivision(safeTrim(division));
            students().save(student);    // save on an existing student runs an UPDATE
            return true;
        } catch (DataAccessException | TransactionException ex) {
            throw asSqlException(ex);
        }
    }

    /**
     * Students tab, Delete button. Deletes a student. Their attendance rows are deleted first,
     * because the attendance table points at the student (a foreign key).
     */
    public void deleteStudent(int id) throws SQLException {
        ensureConnected();
        try {
            attendance().deleteAllForStudent(id);
            students().deleteById(id);
        } catch (DataAccessException | TransactionException ex) {
            throw asSqlException(ex);
        }
    }

    /** Every division name once, like [A, B]. */
    public List<String> listDivisions() throws SQLException {
        ensureConnected();
        try {
            return students().findDivisions();
        } catch (DataAccessException | TransactionException ex) {
            throw asSqlException(ex);
        }
    }

    /**
     * Students for the report and the Excel export.
     *
     * @param divisionFilter {@code All} returns every student. Any other value matches that division.
     */
    public List<StudentRecord> listStudents(String divisionFilter) throws SQLException {
        return listStudents(divisionFilter, null);
    }

    /**
     * Same as {@link #listStudents(String)}, and each row also carries its mark on {@code day}.
     * {@code day} may be null. The Mark Attendance tab uses this to show which button is already chosen.
     * <p>
     * Steps: load the students, load all their attendance rows in one query,
     * then count present and absent days for each student in Java.
     */
    public List<StudentRecord> listStudents(String divisionFilter, LocalDate day) throws SQLException {
        ensureConnected();
        boolean allDivisions = divisionFilter == null || divisionFilter.equals("All");
        try {
            Sort order = Sort.by("rollNumber", "name");
            List<Student> found = allDivisions
                    ? students().findAll(order)
                    : students().findByDivision(divisionFilter, order);
            List<StudentRecord> rows = new ArrayList<>();
            if (found.isEmpty()) {
                return rows;
            }
            List<Integer> ids = found.stream().map(Student::getId).toList();
            Map<Integer, List<AttendanceRecord>> marksByStudent = attendance().findByStudentIdIn(ids).stream()
                    .collect(Collectors.groupingBy(AttendanceRecord::getStudentId));
            for (Student student : found) {
                int present = 0;
                int absent = 0;
                String dayStatus = null;
                for (AttendanceRecord mark : marksByStudent.getOrDefault(student.getId(), List.of())) {
                    if (PRESENT.equals(mark.getStatus())) {
                        present++;
                    } else if (ABSENT.equals(mark.getStatus())) {
                        absent++;
                    }
                    if (day != null && day.equals(mark.getAttendanceDate())) {
                        dayStatus = mark.getStatus();
                    }
                }
                rows.add(new StudentRecord(student.getId(), student.getRollNumber(), student.getName(),
                        student.getDivision(), present, absent, dayStatus));
            }
            return rows;
        } catch (DataAccessException | TransactionException ex) {
            throw asSqlException(ex);
        }
    }

    /** Inserts a mark, or updates it when this student already has a row on that date. */
    public void markAttendance(int studentId, LocalDate date, String status) throws SQLException {
        ensureConnected();
        try {
            attendance().mark(studentId, date, status);
        } catch (DataAccessException | TransactionException ex) {
            throw asSqlException(ex);
        }
    }

    /** True when MySQL refused a row because of a UNIQUE key (error code 1062), for example a repeated roll number. */
    public static boolean isDuplicateKey(SQLException ex) {
        SQLException current = ex;
        while (current != null) {
            if (current.getErrorCode() == 1062) {
                return true;
            }
            current = current.getNextException();
        }
        return false;
    }

    /**
     * Turns an exception into one short, readable line for the page.
     * For connection problems the useful text is often in the innermost "cause", so we look there too.
     */
    public static String describe(Throwable error) {
        if (error == null) {
            return "Unknown database error.";
        }
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String rootMessage = oneLine(root.getMessage());
        if (root != error && isConnectionProblem(rootMessage)) {
            return rootMessage;
        }
        String top = oneLine(error.getMessage());
        if (!top.isEmpty()) {
            return top;
        }
        if (!rootMessage.isEmpty()) {
            return rootMessage;
        }
        return error.getClass().getSimpleName();
    }

    private static boolean isConnectionProblem(String message) {
        String text = message.toLowerCase(Locale.ROOT);
        return text.contains("connection refused")
                || text.contains("timed out")
                || text.contains("unknown host");
    }

    private static String oneLine(String message) {
        if (message == null) {
            return "";
        }
        return message.replace('\r', ' ').replace('\n', ' ').trim();
    }

    /**
     * Spring throws its own exceptions (DataAccessException). The rest of the app expects SQLException,
     * so we find the original SQLException inside (it keeps MySQL's error code, such as 1062)
     * or make a new one with a readable message.
     */
    private static SQLException asSqlException(RuntimeException error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof SQLException sql) {
                return sql;
            }
            if (current.getCause() == current) {
                break;
            }
            current = current.getCause();
        }
        return new SQLException(describe(error), error);
    }

    /** Every database job starts here: if MySQL is not reachable, stop with an SQLException. */
    private void ensureConnected() throws SQLException {
        if (!isConnected()) {
            throw new SQLException(getLastError());
        }
    }

    private StudentRepository students() throws SQLException {
        if (studentRepository == null) {
            throw new SQLException("The database repositories are not available.");
        }
        return studentRepository;
    }

    private AttendanceRepository attendance() throws SQLException {
        if (attendanceRepository == null) {
            throw new SQLException("The database repositories are not available.");
        }
        return attendanceRepository;
    }

    private UserRepository users() throws SQLException {
        if (userRepository == null) {
            throw new SQLException("The database repositories are not available.");
        }
        return userRepository;
    }

    /** Removes spaces at both ends. A missing value (null) becomes "". */
    private static String safeTrim(String value) {
        if (value == null) {
            return "";
        }
        return value.trim();
    }
}
