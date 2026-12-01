package org.nmcpye.datarun.submission.normalized;

/**
 * A condition in a stored submission that the normalizer met and handled without failing, counted per submission in
 * {@link NormalizedSubmission#flags()}, so that no caller fails on the data. The counts are server monitoring
 * (integrity check 12 and a metric, feed contract 4), never part of the feed: downstream sees what they count in the
 * published values themselves, such as the unmapped values.
 */
public enum NormalizationFlag {
    /** No definition of the submission's form is stored: every value is unmapped. Counted once. */
    FORM_MISSING,
    /**
     * The pinned form version is not among the form's stored versions: values resolve through the other versions,
     * newest first, and the result names no pinned version. Counted once.
     */
    PINNED_VERSION_MISSING,
    /** Values unmapped because no version defines their path. */
    PATH_NOT_IN_FORM,
    /** Values unmapped because their path is a plain section. */
    SECTION_HOLDS_VALUE,
    /** Values unmapped because their path is a repeating section and they are not rows. */
    REPEATING_SECTION_HOLDS_NON_ROWS,
    /** Values unmapped because their field's data element no longer exists. */
    FIELD_WITHOUT_ID,
    /** Values unmapped because their row (or the submission) already has a value for the same field. */
    FIELD_ALREADY_HAS_VALUE,
    /** Values unmapped because they lie deeper than the walk goes. */
    NESTED_TOO_DEEP,
    /** The submission holds no document (SQL NULL, or the JSON {@code null}), so no values. Counted once. */
    DOCUMENT_MISSING,
    /** The stored document is JSON but not an object. Counted once. */
    DOCUMENT_NOT_AN_OBJECT,
    /** The stored text is not JSON: no value could be read, and the text is kept whole. Counted once. */
    DOCUMENT_NOT_PARSED,
    /** Values kept whole that do not parse as their field's value type ({@link FieldValue#issue()}). */
    VALUE_ISSUE,
    /**
     * Stored values and containers at a data path that names different fields, or a field and a section, across the
     * form's versions, or that one version defines twice ({@link FormDefinition#ambiguousPaths()}); each resolved as
     * usual.
     */
    AMBIGUOUS_PATH,
    /** Rows whose id was already taken by an earlier row of the submission, given a derived id instead. */
    DUPLICATE_ID,
    /**
     * Reference values that name nothing they should (an option, team, org unit, activity, user or list entry), and
     * entity values, kept apart as unresolved values (feed contract 4); a multi-select counts once whatever number of
     * its elements name nothing, and an empty text, which is no answer, is not counted. Counted by
     * {@link ReferenceValues}, which publishes a normalized submission's references, not by the normalizer itself.
     */
    REFERENCE_UNRESOLVED;

    /** The flag that counts values unmapped for this reason. */
    static NormalizationFlag of(UnmappedReason reason) {
        return valueOf(reason.name());
    }
}
