package org.nmcpye.datarun.datatemplateelement.scannedcode;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A scanned-code field's settings: {@code scan} on the field. They are checked when a version is published, sent to
 * phones with the field, and read again when an upload's codes are checked. The names and their meaning are in
 * docs/features/scanned-code/CONTEXT.md.
 *
 * <p>Values are kept as sent and judged at publish, so that a wrong one is refused there by name and a stored
 * version always reads, whatever a later or an earlier server wrote. A key these settings do not have is kept by name
 * for the same check, and is never stored or sent.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ScanSettings implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    /** The settings' names, as the publish check lists them. */
    public static final String SETTINGS = "accepts, levelLabels, gtins, fills and expectedCount";

    /** The levels the field accepts, {@link CodeLevel} names; absent: both. An empty list is refused at publish. */
    @Getter
    @Setter
    private List<String> accepts;

    /**
     * The word the app shows for each level, keyed by {@link CodeLevel} name, each as an element's label is: locale to
     * text, one singular word per locale. Only accepted levels may have one. Absent: the app's own words.
     */
    @Getter
    @Setter
    private Map<String, Map<String, String>> levelLabels;

    /**
     * The products the field accepts, 14-digit GTINs: a code's {@code (01)} or {@code (02)} must be one of them. A code
     * that names no product (an SSCC alone) is not judged by them. Absent: any product.
     */
    @Getter
    @Setter
    private List<String> gtins;

    /** What a scan fills in. */
    @Getter
    @Setter
    private ScanFills fills;

    /**
     * The field that holds the record's expected count, by its {@code name}: a number field outside every repeated
     * section of the form, such as the count a waybill gives. The app's counter shows it beside what has been counted.
     * Checked at publish only; an upload does not compare the count with it.
     */
    @Getter
    @Setter
    private String expectedCount;

    private final Set<String> unknownSettings = new LinkedHashSet<>();

    /** A key these settings do not have: kept by name so a publish refuses it; never stored or sent. */
    @JsonAnySetter
    public void unknownSetting(String key, Object ignored) {
        unknownSettings.add(key);
    }

    /** The keys sent that these settings do not have. */
    public Set<String> unknownSettings() {
        return Collections.unmodifiableSet(unknownSettings);
    }

    /**
     * The levels accepted: both when {@link #accepts} is absent, or empty (which a publish refuses). A name that is no
     * level (which a publish refuses) counts for none.
     */
    public Set<CodeLevel> acceptedLevels() {
        if (accepts == null || accepts.isEmpty()) {
            return EnumSet.allOf(CodeLevel.class);
        }
        Set<CodeLevel> levels = EnumSet.noneOf(CodeLevel.class);
        accepts.stream().map(CodeLevel::named).flatMap(Optional::stream).forEach(levels::add);
        return levels;
    }
}
