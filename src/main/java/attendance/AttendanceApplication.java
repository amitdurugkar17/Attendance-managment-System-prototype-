package attendance;

import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

/**
 * Spring Boot starts Tomcat and wires the page, the database, and the hooks.
 * The database side uses Spring Data JPA: the entities ({@link Student}, {@link AttendanceRecord},
 * {@link AppUser}) and the repositories are found automatically because they are in this package.
 * The MySQL login still comes from db.properties.
 */
@SpringBootApplication
public class AttendanceApplication {
    /**
     * Tests set these before starting Spring, so they can use an in-memory database
     * instead of MySQL. They are null when the real website runs.
     */
    static Database testDatabase;
    static HookManager testHooks;

    /** What db.properties said. If the file could not be read, config is null and error says why. */
    public record DbSettings(DbConfig config, String error) {
    }

    public static void main(String[] args) {
        SpringApplication.run(AttendanceApplication.class, args);
    }

    @Bean
    public DbSettings dbSettings() {
        try {
            return new DbSettings(DbConfig.load(Path.of(DbConfig.FILE_NAME)), null);
        } catch (IOException ex) {
            return new DbSettings(null, ex.getMessage());
        }
    }

    /**
     * The pool of MySQL connections. It is created with no arguments on purpose:
     * that makes it connect on first use, not at startup, so the page still opens when MySQL is stopped.
     */
    @Bean(destroyMethod = "close")
    public HikariDataSource dataSource(DbSettings settings) {
        HikariDataSource pool = new HikariDataSource();
        DbConfig config = settings.config();
        if (config != null) {
            pool.setJdbcUrl(config.jdbcUrl());
            pool.setUsername(config.getUser());
            pool.setPassword(config.getPassword());
        } else {
            pool.setJdbcUrl("jdbc:mysql://127.0.0.1:3306/attendance_db");
        }
        pool.setPoolName("attendance-pool");
        pool.setMaximumPoolSize(5);
        pool.setConnectionTimeout(3000);
        return pool;
    }

    @Bean
    public Database database(DbSettings settings, HikariDataSource dataSource, StudentRepository students,
                             AttendanceRepository attendance, UserRepository users) {
        if (testDatabase != null) {
            return testDatabase;
        }
        if (settings.config() == null) {
            return new Database(settings.error());
        }
        return new Database(settings.config(), dataSource, students, attendance, users);
    }

    @Bean
    public HookManager hookManager() {
        if (testHooks != null) {
            return testHooks;
        }
        HookManager hooks = new HookManager();
        hooks.register(new ValidationHook());
        hooks.register(new FutureDateHook());
        hooks.register(new AuditHook());
        return hooks;
    }

    @Bean
    public SessionStore sessionStore() {
        return new SessionStore();
    }
}
