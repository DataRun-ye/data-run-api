package org.nmcpye.datarun;

import com.tngtech.archunit.ArchConfiguration;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import com.tngtech.archunit.library.freeze.FreezingArchRule;
import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.ArchitectureExceptions.Authority;
import org.nmcpye.datarun.ArchitectureExceptions.Event;
import org.nmcpye.datarun.ArchitectureExceptions.Exit;
import org.nmcpye.datarun.ArchitectureExceptions.ReadinessStep;
import org.nmcpye.datarun.NewCodeSeamsTest.Kind;
import org.nmcpye.datarun.common.AuditableObject;
import org.nmcpye.datarun.common.BaseMapper;
import org.nmcpye.datarun.common.DefaultIdentifiableObjectService;
import org.nmcpye.datarun.common.EntitySaveSummaryVM;
import org.nmcpye.datarun.common.IdentifiableObject;
import org.nmcpye.datarun.common.IdentifiableObjectRepository;
import org.nmcpye.datarun.common.IdentifiableObjectService;
import org.nmcpye.datarun.common.IdScheme;
import org.nmcpye.datarun.common.LatinDigits;
import org.nmcpye.datarun.common.NameableObject;
import org.nmcpye.datarun.common.SoftDeleteObject;
import org.nmcpye.datarun.common.SoftDeleteService;
import org.nmcpye.datarun.common.WithIdentifierEntity;
import org.nmcpye.datarun.common.enumeration.EntityScope;
import org.nmcpye.datarun.common.enumeration.FlowStatus;
import org.nmcpye.datarun.common.enumeration.FormPermission;
import org.nmcpye.datarun.common.enumeration.ValueTypeRendering;
import org.nmcpye.datarun.common.exceptions.DatabaseFailures;
import org.nmcpye.datarun.common.exceptions.ErrorCodeException;
import org.nmcpye.datarun.common.exceptions.FailureShape;
import org.nmcpye.datarun.common.exceptions.IllegalQueryException;
import org.nmcpye.datarun.common.uidgenerate.BaseDto;
import org.nmcpye.datarun.common.uidgenerate.CodeGenerator;
import org.nmcpye.datarun.datatemplateelement.enumeration.ValueType;
import org.nmcpye.datarun.jpa.accessfilter.AccessFilter;
import org.nmcpye.datarun.jpa.common.BaseJpaIdentifiableRepository;
import org.nmcpye.datarun.jpa.common.BaseJpaIdentifiableRepositoryImpl;
import org.nmcpye.datarun.jpa.common.DefaultJpaIdentifiableService;
import org.nmcpye.datarun.jpa.common.DefaultJpaSoftDeleteService;
import org.nmcpye.datarun.jpa.common.JpaIdentifiableObject;
import org.nmcpye.datarun.jpa.common.JpaIdentifiableObjectService;
import org.nmcpye.datarun.jpa.common.JpaIdentifiableRepository;
import org.nmcpye.datarun.jpa.common.JpaSoftDeleteObject;
import org.nmcpye.datarun.jpa.common.TranslatableIdentifiable;
import org.nmcpye.datarun.jpa.datasubmission.DataSubmission;
import org.nmcpye.datarun.jpa.datasubmission.command.HeldDecisionResult;
import org.nmcpye.datarun.jpa.datasubmission.command.SubmissionActor;
import org.nmcpye.datarun.jpa.datasubmission.command.SubmissionCommandService;
import org.nmcpye.datarun.jpa.datasubmission.repository.CurrentSubmissionReader;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal;
import org.nmcpye.datarun.jpa.datatemplate.CanonicalElement;
import org.nmcpye.datarun.jpa.datatemplate.DataType;
import org.nmcpye.datarun.jpa.datatemplate.SemanticType;
import org.nmcpye.datarun.jpa.datatemplate.TemplateElement;
import org.nmcpye.datarun.jpa.datatemplate.repository.CanonicalElementRepository;
import org.nmcpye.datarun.jpa.datatemplate.repository.MetadataUpsertService;
import org.nmcpye.datarun.jpa.team.repository.TeamRepository;
import org.nmcpye.datarun.security.CurrentUserDetails;
import org.nmcpye.datarun.security.CurrentUserDetailsImpl;
import org.nmcpye.datarun.security.CurrentUserDetailsService;
import org.nmcpye.datarun.security.SecurityUtils;
import org.nmcpye.datarun.submission.feed.publisher.DictionaryPublisher;
import org.nmcpye.datarun.submission.normalized.SubmissionNormalizer;
import org.nmcpye.datarun.utils.FormSubmissionDataUtil;
import org.nmcpye.datarun.utils.StoredJson;
import org.nmcpye.datarun.utils.UuidUtils;
import org.nmcpye.datarun.web.filter.LastSeenFilter;
import org.nmcpye.datarun.web.rest.common.BaseReadResource;
import org.nmcpye.datarun.web.rest.common.BaseReadWriteResource;
import org.nmcpye.datarun.web.rest.postgres.JpaBaseResource;
import org.nmcpye.datarun.web.rest.v1.PivotController;
import org.nmcpye.datarun.web.rest.v1.datasubmission.dto.DataSubmissionUploadV1Dto;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Stream;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static org.assertj.core.api.Assertions.assertThat;
import static org.nmcpye.datarun.ArchitectureExceptions.decision;
import static org.nmcpye.datarun.ArchitectureExceptions.designNote;
import static org.nmcpye.datarun.ArchitectureExceptions.event;
import static org.nmcpye.datarun.ArchitectureExceptions.note;
import static org.nmcpye.datarun.ArchitectureExceptions.step;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.ACCESS;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.ACCOUNTS;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.ACTIVITIES;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.ASSIGNMENTS;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.FORMS;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.GENERIC_BASE;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.JOURNAL;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.LISTS;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.OLD_ANALYTICS;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.PLACES;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.SHARED_INFRASTRUCTURE;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.SUBMISSIONS;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.SUBMISSION_FEED;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.TEAMS;
import static org.nmcpye.datarun.ModuleBoundariesTest.Module.WEB_EDGE;

