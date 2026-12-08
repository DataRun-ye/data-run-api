package org.nmcpye.datarun.jpa.datasubmission.revision;

import org.junit.jupiter.api.Test;
import org.nmcpye.datarun.common.enumeration.FlowStatus;
import org.nmcpye.datarun.jpa.datasubmission.revision.SubmissionJournal.ProgressStatus;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The progress status a schema-0 item stores is the name of the legacy {@code FlowStatus} the upload sent, as JPA
 * writes the row's {@code status}. The journal maps each value on purpose, never by name: every legacy value maps, so
 * one added without its progress status fails here, not every read of a submission that stores it.
 */
class ItemShapesTest {

    @Test
    void everyLegacyValueMapsToAProgressStatus() {
        assertThat(FlowStatus.values()).allSatisfy(legacy -> assertThat(ItemShapes.legacyProgressStatus(legacy.name()))
            .as("the progress status of the stored %s", legacy)
            .isNotNull()
            // the old analytics' adapter (CurrentSubmissionReader) and conflict detection's comparison
            // (ComparedState) still turn a progress status back into the legacy value by its name
            .extracting(ProgressStatus::name).isEqualTo(legacy.name()));
        assertThat(Arrays.stream(FlowStatus.values()).map(legacy -> ItemShapes.legacyProgressStatus(legacy.name())))
            .as("each progress status is some legacy value's, which the old analytics' adapter turns it back into")
            .containsExactlyInAnyOrder(ProgressStatus.values());
    }

    @Test
    void noStoredValueIsNoProgressStatusAndAnUnknownOneFailsTheRead() {
        assertThat(ItemShapes.legacyProgressStatus(null)).isNull();
        assertThatThrownBy(() -> ItemShapes.legacyProgressStatus("PAUSED"))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("unknown progress status: PAUSED");
    }
}
