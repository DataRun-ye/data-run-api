package org.nmcpye.datarun.submission.normalized;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.utils.StoredJson;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.Random;
import java.util.UUID;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * The normalizer stays a pure function both callers can share: the feed publisher and submission review's read
 * model, inside a transaction or outside one. Its package reaches no database, no Spring, no entity and no clock, and
 * holds no state that changes. {@link StoredJson}, the exact-number reader of stored JSON it parses with, is shared
 * infrastructure and is held to the same rules.
 */
class NormalizedSubmissionPurityTest {

    private static final String PACKAGE = "org.nmcpye.datarun.submission.normalized";

    /** The normalizer's package, and the shared class it parses stored JSON with. */
    private static final DescribedPredicate<JavaClass> THE_NORMALIZER = resideInAPackage(PACKAGE)
        .or(belongToAnyOf(StoredJson.class)).as("the normalizer and StoredJson");

    private static final JavaClasses CLASSES = new ClassFileImporter()
        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
        .importPackages(PACKAGE, StoredJson.class.getPackageName());

    @Test
    void itDependsOnlyOnTheJdkJacksonAndTheValueTypes() {
        classes().that(THE_NORMALIZER)
            .should().onlyDependOnClassesThat(belongToAnyOf(StoredJson.class).or(resideInAnyPackage(
                PACKAGE,
                "java.lang..",
                "java.util..",
                "java.math",
                "java.time",
                "java.nio.charset..",
                "java.nio",
                "java.security",
                "com.fasterxml.jackson.core..",
                "com.fasterxml.jackson.databind..",
                "org.nmcpye.datarun.datatemplateelement.enumeration")))
            .because("a pure function reads its arguments and nothing else")
            .check(CLASSES);
    }

    @Test
    void itReadsNoClockAndDrawsNoRandomNumber() {
        // the same arguments must always give an equal result
        noClasses().that(THE_NORMALIZER)
            .should().callMethod(Instant.class, "now")
            .orShould().callMethod(LocalDate.class, "now")
            .orShould().callMethod(LocalDateTime.class, "now")
            .orShould().callMethod(LocalTime.class, "now")
            .orShould().callMethod(OffsetDateTime.class, "now")
            .orShould().callMethod(ZonedDateTime.class, "now")
            .orShould().callMethod(System.class, "currentTimeMillis")
            .orShould().callMethod(System.class, "nanoTime")
            .orShould().callMethod(Math.class, "random")
            .orShould().callMethod(UUID.class, "randomUUID")
            .orShould().dependOnClassesThat().areAssignableTo(Random.class)
            .orShould().dependOnClassesThat().areAssignableTo(Clock.class)
            .check(CLASSES);
    }

    @Test
    void itsStaticFieldsAreConstants() {
        fields().that().areDeclaredInClassesThat(THE_NORMALIZER)
            .and().areStatic()
            .should().beFinal()
            .check(CLASSES);
    }
}