/**
 * The modules, named by concept, their boundaries, and the architectural debt that crosses them. The map, its rules
 * and how the debt shrinks are in {@code docs/agent-context/module-map.md}; this test holds the same lists. Change both
 * together.
 *
 * <p><b>1. The map</b> gives every main class one module: the most specific row that matches it. <b>2. The APIs</b>
 * name what a module offers the others; {@link #EXCEPTIONS} records any exception a decision authorised. <b>3. The
 * rules</b> check every dependency from one module into another, as a pair of top-level classes:
 * {@code origin -> target}. Nested classes and JPA metamodel classes count as the class they belong to.</p>
 * <ul>
 *   <li><b>Debt rules</b> (D1 to D4): today's violations are recorded in the debt store,
 *       {@code src/test/resources/archunit-debt}, one line each. Every line is architectural debt to remove, never
 *       approved design. A new violation fails the build. A recorded one that no longer occurs fails it too, until
 *       its line leaves the store, so the store only shrinks. ArchUnit's {@link FreezingArchRule} keeps the store;
 *       {@code archunit.properties} turns its creation and update off. ArchUnit accepts a line added by hand for a
 *       violation that occurs, so each rule's file is also pinned at its size ({@link #D1_PIN} to {@link #D4_PIN}),
 *       and a file holding more fails.</li>
 *   <li><b>Strict rules</b> (S1 to S3): nothing is recorded, and any violation fails.</li>
 * </ul>
 * <p>Never add a line to the debt store: nothing authorises one. An agent never adds an exception on its own: when a
 * change needs one, it stops and reports. A reviewed design note or decision under {@code docs/} may authorise an
 * exception entry, with its exit, and never a debt line.</p>
 * <p>New code is classified by {@link NewCodeSeamsTest}, whose kinds and seams this test reuses and never copies; its
 * rules keep new code off legacy code, and S1 adds only new code reaching into another module's new code.</p>
 */
class ModuleBoundariesTest {

    private static final String ROOT = "org.nmcpye.datarun";

    private static final JavaClasses MAIN = new ClassFileImporter()
        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
        .importPackages(ROOT);

    // =================================================================================================================
    // 1. The map
    // =================================================================================================================

    enum Module {
        SUBMISSIONS("submissions"),
        JOURNAL("the journal"),
        FORMS("forms"),
        LISTS("lists"),
        ASSIGNMENTS("assignments"),
        TEAMS("teams"),
        ACTIVITIES("activities"),
        PLACES("places"),
        ACCESS("access"),
        ACCOUNTS("accounts"),
        OLD_ANALYTICS("the old analytics"),
        SUBMISSION_FEED("the submission feed"),
        WEB_EDGE("the web edge"),
        SHARED_INFRASTRUCTURE("shared infrastructure"),
        GENERIC_BASE("the generic base");

        final String label;

        Module(String label) {
            this.label = label;
        }

        /** Shared code: any module may use it. */
        boolean shared() {
            return this == SHARED_INFRASTRUCTURE || this == GENERIC_BASE;
        }
    }

    /**
     * Every main class is in exactly one module: that of the most specific row matching it. A class row covers the
     * class, its nested classes and its JPA metamodel class; a package row covers that package ({@code "common"}) or
     * that package and its subpackages ({@code "etl.."}). A class no row covers fails S3. A concept's types are its
     * module's wherever they sit: the enumerations in {@code common.enumeration} each have a row, and the package none,
     * so a new one there fails S3 until it is given its concept.
     */
    static final List<Row> MAP = List.of(
        // Submissions; conflict detection is the write path's
        row("jpa.datasubmission..", SUBMISSIONS),
        row("jpa.intake..", SUBMISSIONS),
        row("jpa.datasubmissionbatching..", SUBMISSIONS),
        row("submission.normalized..", SUBMISSIONS),
        row(FlowStatus.class, SUBMISSIONS),

        // The journal: the only truth for submissions, its tables and stored keys behind its API (step 1)
        row("jpa.datasubmission.revision..", JOURNAL),

        // Forms
        row("jpa.datatemplate..", FORMS),
        row("datatemplateelement..", FORMS),
        row("datatemplateprocessor..", FORMS),
        row("jpa.dataelement..", FORMS),
        row("jpa.option..", FORMS),
        row(ValueTypeRendering.class, FORMS),

        // Lists: Reference entries today
        row("jpa.reference..", LISTS),

        // Assignments, teams, activities
        row("jpa.assignment..", ASSIGNMENTS),
        row("jpa.team..", TEAMS),
        row("jpa.migration..", TEAMS),
        row("jpa.activity..", ACTIVITIES),
        row("jpa.project..", ACTIVITIES),

        // Places
        row("jpa.orgunit..", PLACES),
        row("jpa.orgunitgroup..", PLACES),
        row("jpa.orgunitgroupset..", PLACES),
        row("jpa.oulevel..", PLACES),

        // Access: today the access snapshot built for each request
        row("jpa.accessfilter..", ACCESS),
        row("userdetail..", ACCESS),
        row("security.authorization..", ACCESS),
        row(CurrentUserDetails.class, ACCESS),
        row(CurrentUserDetailsImpl.class, ACCESS),
        row(CurrentUserDetailsService.class, ACCESS),
        row(SecurityUtils.class, ACCESS),
        row(EntityScope.class, ACCESS),
        row(FormPermission.class, ACCESS),

        // Accounts
        row("jpa.user..", ACCOUNTS),
        row("jpa.userauthority..", ACCOUNTS),
        row("jpa.usegroup..", ACCOUNTS),
        row("jpa.userrefreshtoken..", ACCOUNTS),
        row("security..", ACCOUNTS),
        row("service..", ACCOUNTS),

        // The old analytics, retiring, with the outbox
        row("etl..", OLD_ANALYTICS),
        row("outbox..", OLD_ANALYTICS),
        row("jpa.datatemplategenerator..", OLD_ANALYTICS),
        row(CanonicalElement.class, OLD_ANALYTICS),
        row(CanonicalElementRepository.class, OLD_ANALYTICS),
        row(MetadataUpsertService.class, OLD_ANALYTICS),
        row(TemplateElement.class, OLD_ANALYTICS),
        row(SemanticType.class, OLD_ANALYTICS),
        row(DataType.class, OLD_ANALYTICS),
        row(PivotController.class, OLD_ANALYTICS),

        // The submission feed, parked
        row("submission.feed..", SUBMISSION_FEED),

        // The web edge, v1 and v2, with the client contracts that sit elsewhere
        row("web.rest..", WEB_EDGE),
        row("web.v2..", WEB_EDGE),
        row("clientrouteuse..", WEB_EDGE),
        row("apiquery..", WEB_EDGE),
        row("common.feedback..", WEB_EDGE),
        row("jpa.assignment.dto..", WEB_EDGE),
        row("jpa.assignment.mapper..", WEB_EDGE),
        row("jpa.datatemplate.dto..", WEB_EDGE),
        row("jpa.datatemplate.mapper..", WEB_EDGE),
        row("jpa.user.dto..", WEB_EDGE),
        row("jpa.userrefreshtoken.dto..", WEB_EDGE),
        row("service.dto..", WEB_EDGE),
        row(EntitySaveSummaryVM.class, WEB_EDGE),
        row(BaseMapper.class, WEB_EDGE),
        row(BaseDto.class, WEB_EDGE),
        row(ErrorCodeException.class, WEB_EDGE),
        row(IllegalQueryException.class, WEB_EDGE),
        row(FormSubmissionDataUtil.class, WEB_EDGE),
        row(LastSeenFilter.class, WEB_EDGE),

        // Shared infrastructure
        row(ROOT, SHARED_INFRASTRUCTURE),
        row("config..", SHARED_INFRASTRUCTURE),
        row("aop..", SHARED_INFRASTRUCTURE),
        row("management..", SHARED_INFRASTRUCTURE),
        row("web.filter..", SHARED_INFRASTRUCTURE),
        row(FailureShape.class, SHARED_INFRASTRUCTURE),
        row(DatabaseFailures.class, SHARED_INFRASTRUCTURE),
        row(CodeGenerator.class, SHARED_INFRASTRUCTURE),
        row(UuidUtils.class, SHARED_INFRASTRUCTURE),
        row(StoredJson.class, SHARED_INFRASTRUCTURE),
        row(LatinDigits.class, SHARED_INFRASTRUCTURE),

        // The generic base: the inherited object model
        row("common", GENERIC_BASE),
        row("common.repository..", GENERIC_BASE),
        row("common.translation..", GENERIC_BASE),
        row("jpa.common..", GENERIC_BASE),
        row("jpa.auditing..", GENERIC_BASE));

