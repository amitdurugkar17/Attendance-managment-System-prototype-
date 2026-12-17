package attendance;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One row of the {@code students} table, written as a Java class (a JPA "entity").
 * <p>
 * {@code @Entity} tells Hibernate (the JPA engine) that this class is stored in a table.
 * {@code @Column} names the table column for each field.
 * {@code @Id} marks the primary key, and IDENTITY means MySQL gives the next AUTO_INCREMENT number.
 * Hibernate writes the INSERT, UPDATE and SELECT statements for us, so none of that SQL is typed by hand.
 */
@Entity
@Table(name = "students")
public class Student {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "roll_number", nullable = false)
    private String rollNumber;

    @Column(name = "division", nullable = false)
    private String division;

    /** JPA needs an empty constructor to create objects from rows. */
    protected Student() {
    }

    public Student(String name, String rollNumber, String division) {
        this.name = name;
        this.rollNumber = rollNumber;
        this.division = division;
    }

    public Integer getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getRollNumber() {
        return rollNumber;
    }

    public void setRollNumber(String rollNumber) {
        this.rollNumber = rollNumber;
    }

    public String getDivision() {
        return division;
    }

    public void setDivision(String division) {
        this.division = division;
    }
}
