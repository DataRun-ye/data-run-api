package org.nmcpye.datarun.datatemplateelement.scannedcode;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.Setter;

import java.io.Serial;
import java.io.Serializable;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * What a scan fills in: {@code scan.fills} on a scanned-code field. Each names a field in the scanned field's repeat
 * scope by its {@code name}, as rules name fields: the same rows, a plain group inside them included, or, for a field
 * outside every repeat, the record. The phone writes them; the server checks at publish that they exist there and have
 * the right type.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ScanFills implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    /** The settings' names, as the publish check lists them. */
    public static final String SETTINGS = "count and entryMethod";

    /**
     * A number field that gets the counted quantity: the count as packed, {@code (37)}, for a logistic unit, and 1
     * for a trade item. Changed by hand for an opened or short bale.
     */
    @Getter
    @Setter
    private String count;

    /** A Text field that gets how the code was entered: {@code SCANNED} or {@code TYPED}. */
    @Getter
    @Setter
    private String entryMethod;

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
}