    /**
     * The composition root: shared infrastructure whose job is to wire the modules (caches by entity, the security
     * chain, error reporting). S2 exempts it by this name, and no debt rule records its pairs.
     */
    static final String COMPOSITION_ROOT = ROOT + ".config";

    /**
     * The generic object model: the bases the inherited entities, repositories, services, access filters, generic
     * routes and v1 mappers build on, every one of them, from the root {@code WithIdentifierEntity} down. D4 records
     * every other class that builds on it, the generic base's own included, and no new class may join them: debt grows
     * inside a module this way, where no cross-module rule sees it.
     */
    static final List<Class<?>> GENERIC_OBJECT_MODEL = List.of(
        WithIdentifierEntity.class, AuditableObject.class, IdentifiableObject.class, NameableObject.class,
        SoftDeleteObject.class,
        JpaIdentifiableObject.class, TranslatableIdentifiable.class, JpaSoftDeleteObject.class,
        IdentifiableObjectService.class, SoftDeleteService.class, DefaultIdentifiableObjectService.class,
        JpaIdentifiableObjectService.class, DefaultJpaIdentifiableService.class, DefaultJpaSoftDeleteService.class,
        IdentifiableObjectRepository.class, JpaIdentifiableRepository.class, BaseJpaIdentifiableRepository.class,
        BaseJpaIdentifiableRepositoryImpl.class,
        AccessFilter.class,
        BaseReadResource.class, BaseReadWriteResource.class, JpaBaseResource.class,
        BaseMapper.class, BaseDto.class);

    // =================================================================================================================
    // 2. The APIs and the exceptions
    // =================================================================================================================

    /**
     * What a module offers the others: a class with its nested types, a package ({@code "x"}), or a package with its
     * subpackages ({@code "x.."}). Rows are added only by a step's reviewed design note, for types designed by job;
     * never by relabelling today's internals, which would shrink the debt with no code change. A row names only what is
     * really API: {@code SubmissionCommand} is not, while its variants carry the v1 payload, the entity and uids
     * ({@link NewCodeSeamsTest} refuses it too); the normalizer's package is, and its JDBC readers
     * ({@code submission.normalized.jdbc}, which read forms, places, lists and accounts by SQL) are not.
     * {@link NewCodeSeamsTest#SEAMS} also count: a seam open to some new code only ({@code CurrentUserDetails},
     * {@code DomainUserDetailsService}) is open from there alone.
     */
    static final List<Api> APIS = List.of(
        api(SUBMISSIONS, SubmissionCommandService.class),
        api(SUBMISSIONS, SubmissionActor.class),
        api(SUBMISSIONS, HeldDecisionResult.class),
        api(SUBMISSIONS, CurrentSubmissionReader.class),
        api(SUBMISSIONS, "submission.normalized"),
        api(JOURNAL, SubmissionJournal.class),
        api(FORMS, ValueType.class),
        api(OLD_ANALYTICS, "outbox.processing.."));

    /**
     * Exceptions, each a recorded decision and never a convenience: the rule; the pair (for D4, the class and the model
     * type it builds on); what authorised it, a tracked file under {@code docs/} that records the decision; why; and
     * its exit, one of a closed set: a readiness step, a tracked note, or a named event
     * ({@link ArchitectureExceptions}). An exception never enters the debt store. S3 fails on a missing field, an
     * authority or note the build can't find, a pair its rule would not report, and a pair that no longer occurs, so
     * the list only shrinks. An agent never adds one on its own.
     */
    static final List<ExceptionEntry> EXCEPTIONS = List.of(
        parkedFeed("submission.feed.publisher.DictionaryPublisher",
            "submission.normalized.jdbc.FormDefinitionJdbcReader"),
        parkedFeed("submission.feed.publisher.FeedWriter", "submission.normalized.jdbc.FormDefinitionJdbcReader"),
        parkedFeed("submission.feed.publisher.FeedWriter", "submission.normalized.jdbc.Placement"),
        parkedFeed("submission.feed.publisher.FeedWriter", "submission.normalized.jdbc.PlacementJdbcResolver"),
        parkedFeed("submission.feed.publisher.FeedWriter", "submission.normalized.jdbc.ReferenceEntryJdbcResolver"),
        parkedFeed("submission.feed.publisher.FeedWriter", "submission.normalized.jdbc.StoredSubmissionJdbcReader"),
        parkedFeed("submission.feed.publisher.FeedWriter", "submission.normalized.jdbc.UserJdbcResolver"),
        parkedFeed("submission.feed.publisher.FormDefinitions", "submission.normalized.jdbc.FormDefinitionJdbcReader"),
        parkedFeed("submission.feed.publisher.Reconcile", "submission.normalized.jdbc.StoredSubmissionJdbcReader"),
        parkedFeed("submission.feed.publisher.SubmissionPublisher",
            "submission.normalized.jdbc.StoredSubmissionJdbcReader"));

    /**
     * S1: the parked feed reads through the normalizer's JDBC readers, which are submissions' internals, not its API.
     * The approved design parks the feed (N63, recorded in its README); whether it returns or retires decides these.
     */
    private static ExceptionEntry parkedFeed(String origin, String target) {
        return new ExceptionEntry(Rule.S1, ROOT + "." + origin, ROOT + "." + target,
            designNote("docs/features/submission-feed/README.md"),
            "the parked feed reads stored submissions, form definitions, placements, list entries and users through "
                + "the normalizer's JDBC readers; it is switched off and has never published",
            event(Event.THE_FEEDS_FATE));
    }

    // =================================================================================================================
    // 3. The rules
    // =================================================================================================================

    /** The rules an exception can name. A debt rule's text keys its file in the debt store: never change it. */
    enum Rule {
        D1("modules reach each other only through their APIs"),
        D2("the web edge reaches modules only through their APIs"),
        D3("the generic base reaches no module"),
        D4("no class builds on the generic object model"),
        S1("new code reaches another module's new code only through its API"),
        S2("shared infrastructure reaches no module, the composition root aside");

        final String text;

        Rule(String text) {
            this.text = text;
        }

        boolean debt() {
            return name().startsWith("D");
        }
    }

    /** D1: legacy code of a concept module: not new code, not the web edge, not shared. */
    static final DescribedPredicate<JavaClass> LEGACY_CONCEPT_CODE = DescribedPredicate.describe(
        "legacy code of a concept module", c -> moduleOf(c).filter(m -> m != WEB_EDGE && !m.shared()).isPresent()
            && !isNewCode(c));

    /** D2: the web edge's legacy code: the v1 controllers and the client contracts. */
    static final DescribedPredicate<JavaClass> LEGACY_EDGE_CODE = DescribedPredicate.describe(
        "the web edge's legacy code", c -> moduleOf(c).filter(m -> m == WEB_EDGE).isPresent() && !isNewCode(c));

    /** D3. */
    static final DescribedPredicate<JavaClass> GENERIC_BASE_CODE = DescribedPredicate.describe(
        "the generic base", c -> moduleOf(c).filter(m -> m == GENERIC_BASE).isPresent());

    /** D4: every class but the model's own types, the generic base's other classes included. */
    static final DescribedPredicate<JavaClass> OUTSIDE_THE_GENERIC_OBJECT_MODEL = DescribedPredicate.describe(
        "classes outside the generic object model", c -> moduleOf(c).isPresent()
            && GENERIC_OBJECT_MODEL.stream().noneMatch(model -> topLevel(c).equals(model.getName())));

    /** S1. */
    static final DescribedPredicate<JavaClass> NEW_CODE = DescribedPredicate.describe(
        "new code", ModuleBoundariesTest::isNewCode);

    /** S2. */
    static final DescribedPredicate<JavaClass> SHARED_INFRASTRUCTURE_BUT_THE_COMPOSITION_ROOT =
        DescribedPredicate.describe("shared infrastructure, the composition root aside",
            c -> moduleOf(c).filter(m -> m == SHARED_INFRASTRUCTURE).isPresent() && !inCompositionRoot(c));

    static DescribedPredicate<JavaClass> checked(Rule rule) {
        return switch (rule) {
            case D1 -> LEGACY_CONCEPT_CODE;
            case D2 -> LEGACY_EDGE_CODE;
            case D3 -> GENERIC_BASE_CODE;
            case D4 -> OUTSIDE_THE_GENERIC_OBJECT_MODEL;
            case S1 -> NEW_CODE;
            case S2 -> SHARED_INFRASTRUCTURE_BUT_THE_COMPOSITION_ROOT;
        };
    }

    /** The rule on these classes, with the exceptions recorded for it. */
    static ArchRule rule(Rule rule, DescribedPredicate<JavaClass> checkedClasses, List<ExceptionEntry> exceptions) {
        List<ExceptionEntry> own = exceptions.stream().filter(e -> e.rule() == rule).toList();
        ArchCondition<JavaClass> condition = switch (rule) {
            case D1, D2 -> pairs("reach other modules only through their APIs",
                (origin, target) -> violates(rule, origin, target) && !excepted(own, origin, target));
            case D3, S2 -> pairs("reach no module",
                (origin, target) -> violates(rule, origin, target) && !excepted(own, origin, target));
            case S1 -> pairs("reach another module's new code only through its API",
                (origin, target) -> violates(rule, origin, target) && !excepted(own, origin, target));
            case D4 -> buildOnTheGenericObjectModelOnlyAsExcepted(own);
        };
        return classes().that(checkedClasses).should(condition).as(rule.text);
    }

    /**
     * Whether the rule reports a dependency of a class it checks, before its exceptions. D1, D2: into another module,
     * outside its API and the seams. S1: the same, into another module's new code. D3, S2: into any module, APIs and
     * seams included.
     */
    static boolean violates(Rule rule, JavaClass origin, JavaClass target) {
        if (crossedInto(origin, target).isEmpty()) {
            return false;
        }
        return switch (rule) {
            case D1, D2 -> !inApi(target) && !seamAllows(origin, target);
            case S1 -> isNewCode(target) && !inApi(target) && !seamAllows(origin, target);
            case D3, S2 -> true;
            case D4 -> false;
        };
    }

    /*
     * The pins: the exact number of lines each debt rule's file in the store holds. ArchUnit accepts a line added by hand
     * for a violation that occurs; a pin refuses it. The check is equality, not a maximum: a shrink that leaves its pin
     * unlowered fails too, so a shrink can never leave room for lines to be added back. Lower the pin in the commit that
     * shrinks its file, to the file's new size. Never raise a pin.
     */

    /** D1's pin, in pairs. Lower it with each shrink; never raise it. */
    static final int D1_PIN = 260;

    /** D2's pin, in pairs. Lower it with each shrink; never raise it. */
    static final int D2_PIN = 125;

    /** D3's pin, in pairs. Lower it with each shrink; never raise it. */
    static final int D3_PIN = 35;

    /** D4's pin, in classes. Lower it with each shrink; never raise it. */
    static final int D4_PIN = 105;

    static int pin(Rule rule) {
        return switch (rule) {
            case D1 -> D1_PIN;
            case D2 -> D2_PIN;
            case D3 -> D3_PIN;
            case D4 -> D4_PIN;
            case S1, S2 -> throw new IllegalArgumentException(rule + " records no debt");
        };
    }

    /**
     * A debt rule: its file in the store holds exactly its pin's number of lines; today's violations are the store's
     * lines; a new one fails, and so does a line no longer met.
     */
    private static void checkAgainstTheDebtStore(Rule rule) throws IOException {
        assertThat(storedLines(rule).size())
            .as("%s's lines in the debt store must equal its pin: after a shrink, lower the pin to the new size in the "
                + "same commit; never raise it", rule)
            .isEqualTo(pin(rule));
        FreezingArchRule.freeze(rule(rule, checked(rule), EXCEPTIONS)).check(MAIN);
    }

    /** The debt store: {@code archunit.properties}' path, unless an {@code archunit.} system property overrides it. */
    private static Path debtStore() {
        return Path.of(ArchConfiguration.get().getProperty("freeze.store.default.path"));
    }

    /** A debt rule's lines in the store, blank lines aside. The store must hold the rule. */
    private static List<String> storedLines(Rule rule) throws IOException {
        Properties stored = new Properties();
        try (Reader reader = Files.newBufferedReader(debtStore().resolve("stored.rules"))) {
            stored.load(reader);
        }
        String file = stored.getProperty(rule.text);
        assertThat(file).as(rule + "'s file in the debt store").isNotNull();
        return Files.readAllLines(debtStore().resolve(file)).stream().filter(l -> !l.isBlank()).toList();
    }

    // The tests: the debt rules on the main classes.

    /** D1: the concept modules' legacy code reaches other modules only through their APIs, beyond its debt. */
    @Test
    void d1ModulesReachEachOtherOnlyThroughTheirApisBeyondTheirDebt() throws IOException {
        checkAgainstTheDebtStore(Rule.D1);
    }

    /** D2: the web edge's legacy code reaches modules only through their APIs, beyond its debt. */
    @Test
    void d2TheWebEdgeReachesModulesOnlyThroughTheirApisBeyondItsDebt() throws IOException {
        checkAgainstTheDebtStore(Rule.D2);
    }

    /** D3: the generic base reaches no module, beyond its debt. */
    @Test
    void d3TheGenericBaseReachesNoModuleBeyondItsDebt() throws IOException {
        checkAgainstTheDebtStore(Rule.D3);
    }

    /** D4: no class builds on the generic object model beyond those recorded as debt. */
    @Test
    void d4NoClassBuildsOnTheGenericObjectModelBeyondItsDebt() throws IOException {
        checkAgainstTheDebtStore(Rule.D4);
    }

    /**
     * Prints the recorded debt per module on each run, so that its trend is visible: the pairs from each module into
     * others and into it from others (D1 to D3), and its classes on the generic object model (D4). The store must hold
     * every debt rule.
     */
    @Test
    void theDebtPerModuleIsPrinted() throws IOException {
        Path store = debtStore();
        Map<Module, int[]> perModule = new EnumMap<>(Module.class);
        Map<Rule, Integer> perRule = new EnumMap<>(Rule.class);
        int gone = 0;
        for (Rule rule : Rule.values()) {
            if (!rule.debt()) {
                continue;
            }
            List<String> lines = storedLines(rule);
            perRule.put(rule, lines.size());
            for (String line : lines) {
                String[] classes = rule == Rule.D4 ? new String[] {line.split(" ", 2)[0]} : line.split(" -> ", 2);
                for (int side = 0; side < classes.length; side++) {
                    Optional<Module> module = moduleOfName(classes[side]);
                    if (module.isEmpty()) {
                        gone++;
                        continue;
                    }
                    perModule.computeIfAbsent(module.get(), m -> new int[3])[rule == Rule.D4 ? 2 : side]++;
                }
            }
        }
        StringBuilder report = new StringBuilder("Architectural debt recorded in ").append(store)
            .append(", per module: pairs to other modules, pairs from other modules (D1 to D3); classes on the generic")
            .append(" object model (D4)\n");
        perModule.forEach((module, counts) -> report.append(String.format("  %-30s %4d out %4d in %4d on the model%n",
            module.label, counts[0], counts[1], counts[2])));
        report.append("  per rule: ").append(perRule);
        if (gone > 0) {
            report.append(", and ").append(gone).append(" names of classes no longer here");
        }
        System.out.println(report);
    }

    /**
     * Prints the composition root's pairs on each run, by the module they reach. It is exempt from every rule, so
     * nothing records or checks them: their growth shows here, never as a failure.
     */
    @Test
    void theCompositionRootsPairsArePrinted() {
        ArchRule wiring = classes().that(DescribedPredicate.describe("the composition root",
                ModuleBoundariesTest::inCompositionRoot))
            .should(pairs("reach no module", (origin, target) -> crossedInto(origin, target).isPresent()))
            .allowEmptyShould(true);
        List<String> pairs = details(wiring, MAIN);
        Map<Module, List<String>> byModule = new EnumMap<>(Module.class);
        for (String pair : pairs) {
            Module into = moduleOfName(pair.split(" -> ", 2)[1]).orElseThrow();
            byModule.computeIfAbsent(into, m -> new ArrayList<>()).add(pair);
        }
        StringBuilder report = new StringBuilder("The composition root (").append(COMPOSITION_ROOT)
            .append("..), exempt from every rule: ").append(pairs.size()).append(" pairs into modules\n");
        byModule.forEach((module, intoModule) -> {
            report.append(String.format("  into %s: %d%n", module.label, intoModule.size()));
            intoModule.forEach(pair -> report.append("    ").append(pair).append('\n'));
        });
        System.out.println(report);
    }

    // The tests: the strict rules on the main classes.

    /** S1: new code reaches another module's new code only through its API. */
    @Test
    void s1NewCodeReachesOtherModulesNewCodeOnlyThroughTheirApis() {
        rule(Rule.S1, checked(Rule.S1), EXCEPTIONS).check(MAIN);
    }

    /** S2: shared infrastructure reaches no module, the composition root aside. */
    @Test
    void s2SharedInfrastructureReachesNoModule() {
        rule(Rule.S2, checked(Rule.S2), EXCEPTIONS).check(MAIN);
    }

    /** S3: unclassified code would escape every rule. */
    @Test
    void s3EveryMainClassHasOneModule() {
        List<String> unclassified = MAIN.stream()
            .filter(c -> !c.getSimpleName().equals("package-info"))
            .filter(c -> moduleOf(c).isEmpty())
            .map(JavaClass::getName).sorted().toList();
        assertThat(MAIN.size()).as("classes imported").isGreaterThan(300);
        assertThat(unclassified).as("main classes no row covers (add a row to MAP)").isEmpty();
        assertThat(MAP.stream().map(Row::target).distinct().count()).as("rows naming the same target")
            .isEqualTo(MAP.size());
    }

    /**
     * S3: the map refines {@link NewCodeSeamsTest}'s kinds and changes none. Retiring and transitional code is the old
     * analytics', client contracts are the web edge's, and neutral infrastructure is shared.
     */
    @Test
    void s3TheMapAgreesWithTheKinds() {
        Map<Kind, Module> owner = Map.of(Kind.RETIRING, OLD_ANALYTICS, Kind.TRANSITIONAL, OLD_ANALYTICS,
            Kind.CLIENT_CONTRACT, WEB_EDGE, Kind.NEUTRAL, SHARED_INFRASTRUCTURE);
        List<String> disagreeing = MAIN.stream()
            .filter(c -> !c.getSimpleName().equals("package-info"))
            .filter(c -> NewCodeSeamsTest.kindOf(c).map(owner::get)
                .filter(module -> !moduleOf(c).equals(Optional.of(module))).isPresent())
            .map(c -> c.getName() + " is " + NewCodeSeamsTest.kindOf(c).orElseThrow().label + " in "
                + moduleOf(c).map(m -> m.label).orElse("no module"))
            .sorted().toList();
        assertThat(disagreeing).as("classes whose module contradicts their kind").isEmpty();
    }

    /** S3: every API row names something in its module that exists. */
    @Test
    void s3EveryApiRowNamesSomethingInItsModule() {
        assertThat(APIS.stream().map(Api::target).distinct().count()).as("API rows naming the same target")
            .isEqualTo(APIS.size());
        for (Api api : APIS) {
            List<JavaClass> named = MAIN.stream().filter(api::covers).toList();
            assertThat(named).as(api.target() + ": names no class").isNotEmpty();
            assertThat(named).as(api.target() + ": all in " + api.module().label)
                .allSatisfy(c -> assertThat(moduleOf(c)).contains(api.module()));
        }
    }

    /** S3: every exception is a recorded decision, complete, that its rule would otherwise report, and still occurs. */
    @Test
    void s3EveryExceptionIsARecordedDecisionThatStillOccurs() {
        assertThat(EXCEPTIONS.stream().map(e -> e.rule() + " " + e.pair()).distinct().count())
            .as("exceptions listed twice").isEqualTo(EXCEPTIONS.size());
        for (ExceptionEntry exception : EXCEPTIONS) {
            assertThat(problemsOf(exception, MAIN)).as(exception.rule() + " " + exception.pair()).isEmpty();
        }
    }

    /** S3: every exit an exception may name is recorded in a tracked file: the readiness steps and each event. */
    @Test
    void s3EveryExitIsRecorded() {
        assertThat(ArchitectureExceptions.trackedFileProblem(ReadinessStep.RECORD)).as("the readiness steps")
            .isEmpty();
        for (Event event : Event.values()) {
            assertThat(ArchitectureExceptions.trackedFileProblem(event.record)).as(event.name()).isEmpty();
        }
    }

    /** S3: the composition root's exemption names classes that exist. */
    @Test
    void s3TheCompositionRootExists() {
        assertThat(MAIN.stream().filter(ModuleBoundariesTest::inCompositionRoot)).as(COMPOSITION_ROOT).isNotEmpty()
            .allSatisfy(c -> assertThat(moduleOf(c)).contains(SHARED_INFRASTRUCTURE));
    }

    // The tests: the rules can fail.

    /**
     * A pair outside the APIs is caught, once per pair; what an API, shared code or a recorded exception allows is
     * not. A class building on the model is caught. An exception fails with a field missing, an authority or a note
     * the build can't find, free text for its exit, or a pair its rule would not report.
     */
    @Test
    void theRulesCatchALeak() {
        JavaClasses classes = new ClassFileImporter().importClasses(Leak.class, ModelLeak.class, DataSubmission.class);
        DescribedPredicate<JavaClass> leak = belongToAnyOf(Leak.class);
        String from = ModuleBoundariesTest.class.getName() + " -> ";
        Authority tracked = designNote("docs/agent-context/module-map.md#exceptions");
        List<ExceptionEntry> exceptions = List.of(
            new ExceptionEntry(Rule.D1, Leak.class, TeamRepository.class, tracked, "for this test",
                step(ReadinessStep.TEAMS)),
            new ExceptionEntry(Rule.S2, Leak.class, TeamRepository.class, tracked, "for this test",
                step(ReadinessStep.TEAMS)));

        assertThat(details(rule(Rule.D1, leak, exceptions), classes))
            .containsExactly(from + DataSubmission.class.getName(), from + DictionaryPublisher.class.getName(),
                from + DataSubmissionUploadV1Dto.class.getName());
        assertThat(details(rule(Rule.S2, leak, exceptions), classes))
            .containsExactly(from + DataSubmission.class.getName(), from + SubmissionCommandService.class.getName(),
                from + DictionaryPublisher.class.getName(), from + SubmissionNormalizer.class.getName(),
                from + DataSubmissionUploadV1Dto.class.getName());
        assertThat(details(rule(Rule.S1, leak, exceptions), classes))
            .containsExactly(from + DictionaryPublisher.class.getName());
        assertThat(details(rule(Rule.D4, belongToAnyOf(ModelLeak.class), exceptions), classes))
            .containsExactly(ModuleBoundariesTest.class.getName() + " builds on the generic object model");
        assertThat(OUTSIDE_THE_GENERIC_OBJECT_MODEL.test(MAIN.get(IdScheme.class)))
            .as("D4 checks the generic base's own classes").isTrue();
        assertThat(GENERIC_OBJECT_MODEL).as("D4 leaves the model's own types out")
            .noneMatch(model -> OUTSIDE_THE_GENERIC_OBJECT_MODEL.test(MAIN.get(model)));

        assertThat(problemsOf(new ExceptionEntry(Rule.S2, Leak.class, DataSubmission.class, null, " ", null),
            classes)).containsExactly("authorised by: missing", "reason: blank", "exit: missing");
        String untracked = "not a tracked file under docs/ (the private review notes are outside the repository, so "
            + "the build can't check them): ";
        assertThat(problemsOf(new ExceptionEntry(Rule.S2, Leak.class, DataSubmission.class,
            designNote(".review/data-chain/02-owner-notes.md"), "a reason", note("never")), classes))
            .as("an owner's note in the private review notes, and never").containsExactly(
                "authorised by: " + untracked + ".review/data-chain/02-owner-notes.md", "exit: " + untracked + "never");
        assertThat(problemsOf(new ExceptionEntry(Rule.S2, Leak.class, DataSubmission.class,
            designNote("docs/agent-context/no-such-note.md"), "a reason", note("TBD")), classes))
            .as("an unknown note, and TBD").containsExactly(
                "authorised by: no such file: docs/agent-context/no-such-note.md", "exit: " + untracked + "TBD");
        assertThat(problemsOf(new ExceptionEntry(Rule.S2, Leak.class, DataSubmission.class,
            decision("docs/agent-context/module-map.md#no-such-heading"), "a reason", note("2027-01-31")), classes))
            .as("a decision outside a decision record, a heading that isn't there, and a date").containsExactly(
                "authorised by: no such heading in docs/agent-context/module-map.md: #no-such-heading",
                "authorised by: a decision is a record under docs/features/<feature>/adr/: "
                    + "docs/agent-context/module-map.md#no-such-heading",
                "exit: " + untracked + "2027-01-31");
        assertThat(problemsOf(new ExceptionEntry(Rule.S1, Leak.class, DataSubmission.class, tracked, "a reason",
            step(ReadinessStep.JOURNAL_API)), classes)).as("a pair its rule doesn't check").containsExactly(
                "not code S1 checks: " + Leak.class.getName(),
                "not a violation of S1: the rule would not report it");
        assertThat(problemsOf(new ExceptionEntry(Rule.S2, Leak.class, DataSubmission.class, tracked, "a reason",
            event(Event.THE_FEEDS_FATE)), classes)).as("a complete exception").isEmpty();
        assertThat(problemsOf(new ExceptionEntry(Rule.S2, Leak.class, DataSubmission.class,
            designNote("docs/features/submissions/README.md"), "a reason",
            note("docs/agent-context/legacy-seams.md#exit-register")), classes)).as("a note for its exit").isEmpty();
    }

    /**
     * The journal is its own module, reached only through its API (step 1's freeze): its statements and its shapes,
     * which read and write its tables and stored keys, are internals that every rule reports when another module
     * reaches them, legacy code (D1) and new code (S1) alike, while its API is open to both.
     */
    @Test
    void theJournalIsReachedOnlyThroughItsApi() {
        String journal = ROOT + ".jpa.datasubmission.revision.";
        JavaClass api = MAIN.get(SubmissionJournal.class);
        JavaClass statements = MAIN.get(journal + "ItemReader");
        JavaClass shapes = MAIN.get(journal + "ItemShapes");
        JavaClass writer = MAIN.get(journal + "RowChangeRecorder");
        JavaClass writePath = MAIN.get(ROOT + ".jpa.datasubmission.service.DefaultDataSubmissionService");
        JavaClass conflictDetection = MAIN.get(ROOT + ".jpa.datasubmission.conflict.ConflictDetection");

        assertThat(Stream.of(api, statements, shapes, writer).map(ModuleBoundariesTest::moduleOf))
            .containsOnly(Optional.of(JOURNAL));
        assertThat(moduleOf(writePath)).contains(SUBMISSIONS);
        assertThat(LEGACY_CONCEPT_CODE.test(writePath)).as("the write path is legacy code, D1's").isTrue();
        assertThat(NEW_CODE.test(conflictDetection)).as("conflict detection is new code, S1's").isTrue();
        for (JavaClass internal : List.of(statements, shapes, writer)) {
            assertThat(violates(Rule.D1, writePath, internal)).as("D1 into " + internal.getSimpleName()).isTrue();
            assertThat(violates(Rule.S1, conflictDetection, internal)).as("S1 into " + internal.getSimpleName())
                .isTrue();
        }
        assertThat(violates(Rule.D1, writePath, api)).as("D1 into the API").isFalse();
        assertThat(violates(Rule.S1, conflictDetection, api)).as("S1 into the API").isFalse();
    }

    /**
     * The journal reaches shared code only (step 1's note), not even another module's API, so the modules that read
     * it are never read by it in return.
     */
    @Test
    void theJournalReachesSharedCodeOnly() {
        ArchRule journalReachesNoModule = classes()
            .that(DescribedPredicate.describe("the journal", c -> moduleOf(c).equals(Optional.of(JOURNAL))))
            .should(pairs("reach no module", (origin, target) -> crossedInto(origin, target).isPresent()));
        assertThat(details(journalReachesNoModule, MAIN)).isEmpty();
    }

    /**
     * Stands for code in the application's package, shared infrastructure: one dependency of each kind. The pairs come
     * out sorted, one per pair however many dependencies it holds.
     */
    @SuppressWarnings("unused")
    static final class Leak {
        DataSubmission internal;
        SubmissionCommandService api;
        FailureShape shared;
        TeamRepository excepted;
        DictionaryPublisher otherNewCode;
        SubmissionNormalizer otherNewCodesApi;

        DataSubmissionUploadV1Dto edge(DataSubmissionUploadV1Dto payload, DataSubmission again) {
            return payload;
        }
    }

    /** Stands for a class that builds on the generic object model. */
    abstract static class ModelLeak implements IdentifiableObject<String> {
    }

    // The map's and the rules' mechanics.

    /** A row of the map: a package pattern or a class name, and its module. */
    record Row(String target, boolean isClass, Module module) {

        /** For a package row: how specific it is, or -1 when it does not cover the package. */
        int specificity(String packageName) {
            boolean withSubpackages = target.endsWith("..");
            String base = withSubpackages ? target.substring(0, target.length() - 2) : target;
            boolean covers = packageName.equals(base) || (withSubpackages && packageName.startsWith(base + "."));
            return covers ? 2 * base.length() + (withSubpackages ? 0 : 1) : -1;
        }
    }

    private static Row row(String relativePackage, Module module) {
        return new Row(relativePackage.equals(ROOT) ? ROOT : ROOT + "." + relativePackage, false, module);
    }

    private static Row row(Class<?> type, Module module) {
        return new Row(type.getName(), true, module);
    }

    /**
     * An API row: a class with its nested types, a package ({@code "x"}), or a package with its subpackages
     * ({@code "x.."}).
     */
    record Api(Module module, String target, boolean isClass) {

        boolean covers(JavaClass javaClass) {
            if (isClass) {
                return topLevel(javaClass).equals(target);
            }
            String packageName = javaClass.getPackageName();
            if (target.endsWith("..")) {
                String base = target.substring(0, target.length() - 2);
                return packageName.equals(base) || packageName.startsWith(base + ".");
            }
            return packageName.equals(target);
        }
    }

    private static Api api(Module module, Class<?> type) {
        return new Api(module, type.getName(), true);
    }

    private static Api api(Module module, String relativePackage) {
        return new Api(module, ROOT + "." + relativePackage, false);
    }

    /**
     * An exception, a recorded decision: the rule it is made from; the origin class (nested classes and its metamodel
     * included) and the target class, or for D4 the model type the origin builds on; the tracked file that authorised
     * it; why; and what retires it ({@link ArchitectureExceptions}).
     */
    record ExceptionEntry(Rule rule, String origin, String target, Authority authorisedBy, String reason, Exit exit) {

        ExceptionEntry(Rule rule, Class<?> origin, Class<?> target, Authority authorisedBy, String reason, Exit exit) {
            this(rule, origin.getName(), target.getName(), authorisedBy, reason, exit);
        }

        String pair() {
            return origin + " -> " + target;
        }

        boolean covers(JavaClass from, JavaClass to) {
            return belongsTo(from, origin) && belongsTo(to, target);
        }
    }

    /** What is wrong with an exception, against these classes: nothing, for a complete one that still applies. */
    static List<String> problemsOf(ExceptionEntry exception, JavaClasses classes) {
        List<String> problems = new ArrayList<>();
        if (exception.rule() == null || exception.origin() == null || exception.target() == null) {
            problems.add("rule and pair: missing");
            return problems;
        }
        problems.addAll(ArchitectureExceptions.problemsOf(exception.authorisedBy(), exception.reason(),
            exception.exit()));
        if (!classes.contain(exception.origin()) || !classes.contain(exception.target())) {
            problems.add("names a class not in this build");
            return problems;
        }
        JavaClass origin = classes.get(exception.origin());
        JavaClass target = classes.get(exception.target());
        if (!checked(exception.rule()).test(origin)) {
            problems.add("not code " + exception.rule() + " checks: " + origin.getName());
        }
        if (exception.rule() == Rule.D4) {
            if (GENERIC_OBJECT_MODEL.stream().noneMatch(model -> model.getName().equals(exception.target()))
                || !origin.isAssignableTo(exception.target())) {
                problems.add("D4: the origin does not build on this model type");
            }
            return problems;
        }
        if (!violates(exception.rule(), origin, target)) {
            problems.add("not a violation of " + exception.rule() + ": the rule would not report it");
        }
        boolean occurs = classes.stream().flatMap(c -> c.getDirectDependenciesFromSelf().stream())
            .anyMatch(d -> exception.covers(d.getOriginClass(), d.getTargetClass().getBaseComponentType()));
        if (!occurs) {
            problems.add("no longer occurs: remove it");
        }
        return problems;
    }

    /** Whether the class is the type, a class nested in it, or its JPA metamodel class. */
    private static boolean belongsTo(JavaClass javaClass, String typeName) {
        return javaClass.getName().equals(typeName) || javaClass.getName().startsWith(typeName + "$")
            || topLevel(javaClass).equals(typeName);
    }

    private static final Map<String, Optional<Module>> MODULE_BY_CLASS = new ConcurrentHashMap<>();

    /** The module of the most specific row covering the class: a class row first, then the most specific package. */
    static Optional<Module> moduleOf(JavaClass javaClass) {
        return MODULE_BY_CLASS.computeIfAbsent(javaClass.getName(), name -> {
            String top = topLevel(javaClass);
            Optional<Row> byClass = MAP.stream().filter(r -> r.isClass() && r.target().equals(top)).findFirst();
            if (byClass.isPresent()) {
                return byClass.map(Row::module);
            }
            String packageName = javaClass.getPackageName();
            return MAP.stream().filter(r -> !r.isClass() && r.specificity(packageName) >= 0)
                .max(Comparator.comparingInt(r -> r.specificity(packageName))).map(Row::module);
        });
    }

    /** The module of a main class named in the debt store, if it is still here. */
    private static Optional<Module> moduleOfName(String className) {
        return MAIN.contain(className) ? moduleOf(MAIN.get(className)) : Optional.empty();
    }

    /** The top-level class a class belongs to: nested classes and JPA metamodel classes count as their owner. */
    static String topLevel(JavaClass javaClass) {
        String top = javaClass.getName().split("\\$", 2)[0];
        return top.endsWith("_") ? top.substring(0, top.length() - 1) : top;
    }

    private static boolean isNewCode(JavaClass javaClass) {
        return NewCodeSeamsTest.kindOf(javaClass.getBaseComponentType()).orElse(null) == Kind.NEW_CODE;
    }

    private static boolean inCompositionRoot(JavaClass javaClass) {
        String packageName = javaClass.getPackageName();
        return packageName.equals(COMPOSITION_ROOT) || packageName.startsWith(COMPOSITION_ROOT + ".");
    }

    private static boolean inApi(JavaClass target) {
        Optional<Module> module = moduleOf(target);
        return module.isPresent() && APIS.stream().anyMatch(api -> api.module() == module.get() && api.covers(target));
    }

    /** A seam {@link NewCodeSeamsTest} allows, from where it allows it. */
    private static boolean seamAllows(JavaClass origin, JavaClass target) {
        return NewCodeSeamsTest.SEAMS.stream().anyMatch(seam -> seam.allows(origin, target));
    }

    /** The module a dependency reaches into, if it leaves the origin's module for one that is not shared. */
    private static Optional<Module> crossedInto(JavaClass origin, JavaClass target) {
        Optional<Module> to = moduleOf(target);
        return to.filter(m -> !m.shared() && !moduleOf(origin).equals(Optional.of(m)));
    }

    private static boolean excepted(List<ExceptionEntry> exceptions, JavaClass origin, JavaClass target) {
        return exceptions.stream().anyMatch(e -> e.covers(origin, target));
    }

    /** D4: each class that builds on the generic object model, unless an exception covers it. */
    private static ArchCondition<JavaClass> buildOnTheGenericObjectModelOnlyAsExcepted(
        List<ExceptionEntry> exceptions) {
        return lines("build on the generic object model only as excepted", origin -> {
            boolean builds = GENERIC_OBJECT_MODEL.stream().anyMatch(origin::isAssignableTo);
            boolean excepted = exceptions.stream().anyMatch(e -> belongsTo(origin, e.origin()));
            return builds && !excepted ? Stream.of(topLevel(origin) + " builds on the generic object model")
                : Stream.empty();
        });
    }

    /** A violation is a pair of top-level classes, {@code origin -> target}. */
    private static ArchCondition<JavaClass> pairs(String description, PairTest violates) {
        return lines(description, origin -> origin.getDirectDependenciesFromSelf().stream()
            .map(dependency -> dependency.getTargetClass().getBaseComponentType())
            .filter(target -> violates.test(origin, target))
            .map(target -> topLevel(origin) + " -> " + topLevel(target)));
    }

    /** Each violation is one line, reported once, in order: the debt store's unit. */
    private static ArchCondition<JavaClass> lines(String description,
                                                  Function<JavaClass, Stream<String>> violations) {
        return new ArchCondition<>(description) {
            private final Set<String> lines = new TreeSet<>();

            @Override
            public void init(Collection<JavaClass> allObjectsToTest) {
                lines.clear();
            }

            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                violations.apply(javaClass).forEach(lines::add);
            }

            @Override
            public void finish(ConditionEvents events) {
                lines.forEach(line -> events.add(SimpleConditionEvent.violated(line, line)));
            }
        };
    }

    @FunctionalInterface
    private interface PairTest {
        boolean test(JavaClass origin, JavaClass target);
    }

    private static List<String> details(ArchRule rule, JavaClasses classes) {
        return rule.evaluate(classes).getFailureReport().getDetails();
    }
}
